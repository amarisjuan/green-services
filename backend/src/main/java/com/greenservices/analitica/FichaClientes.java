package com.greenservices.analitica;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Ficha 360 y segmentación del prototipo green_mvp (src/analitica.py), con los umbrales derivados
 * de parametros_prueba.json igual que el prototipo:
 *   frío       = recencia ≥ frio_dias_sin_compra (90)
 *   activo     = recencia ≤ max(30, 2/3 de frío) (60)
 *   nuevo      = primera compra hace ≤ min(120, frío) días (90)
 *   frecuente  = transacciones confirmadas ≥ frecuente_min_transacciones (8)
 */
public final class FichaClientes {
    private FichaClientes() {}

    public static final String FRIO = "Frío", NUEVO = "Nuevo", EN_RIESGO = "En riesgo",
            OCASIONAL = "Ocasional", FRECUENTE = "Frecuente", SIN_COMPRAS = "Sin compras";

    public record Umbrales(int diasRiesgo, int diasActivo, int diasNuevo, int minTransacciones) {
        public static Umbrales desde(Datos.Parametros p) {
            int frio = p.frioDiasSinCompra();
            return new Umbrales(frio, Math.max(30, frio * 2 / 3), Math.min(120, frio), p.frecuenteMinTransacciones());
        }
    }

    public record ProductoComprado(String productoId, String producto, int transacciones, BigDecimal valorCop, LocalDate ultimaCompra) {}

    public record Ficha(String clienteId, String nombre, String sector, String ciudad, String canalPreferido,
                        LocalDate fechaAlta, String segmento, LocalDate primeraCompra, LocalDate ultimaCompra,
                        String ultimaVentaId, Long recenciaDias, Long antiguedadDias, int transacciones,
                        BigDecimal ventasHistoricasCop, BigDecimal ventas12mCop, int mesesConCompra12m,
                        BigDecimal ticketPromedioCop, Double cicloRecompraDias, LocalDate proximaCompraEstimada,
                        boolean baseInstalada, String productoPrincipal, List<String> familias,
                        Integer quintilValor, Double probabilidadCompra, List<ProductoComprado> productos) {}

    public static List<Ficha> calcular(Datos.Negocio n, Datos.Parametros p, Map<String, Double> probabilidades) {
        LocalDate corte = p.fechaCorte();
        Umbrales u = Umbrales.desde(p);
        Map<String, Datos.Producto> prod = n.productos().stream().collect(Collectors.toMap(Datos.Producto::id, x -> x));
        Map<String, List<Datos.Venta>> porCliente = n.ventas().stream()
                .filter(v -> v.confirmada() && !v.fecha().isAfter(corte))
                .sorted(Comparator.comparing(Datos.Venta::fecha))
                .collect(Collectors.groupingBy(Datos.Venta::clienteId, LinkedHashMap::new, Collectors.toList()));
        Set<String> conBase = n.instalaciones().stream().filter(i -> !i.inicio().isAfter(corte))
                .map(Datos.Instalacion::clienteId).collect(Collectors.toSet());
        LocalDate hace12m = corte.minusMonths(12);

        // Ventas de 12 meses para el quintil de valor (solo clientes con compras, como el prototipo)
        Map<String, BigDecimal> v12 = new TreeMap<>();
        porCliente.forEach((id, vs) -> v12.put(id, vs.stream().filter(v -> v.fecha().isAfter(hace12m))
                .map(Datos.Venta::importeCop).reduce(BigDecimal.ZERO, BigDecimal::add)));
        Map<String, Integer> quintil = quintiles(v12);

        List<Ficha> out = new ArrayList<>();
        for (Datos.Cliente c : n.clientes()) {
            List<Datos.Venta> vs = porCliente.getOrDefault(c.id(), List.of());
            Double prob = probabilidades == null ? null : probabilidades.get(c.id());
            if (vs.isEmpty()) {
                out.add(new Ficha(c.id(), c.nombre(), c.sector(), c.ciudad(), c.canal(), c.fechaAlta(), SIN_COMPRAS,
                        null, null, null, null, null, 0, BigDecimal.ZERO, BigDecimal.ZERO, 0, null, null, null,
                        conBase.contains(c.id()), null, List.of(), null, prob, List.of()));
                continue;
            }
            LocalDate primera = vs.get(0).fecha(), ultima = vs.get(vs.size() - 1).fecha();
            long rec = ReglasNegocio.dias(ultima, corte), ant = ReglasNegocio.dias(primera, corte);
            BigDecimal hist = vs.stream().map(Datos.Venta::importeCop).reduce(BigDecimal.ZERO, BigDecimal::add);
            int meses12 = (int) vs.stream().filter(v -> v.fecha().isAfter(hace12m))
                    .map(v -> v.fecha().withDayOfMonth(1)).distinct().count();
            Double ciclo = cicloRecompra(vs);
            String seg = segmento(rec, ant, ciclo, vs.size(), u);

            Map<String, List<Datos.Venta>> porProd = vs.stream().collect(Collectors.groupingBy(Datos.Venta::productoId, TreeMap::new, Collectors.toList()));
            List<ProductoComprado> productos = porProd.entrySet().stream().map(e -> new ProductoComprado(e.getKey(),
                            nombre(prod, e.getKey()), e.getValue().size(),
                            e.getValue().stream().map(Datos.Venta::importeCop).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP),
                            e.getValue().stream().map(Datos.Venta::fecha).max(Comparator.naturalOrder()).get()))
                    .sorted(Comparator.comparing(ProductoComprado::valorCop).reversed()).toList();

            out.add(new Ficha(c.id(), c.nombre(), c.sector(), c.ciudad(), c.canal(), c.fechaAlta(), seg, primera, ultima,
                    vs.get(vs.size() - 1).id(), rec, ant, vs.size(), r2(hist), r2(v12.get(c.id())), meses12,
                    hist.divide(BigDecimal.valueOf(vs.size()), 2, RoundingMode.HALF_UP), ciclo,
                    ultima.plusDays(Math.round(ciclo == null ? u.diasActivo() : ciclo)),
                    conBase.contains(c.id()), productos.get(0).producto(),
                    vs.stream().map(v -> prod.containsKey(v.productoId()) ? prod.get(v.productoId()).familia() : "?").distinct().sorted().toList(),
                    quintil.get(c.id()), prob, productos));
        }
        return out;
    }

    /** Orden del prototipo: frío primero; un cliente reciente que dejó de comprar no se ve como «Nuevo». */
    static String segmento(long recencia, long antiguedad, Double ciclo, int transacciones, Umbrales u) {
        if (recencia >= u.diasRiesgo()) return FRIO;
        if (antiguedad <= u.diasNuevo()) return NUEVO;
        if (recencia > u.diasActivo()) {
            // quien por costumbre compra cada 5 meses no está «en riesgo» al cuarto mes
            if (ciclo != null && recencia <= 1.25 * ciclo) return OCASIONAL;
            return EN_RIESGO;
        }
        if (transacciones >= u.minTransacciones()) return FRECUENTE;
        return OCASIONAL;
    }

    /** Mediana de días entre fechas de compra distintas. null si solo hay una fecha. */
    static Double cicloRecompra(List<Datos.Venta> ordenadas) {
        List<LocalDate> fechas = ordenadas.stream().map(Datos.Venta::fecha).distinct().sorted().toList();
        if (fechas.size() < 2) return null;
        double[] d = new double[fechas.size() - 1];
        for (int i = 1; i < fechas.size(); i++) d[i - 1] = ReglasNegocio.dias(fechas.get(i - 1), fechas.get(i));
        Arrays.sort(d);
        int m = d.length / 2;
        return d.length % 2 == 1 ? d[m] : (d[m - 1] + d[m]) / 2.0;
    }

    /** Quintil 1..5 por rango (empates en orden de cliente), como pd.qcut(rank(method="first"), 5). */
    static Map<String, Integer> quintiles(Map<String, BigDecimal> valores) {
        List<String> orden = valores.entrySet().stream()
                .sorted(Map.Entry.<String, BigDecimal>comparingByValue().thenComparing(Map.Entry.comparingByKey()))
                .map(Map.Entry::getKey).toList();
        int n = orden.size();
        Map<String, Integer> q = new HashMap<>();
        for (int i = 0; i < n; i++) {
            int rango = i + 1;
            int bin = 5;
            for (int k = 1; k <= 5; k++) {
                if (rango <= 1 + (k / 5.0) * (n - 1)) { bin = k; break; }
            }
            q.put(orden.get(i), bin);
        }
        return q;
    }

    private static String nombre(Map<String, Datos.Producto> prod, String id) {
        return prod.containsKey(id) ? prod.get(id).nombre() : id;
    }

    private static BigDecimal r2(BigDecimal v) { return v == null ? null : v.setScale(2, RoundingMode.HALF_UP); }
}
