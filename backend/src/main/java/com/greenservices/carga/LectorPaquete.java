package com.greenservices.carga;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.greenservices.analitica.Datos;
import com.greenservices.analitica.ReglasNegocio;
import com.greenservices.carga.LecturaPaquete.*;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.function.Function;

/**
 * Lee el paquete oficial (01_Datos + 02_Documentacion/parametros_prueba.json + 05_Validacion) y aplica
 * las reglas de calidad. Lo que no pasa va a rechazos con su motivo: no se corrige ni se inventa nada.
 * No escribe en la base de datos.
 */
public final class LectorPaquete {

    private final ObjectMapper json = new ObjectMapper();

    public LecturaPaquete leer(Path raiz, String archivoVentas) throws IOException {
        Path datos = Files.exists(raiz.resolve("01_Datos")) ? raiz.resolve("01_Datos") : raiz;
        List<Rechazo> rechazos = new ArrayList<>();
        List<Bitacora> bitacora = new ArrayList<>();

        // ---- clientes
        var aCli = archivo(datos, "clientes.csv", List.of("cliente_id", "nombre_prueba", "sector_prueba", "ciudad_prueba", "fecha_alta", "canal_preferido_prueba", "origen_datos"));
        List<ConTraza<Datos.Cliente>> clientes = validar(aCli, "cliente_id", rechazos, bitacora, f -> {
            LocalDate alta = fecha(f.get("fecha_alta"));
            if (alta == null) return Res.mal("fecha_alta vacía o inválida");
            if (f.get("nombre_prueba").isEmpty()) return Res.mal("nombre vacío");
            return Res.ok(new Datos.Cliente(f.get("cliente_id"), f.get("nombre_prueba"), f.get("sector_prueba"),
                    f.get("ciudad_prueba"), alta, f.get("canal_preferido_prueba")));
        });
        Map<String, Datos.Cliente> cli = new HashMap<>();
        clientes.forEach(c -> cli.put(c.dato().id(), c.dato()));

        // ---- productos
        var aPro = archivo(datos, "productos.csv", List.of("producto_id", "nombre_prueba", "familia_prueba", "tipo_prueba", "moneda_lista", "precio_lista", "costo_referencia", "vigencia_meses", "origen_datos"));
        List<ConTraza<Datos.Producto>> productos = validar(aPro, "producto_id", rechazos, bitacora, f -> {
            String tipo = f.get("tipo_prueba");
            if (!tipo.equals("Recurrente") && !tipo.equals("Único")) return Res.mal("tipo distinto de Recurrente o Único");
            if (!ReglasNegocio.MONEDAS.contains(f.get("moneda_lista"))) return Res.mal("moneda distinta de COP o USD");
            BigDecimal precio = numero(f.get("precio_lista")), costo = numero(f.get("costo_referencia"));
            Integer vig = entero(f.get("vigencia_meses"));
            if (precio == null || costo == null || vig == null || precio.signum() < 0 || costo.signum() < 0 || vig < 0)
                return Res.mal("precio, costo o vigencia vacíos o negativos");
            return Res.ok(new Datos.Producto(f.get("producto_id"), f.get("nombre_prueba"), f.get("familia_prueba"), tipo,
                    f.get("moneda_lista"), precio, costo, vig));
        });
        Set<String> pro = new HashSet<>();
        productos.forEach(p -> pro.add(p.dato().id()));

        // ---- TRM (serie de prueba; no es la oficial)
        var aTrm = archivo(datos, "trm_prueba.csv", List.of("fecha", "cop_por_usd", "origen"));
        List<ConTraza<Trm>> trm = validar(aTrm, "fecha", rechazos, bitacora, f -> {
            LocalDate d = fecha(f.get("fecha"));
            BigDecimal v = numero(f.get("cop_por_usd"));
            if (d == null) return Res.mal("fecha vacía o inválida");
            if (v == null || v.signum() <= 0) return Res.mal("tasa vacía o no positiva");
            return Res.ok(new Trm(d, v));
        }, "origen");
        Map<LocalDate, BigDecimal> tasas = new HashMap<>();
        trm.forEach(t -> tasas.put(t.dato().fecha(), t.dato().copPorUsd()));

        // ---- ventas (nunca se mezclan con el archivo de incidencias)
        var aVen = archivo(datos, archivoVentas, List.of("venta_id", "fecha", "cliente_id", "producto_id", "cantidad", "moneda", "precio_unitario", "descuento_pct", "estado", "origen_datos"));
        List<ConTraza<Datos.Venta>> ventas = validar(aVen, "venta_id", rechazos, bitacora, f -> {
            LocalDate d = fecha(f.get("fecha"));
            if (d == null) return Res.mal("fecha vacía o inválida");
            Datos.Cliente c = cli.get(f.get("cliente_id"));
            if (c == null) return Res.mal("cliente no existe en el maestro");
            if (!pro.contains(f.get("producto_id"))) return Res.mal("producto no existe en el maestro");
            if (f.get("cantidad").isEmpty() || f.get("precio_unitario").isEmpty()) return Res.mal("valor vacío");
            Integer cant = entero(f.get("cantidad"));
            BigDecimal precio = numero(f.get("precio_unitario"));
            if (cant == null || precio == null) return Res.mal("cantidad o precio no numéricos");
            if (cant <= 0 || precio.signum() <= 0) return Res.mal("cantidad o precio no positivos (nota crédito o error)");
            BigDecimal desc = numero(f.get("descuento_pct"));
            if (desc == null || desc.signum() < 0 || desc.compareTo(BigDecimal.valueOf(100)) > 0) return Res.mal("descuento vacío o fuera de 0-100");
            String mon = f.get("moneda");
            if (!ReglasNegocio.MONEDAS.contains(mon)) return Res.mal("moneda distinta de COP o USD");
            String est = f.get("estado");
            if (!est.equals(ReglasNegocio.ESTADO_CONFIRMADA) && !est.equals(ReglasNegocio.ESTADO_ANULADA)) return Res.mal("estado distinto de Confirmada o Anulada");
            BigDecimal t = mon.equals("USD") ? tasas.get(d) : null;
            if (mon.equals("USD") && t == null) return Res.mal("venta en USD sin TRM para su fecha");
            if (d.isBefore(c.fechaAlta())) return Res.mal("venta anterior a la fecha_alta del cliente");
            BigDecimal orig = ReglasNegocio.importeOrigen(cant, precio, desc);
            return Res.ok(new Datos.Venta(f.get("venta_id"), d, c.id(), f.get("producto_id"), cant, mon, precio, desc, est,
                    t, orig, ReglasNegocio.aPesos(orig, mon, t)));
        });

        // ---- base instalada
        var aBas = archivo(datos, "base_instalada.csv", List.of("instalacion_id", "cliente_id", "producto_id", "fecha_inicio", "fecha_fin", "unidades", "origen_datos"));
        List<ConTraza<Datos.Instalacion>> inst = validar(aBas, "instalacion_id", rechazos, bitacora, f -> {
            if (!cli.containsKey(f.get("cliente_id"))) return Res.mal("cliente no existe en el maestro");
            if (!pro.contains(f.get("producto_id"))) return Res.mal("producto no existe en el maestro");
            LocalDate i = fecha(f.get("fecha_inicio")), fin = fecha(f.get("fecha_fin"));
            if (i == null || fin == null) return Res.mal("fecha vacía o inválida");
            if (fin.isBefore(i)) return Res.mal("fecha_fin anterior a fecha_inicio");
            Integer u = entero(f.get("unidades"));
            if (u == null || u <= 0) return Res.mal("unidades vacías o no positivas");
            return Res.ok(new Datos.Instalacion(f.get("instalacion_id"), f.get("cliente_id"), f.get("producto_id"), i, fin, u));
        });

        return new LecturaPaquete(clientes, productos, trm, ventas, inst,
                parametros(raiz), referencia(raiz), rechazos, bitacora);
    }

    // ------------------------------------------------------------------ parámetros y referencia

    private Datos.Parametros parametros(Path raiz) throws IOException {
        Path p = buscar(raiz, "02_Documentacion/parametros_prueba.json", "parametros_prueba.json", "parametros.json");
        if (p == null) throw new ErrorDeDatos("No se encontró parametros_prueba.json: las reglas dependen de él");
        JsonNode n = json.readTree(Files.readString(p).replace("﻿", ""));
        for (String k : List.of("fecha_corte", "frecuente_min_transacciones", "frio_dias_sin_compra", "renovacion_dias", "horizonte_prediccion_dias"))
            if (!n.hasNonNull(k)) throw new ErrorDeDatos(p.getFileName() + ": falta " + k);
        return new Datos.Parametros(LocalDate.parse(n.get("fecha_corte").asText()), n.get("frecuente_min_transacciones").asInt(),
                n.get("frio_dias_sin_compra").asInt(), n.get("renovacion_dias").asInt(), n.get("horizonte_prediccion_dias").asInt());
    }

    private Map<String, BigDecimal> referencia(Path raiz) throws IOException {
        Map<String, BigDecimal> ref = new LinkedHashMap<>();
        Path r = buscar(raiz, "05_Validacion/Referencia_resumen_prueba.json");
        if (r != null) {
            JsonNode n = json.readTree(Files.readString(r).replace("﻿", ""));
            for (String k : List.of("clientes", "transacciones_confirmadas", "ingreso_cop", "clientes_frios"))
                if (n.hasNonNull(k)) ref.put(k, new BigDecimal(n.get(k).asText()));
        }
        Path rc = buscar(raiz, "05_Validacion/Referencia_resumen_clientes.csv");
        if (rc != null) {
            var a = CsvLector.leer(rc, List.of("renovaciones_proximas"));
            ref.put("renovaciones_proximas", BigDecimal.valueOf(a.filas().stream().mapToInt(f -> Integer.parseInt(f.get("renovaciones_proximas"))).sum()));
        }
        return ref;
    }

    private static Path buscar(Path raiz, String... relativas) {
        for (String r : relativas) if (Files.isRegularFile(raiz.resolve(r))) return raiz.resolve(r);
        return null;
    }

    // ------------------------------------------------------------------ utilidades

    private record Res<T>(T dato, String motivo) {
        static <T> Res<T> ok(T d) { return new Res<>(d, null); }
        static <T> Res<T> mal(String m) { return new Res<>(null, m); }
    }

    private static CsvLector.Archivo archivo(Path dir, String nombre, List<String> cols) throws IOException {
        Path p = dir.resolve(nombre);
        if (!Files.isRegularFile(p)) throw new ErrorDeDatos("No se encontró " + nombre + " en " + dir);
        return CsvLector.leer(p, cols);
    }

    private static <T> List<ConTraza<T>> validar(CsvLector.Archivo a, String colId, List<Rechazo> rechazos,
                                                 List<Bitacora> bitacora, Function<CsvLector.Fila, Res<T>> regla) {
        return validar(a, colId, rechazos, bitacora, regla, "origen_datos");
    }

    private static <T> List<ConTraza<T>> validar(CsvLector.Archivo a, String colId, List<Rechazo> rechazos,
                                                 List<Bitacora> bitacora, Function<CsvLector.Fila, Res<T>> regla, String colOrigen) {
        List<ConTraza<T>> ok = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        int malos = 0;
        for (CsvLector.Fila f : a.filas()) {
            String id = f.get(colId);
            Res<T> r;
            if (id.isEmpty()) r = Res.mal(colId + " vacío");
            else if (!ids.add(id)) r = Res.mal("registro duplicado (" + colId + " repetido)");
            else r = regla.apply(f);
            if (r.motivo() != null) {
                rechazos.add(new Rechazo(a.nombre(), f.numero(), id, r.motivo(), f.crudo()));
                malos++;
            } else {
                ok.add(new ConTraza<>(r.dato(), new Traza(a.nombre(), f.numero(), CsvLector.hashFila(f.crudo())), f.get(colOrigen)));
            }
        }
        bitacora.add(new Bitacora(a.nombre(), a.hashArchivo(), a.filas().size(), malos));
        return ok;
    }

    static LocalDate fecha(String s) {
        try { return s.isEmpty() ? null : LocalDate.parse(s); } catch (DateTimeParseException e) { return null; }
    }

    static BigDecimal numero(String s) {
        try { return s.isEmpty() ? null : new BigDecimal(s); } catch (NumberFormatException e) { return null; }
    }

    static Integer entero(String s) {
        try { return s.isEmpty() ? null : Integer.valueOf(s); } catch (NumberFormatException e) { return null; }
    }
}
