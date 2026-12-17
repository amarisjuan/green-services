package com.greenservices.analitica;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Ventas por línea de negocio de Green (las mismas cinco de greencss.com).
 *
 * Los datos de prueba no traen la línea de cada producto, así que se usa una asignación propuesta
 * (ASIGNACION_PROPUESTA) que se puede cambiar en la tabla lineas_producto de la base, sin tocar código.
 *
 * Reglas: solo ventas confirmadas hasta la fecha de corte. Las ventas en dólares se convierten con la
 * TRM del mismo día (ya guardada en la venta). Las ventas en pesos no llevan TRM ni monto en dólares.
 */
public final class VentasPorLinea {
    private VentasPorLinea() {}

    public static final List<String> LINEAS = List.of(
            "Cloud & Data Center", "Cybersecurity", "End User Solutions", "Flex GPT", "Professional Services");
    public static final String SIN_LINEA = "Sin línea asignada";

    /** Propuesta inicial producto → línea. Revisar con el equipo comercial. */
    public static final Map<String, String> ASIGNACION_PROPUESTA = Map.ofEntries(
            Map.entry("PRO02", "Cybersecurity"),           // Servicio de respaldo
            Map.entry("PRO09", "Cybersecurity"),           // Revisión de continuidad
            Map.entry("PRO05", "Cloud & Data Center"),     // Migración de información
            Map.entry("PRO06", "Cloud & Data Center"),     // Almacenamiento de información
            Map.entry("PRO03", "End User Solutions"),      // Soporte operativo
            Map.entry("PRO07", "End User Solutions"),      // Capacitación de usuarios
            Map.entry("PRO01", "Flex GPT"),                // Licencia de gestión documental
            Map.entry("PRO08", "Flex GPT"),                // Licencia de consulta
            Map.entry("PRO10", "Flex GPT"),                // Digitalización
            Map.entry("PRO04", "Professional Services"));  // Implementación documental

    public record Fila(String ventaId, LocalDate fecha, String clienteId, String cliente, String productoId,
                       String producto, String linea, int cantidad, String moneda,
                       BigDecimal montoUsd, BigDecimal trm, BigDecimal montoCop) {}

    public record Linea(String linea, long ventas, long ventasUsd, BigDecimal totalUsd, BigDecimal totalCop,
                        List<String> productos) {}

    public record Mes(LocalDate mes, Map<String, BigDecimal> copPorLinea) {}

    public record Informe(LocalDate fechaCorte, List<Linea> lineas, List<Mes> mensual, List<Fila> ventas,
                          Map<String, String> asignacion, PronosticoLineas.Resultado pronostico, String aclaracion) {}

    public static Informe calcular(Datos.Negocio n, Datos.Parametros p, Map<String, String> asignacion) {
        Map<String, String> asig = asignacion == null || asignacion.isEmpty() ? ASIGNACION_PROPUESTA : asignacion;
        Map<String, Datos.Producto> prod = n.productos().stream().collect(Collectors.toMap(Datos.Producto::id, x -> x));
        Map<String, String> cli = n.clientes().stream().collect(Collectors.toMap(Datos.Cliente::id, Datos.Cliente::nombre));

        List<Fila> filas = n.ventas().stream()
                .filter(v -> v.confirmada() && !v.fecha().isAfter(p.fechaCorte()))
                .sorted(Comparator.comparing(Datos.Venta::fecha).reversed().thenComparing(Datos.Venta::id))
                .map(v -> {
                    var pr = prod.get(v.productoId());
                    boolean usd = "USD".equals(v.moneda());
                    return new Fila(v.id(), v.fecha(), v.clienteId(), cli.get(v.clienteId()), v.productoId(),
                            pr == null ? v.productoId() : pr.nombre(), asig.getOrDefault(v.productoId(), SIN_LINEA),
                            v.cantidad(), v.moneda(), usd ? r2(v.importeOrigen()) : null, usd ? v.trm() : null, r2(v.importeCop()));
                }).toList();

        List<String> orden = new ArrayList<>(LINEAS);
        filas.stream().map(Fila::linea).distinct().filter(l -> !orden.contains(l)).forEach(orden::add);

        List<Linea> lineas = orden.stream().map(l -> {
            var del = filas.stream().filter(f -> f.linea().equals(l)).toList();
            var prods = n.productos().stream().filter(x -> l.equals(asig.getOrDefault(x.id(), SIN_LINEA)))
                    .map(Datos.Producto::nombre).toList();
            return new Linea(l, del.size(), del.stream().filter(f -> f.montoUsd() != null).count(),
                    sum(del.stream().map(Fila::montoUsd)), sum(del.stream().map(Fila::montoCop)), prods);
        }).filter(x -> x.ventas() > 0 || LINEAS.contains(x.linea())).toList();

        Map<LocalDate, List<Fila>> porMes = filas.stream()
                .collect(Collectors.groupingBy(f -> f.fecha().withDayOfMonth(1), TreeMap::new, Collectors.toList()));
        List<Mes> mensual = porMes.entrySet().stream().map(e -> {
            Map<String, BigDecimal> m = new LinkedHashMap<>();
            for (String l : orden) m.put(l, sum(e.getValue().stream().filter(f -> f.linea().equals(l)).map(Fila::montoCop)));
            return new Mes(e.getKey(), m);
        }).toList();

        var pron = PronosticoLineas.calcular(mensual, lineas.stream().map(Linea::linea).toList());
        return new Informe(p.fechaCorte(), lineas, mensual, filas, new TreeMap<>(asig), pron,
                "Datos de prueba. La línea de negocio de cada producto es una propuesta: los datos no la traen.");
    }

    private static BigDecimal sum(java.util.stream.Stream<BigDecimal> s) {
        return s.filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal r2(BigDecimal x) { return x == null ? null : x.setScale(2, RoundingMode.HALF_UP); }
}
