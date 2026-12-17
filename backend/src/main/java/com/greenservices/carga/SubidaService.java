package com.greenservices.carga;

import com.greenservices.analitica.AnaliticaService;
import com.greenservices.repositorio.CargaRepositorio;
import com.greenservices.repositorio.NegocioRepositorio;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Stream;

/**
 * Subida de archivos de datos desde el tablero (portal).
 *
 * Los colaboradores suben uno o varios CSV (clientes, productos, TRM, ventas, base instalada). Los que no
 * suben se toman del paquete vigente (la última carga desde el portal o, si no hay, el paquete original).
 * Primero se valida con las mismas reglas de siempre (LectorPaquete) sin guardar nada. Solo si no hay filas
 * rechazadas y el usuario confirma, se reemplazan los datos de la base en una sola transacción.
 */
@Service
public class SubidaService {

    /** Archivos que se pueden subir y para qué sirven. */
    public static final Map<String, String> ARCHIVOS = new LinkedHashMap<>();
    static {
        ARCHIVOS.put("clientes.csv", "Clientes");
        ARCHIVOS.put("productos.csv", "Productos");
        ARCHIVOS.put("trm_prueba.csv", "TRM (pesos por dólar de cada día)");
        ARCHIVOS.put("ventas.csv", "Ventas");
        ARCHIVOS.put("base_instalada.csv", "Base instalada");
    }
    private static final long MAX_BYTES = 20L * 1024 * 1024;

    private final NegocioRepositorio negocio;
    private final CargaRepositorio carga;
    private final AnaliticaService analitica;
    private final Path original, vigente;
    private final String clave;

    public SubidaService(NegocioRepositorio negocio, CargaRepositorio carga, AnaliticaService analitica,
                         @Value("${green.paquete-ruta}") String original,
                         @Value("${green.subidas-ruta:.tmp/paquete_vigente}") String vigente,
                         @Value("${green.subida-clave:}") String clave) {
        this.negocio = negocio;
        this.carga = carga;
        this.analitica = analitica;
        this.original = Path.of(original).toAbsolutePath().normalize();
        this.vigente = Path.of(vigente).toAbsolutePath().normalize();
        this.clave = clave == null ? "" : clave.trim();
    }

    public record Muestra(String archivo, String descripcion, int filas, String huella, List<String> columnas, List<Map<String, String>> primeras) {}

    public record Revision(boolean puedeCargar, boolean pideClave, boolean hayDatos, String base,
                           List<Muestra> subidos, List<String> tomadosDelPaquete, Map<String, Integer> filasValidas,
                           List<LecturaPaquete.Bitacora> bitacora, int rechazos, List<LecturaPaquete.Rechazo> detalleRechazos,
                           String mensaje) {}

    public record Resultado(String loteId, Map<String, Integer> filasCargadas, List<String> archivos, String mensaje) {}

    public record Info(Map<String, String> archivos, boolean pideClave, String base) {}

    public Info info() { return new Info(ARCHIVOS, !clave.isEmpty(), nombreBase()); }

    /** Valida sin guardar nada. */
    public Revision revisar(List<MultipartFile> archivos) throws IOException {
        Path tmp = preparar(archivos);
        try {
            LecturaPaquete l = new LectorPaquete().leer(tmp, "ventas.csv");
            List<Muestra> subidos = new ArrayList<>();
            for (MultipartFile f : archivos) subidos.add(muestra(tmp.resolve("01_Datos").resolve(nombre(f))));
            Set<String> nombres = new HashSet<>(subidos.stream().map(Muestra::archivo).toList());
            List<String> tomados = ARCHIVOS.keySet().stream().filter(n -> !nombres.contains(n)).toList();
            int r = l.rechazos().size();
            String msg = r == 0
                    ? "Todo está en orden. Revise la vista previa y confirme para reemplazar los datos del tablero."
                    : "Hay " + r + " filas con problemas. Corrija el archivo y vuelva a subirlo: no se guardó nada.";
            return new Revision(r == 0, !clave.isEmpty(), negocio.hayDatos(), nombreBase(), subidos, tomados, filas(l),
                    l.bitacora(), r, l.rechazos().stream().limit(300).toList(), msg);
        } finally { borrar(tmp); }
    }

    /** Vuelve a validar y, si todo está bien, reemplaza los datos de la base. */
    public Resultado cargar(List<MultipartFile> archivos, String claveRecibida) throws IOException {
        if (!clave.isEmpty() && !MessageDigest.isEqual(clave.getBytes(StandardCharsets.UTF_8),
                (claveRecibida == null ? "" : claveRecibida.trim()).getBytes(StandardCharsets.UTF_8)))
            throw new ConflictoException("La clave para subir datos no es correcta.");
        Path tmp = preparar(archivos);
        try {
            LecturaPaquete l = new LectorPaquete().leer(tmp, "ventas.csv");
            if (!l.rechazos().isEmpty())
                throw new ConflictoException("Hay " + l.rechazos().size() + " filas con problemas; no se guardó nada.");
            String lote = "P" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS"));
            List<String> nombres = archivos.stream().map(SubidaService::nombre).toList();
            carga.guardar(lote, "portal: " + String.join(", ", nombres), l, true);
            // El paquete que se acaba de cargar pasa a ser la base de la próxima subida.
            borrar(vigente);
            copiar(tmp, vigente);
            analitica.invalidar();
            return new Resultado(lote, filas(l), nombres, "Datos actualizados. El tablero ya muestra la información nueva.");
        } finally { borrar(tmp); }
    }

    // ------------------------------------------------------------------ utilidades

    private Path base() {
        return Files.isDirectory(vigente.resolve("01_Datos")) ? vigente : original;
    }

    private String nombreBase() {
        return base().equals(vigente) ? "la última carga hecha desde el portal" : "el paquete original de datos";
    }

    /** Copia el paquete vigente a una carpeta temporal y pone encima los archivos subidos. */
    private Path preparar(List<MultipartFile> archivos) throws IOException {
        if (archivos == null || archivos.isEmpty()) throw new ErrorDeDatos("No se recibió ningún archivo.");
        Set<String> vistos = new HashSet<>();
        for (MultipartFile f : archivos) {
            String n = nombre(f);
            if (!ARCHIVOS.containsKey(n))
                throw new ErrorDeDatos("«" + f.getOriginalFilename() + "» no es un archivo de datos conocido. Use uno de estos nombres: " + String.join(", ", ARCHIVOS.keySet()) + ".");
            if (!vistos.add(n)) throw new ErrorDeDatos("Subió dos veces " + n + ".");
            if (f.getSize() > MAX_BYTES) throw new ErrorDeDatos(n + " pesa más de 20 MB.");
            if (f.isEmpty()) throw new ErrorDeDatos(n + " está vacío.");
        }
        Path base = base();
        Path tmp = Files.createTempDirectory("green-subida-");
        Path datos = Files.createDirectories(tmp.resolve("01_Datos"));
        Path origenDatos = Files.isDirectory(base.resolve("01_Datos")) ? base.resolve("01_Datos") : base;
        for (String n : ARCHIVOS.keySet())
            if (Files.isRegularFile(origenDatos.resolve(n))) Files.copy(origenDatos.resolve(n), datos.resolve(n));
        for (String carpeta : List.of("02_Documentacion", "05_Validacion"))
            if (Files.isDirectory(base.resolve(carpeta))) copiar(base.resolve(carpeta), tmp.resolve(carpeta));
        for (MultipartFile f : archivos)
            try (var in = f.getInputStream()) { Files.copy(in, datos.resolve(nombre(f)), StandardCopyOption.REPLACE_EXISTING); }
        return tmp;
    }

    private static String nombre(MultipartFile f) {
        String n = Objects.requireNonNullElse(f.getOriginalFilename(), "").replace('\\', '/');
        return n.substring(n.lastIndexOf('/') + 1).trim().toLowerCase(Locale.ROOT);
    }

    private static Muestra muestra(Path p) throws IOException {
        var a = CsvLector.leer(p, List.of());
        List<Map<String, String>> primeras = a.filas().stream().limit(5).map(CsvLector.Fila::valores).toList();
        String n = p.getFileName().toString();
        return new Muestra(n, ARCHIVOS.get(n), a.filas().size(), a.hashArchivo(), a.columnas(), primeras);
    }

    private static Map<String, Integer> filas(LecturaPaquete l) {
        Map<String, Integer> m = new LinkedHashMap<>();
        m.put("clientes", l.clientes().size());
        m.put("productos", l.productos().size());
        m.put("trm", l.trm().size());
        m.put("ventas", l.ventas().size());
        m.put("base_instalada", l.instalaciones().size());
        return m;
    }

    private static void copiar(Path de, Path a) throws IOException {
        try (Stream<Path> s = Files.walk(de)) {
            for (Path p : s.toList()) {
                Path destino = a.resolve(de.relativize(p).toString());
                if (Files.isDirectory(p)) Files.createDirectories(destino);
                else Files.copy(p, destino, StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    private static void borrar(Path p) {
        if (p == null || !Files.exists(p)) return;
        try (Stream<Path> s = Files.walk(p)) {
            s.sorted(Comparator.reverseOrder()).forEach(x -> { try { Files.deleteIfExists(x); } catch (IOException ignored) { } });
        } catch (IOException ignored) { }
    }
}
