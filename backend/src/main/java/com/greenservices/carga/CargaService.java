package com.greenservices.carga;

import com.greenservices.analitica.AnaliticaService;
import com.greenservices.repositorio.CargaRepositorio;
import com.greenservices.repositorio.NegocioRepositorio;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Orquesta la carga del paquete oficial a Supabase. */
@Service
public class CargaService {

    public static final String VENTAS_LIMPIAS = "ventas.csv";

    private final NegocioRepositorio negocio;
    private final CargaRepositorio carga;
    private final AnaliticaService analitica;
    private final Path rutaPorDefecto;

    public CargaService(NegocioRepositorio negocio, CargaRepositorio carga, AnaliticaService analitica,
                        @Value("${green.paquete-ruta}") String ruta) {
        this.negocio = negocio;
        this.carga = carga;
        this.analitica = analitica;
        this.rutaPorDefecto = Path.of(ruta);
    }

    public record ResumenCarga(String loteId, String estado, String ruta, Map<String, Integer> filasCargadas,
                               List<LecturaPaquete.Bitacora> bitacora, int rechazos,
                               List<LecturaPaquete.Rechazo> detalleRechazos) {}

    /**
     * Carga el paquete en la base. Si ya hay datos, exige reemplazar=true (borra y vuelve a cargar, todo en una transacción).
     * Si hay rechazos en el archivo limpio, no carga nada: primero hay que revisarlos.
     */
    public ResumenCarga cargar(String ruta, boolean reemplazar) throws IOException {
        Path raiz = resolver(ruta);
        LecturaPaquete l = new LectorPaquete().leer(raiz, VENTAS_LIMPIAS);
        if (!l.rechazos().isEmpty()) {
            String lote = nuevoLote();
            carga.registrarValidacion(lote, raiz.toString(), l);
            throw new ConflictoException("Hay " + l.rechazos().size() + " filas rechazadas; no se cargó nada. Lote " + lote + ".");
        }
        if (negocio.hayDatos() && !reemplazar)
            throw new ConflictoException("La base ya tiene datos. Para borrarlos y volver a cargar envíe reemplazar=true.");
        String lote = nuevoLote();
        carga.guardar(lote, raiz.toString(), l, reemplazar);
        analitica.invalidar();
        return resumen(lote, "CARGADO", raiz, l);
    }

    private Path resolver(String ruta) {
        Path p = (ruta == null || ruta.isBlank() ? rutaPorDefecto : Path.of(ruta)).toAbsolutePath().normalize();
        if (!Files.isDirectory(p)) throw new ErrorDeDatos("La carpeta del paquete no existe: " + p);
        return p;
    }

    private static String nuevoLote() {
        return "L" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS"));
    }

    private static ResumenCarga resumen(String lote, String estado, Path raiz, LecturaPaquete l) {
        Map<String, Integer> filas = new LinkedHashMap<>();
        filas.put("clientes", l.clientes().size());
        filas.put("productos", l.productos().size());
        filas.put("trm", l.trm().size());
        filas.put("ventas", l.ventas().size());
        filas.put("base_instalada", l.instalaciones().size());
        return new ResumenCarga(lote, estado, raiz.toString(), filas, l.bitacora(), l.rechazos().size(), l.rechazos());
    }
}
