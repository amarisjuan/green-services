package com.greenservices.analitica;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Lista accionable para el equipo comercial (prototipo green_mvp, src/analitica.py#alertas).
 * Una alerta es una recomendación para revisar con el equipo, NO una orden de contactar ni una venta prometida.
 * Cada alerta cita su evidencia (instalación o venta) para que sea trazable.
 */
public final class Alertas {
    private Alertas() {}

    public static final String RENOVACION_VENCIDA = "Renovación vencida", RENOVACION_PROXIMA = "Renovación próxima",
            VALIOSO_EN_RIESGO = "Cliente valioso en riesgo", REACTIVACION = "Reactivación";
    /** Renovaciones vencidas hace más de esto ya no se alertan (igual que el prototipo). */
    static final int DIAS_VENCIDA_MAX = 90;
    private static final Map<String, Integer> PESO = Map.of(RENOVACION_VENCIDA, 4, VALIOSO_EN_RIESGO, 3,
            RENOVACION_PROXIMA, 2, REACTIVACION, 1);
    private static final DateTimeFormatter F = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    public record Alerta(String alertaId, String clienteId, String nombre, String tipo, String prioridad,
                         String detalle, BigDecimal valorEnJuegoCop, String accion, LocalDate fechaLimite,
                         String evidencia, String evidenciaId, String canalPreferido, LocalDate fechaCorte) {}

    public static List<Alerta> generar(List<FichaClientes.Ficha> fichas, List<Renovaciones.Renovacion> ren,
                                       Datos.Parametros p, Double umbralModelo) {
        LocalDate corte = p.fechaCorte();
        Map<String, FichaClientes.Ficha> porId = new HashMap<>();
        fichas.forEach(f -> porId.put(f.clienteId(), f));
        List<Alerta> a = new ArrayList<>();

        // 1. Renovaciones que vencen pronto o vencieron hace poco sin renovarse
        for (Renovaciones.Renovacion r : ren) {
            if (r.diasParaVencer() > p.renovacionDias() || r.diasParaVencer() < -DIAS_VENCIDA_MAX) continue;
            FichaClientes.Ficha c = porId.get(r.clienteId());
            if (c == null) continue;
            boolean vencida = r.diasParaVencer() < 0;
            a.add(new Alerta(null, r.clienteId(), c.nombre(), vencida ? RENOVACION_VENCIDA : RENOVACION_PROXIMA, null,
                    r.producto() + ": " + (vencida ? "venció" : "vence") + " el " + r.fechaFin().format(F),
                    r.valorUltimoCop(),
                    vencida ? "Llamar hoy y enviar cotización de renovación" : "Enviar cotización de renovación antes del vencimiento",
                    r.fechaFin(), "Base instalada: " + r.instalacionId() + " (vigente desde " + r.fechaInicio().format(F) + ")",
                    r.instalacionId(), c.canalPreferido(), corte));
        }

        FichaClientes.Umbrales u = FichaClientes.Umbrales.desde(p);
        // 2. Clientes valiosos (quintil de valor 4 o 5) que se están enfriando
        for (FichaClientes.Ficha c : fichas) {
            if (!Set.of(FichaClientes.EN_RIESGO, FichaClientes.FRECUENTE, FichaClientes.OCASIONAL).contains(c.segmento())) continue;
            if (c.quintilValor() == null || c.quintilValor() < 4) continue;
            double ciclo = c.cicloRecompraDias() == null ? u.diasActivo() : c.cicloRecompraDias();
            boolean conModelo = umbralModelo != null && c.probabilidadCompra() != null;
            boolean atrasado = c.recenciaDias() > 1.5 * ciclo;
            boolean riesgo = conModelo ? c.probabilidadCompra() < umbralModelo : atrasado;
            if (!riesgo && !FichaClientes.EN_RIESGO.equals(c.segmento())) continue;
            String detalle = c.recenciaDias() + " días sin comprar (suele comprar cada " + (long) ciclo + ")";
            if (conModelo) detalle += String.format(Locale.ROOT, "; probabilidad de compra en %d días: %.0f%%",
                    p.horizontePrediccionDias(), c.probabilidadCompra() * 100);
            a.add(new Alerta(null, c.clienteId(), c.nombre(), VALIOSO_EN_RIESGO, null, detalle, c.ventas12mCop(),
                    "Visita o llamada de seguimiento; revisar satisfacción y necesidades", corte.plusDays(15),
                    "Última venta " + c.ultimaVentaId() + " del " + c.ultimaCompra().format(F), c.ultimaVentaId(),
                    c.canalPreferido(), corte));
        }

        // 3. Clientes fríos con buen historial (≥ percentil 60 de ventas históricas): reactivación
        double p60 = percentil(fichas.stream().filter(f -> f.transacciones() > 0)
                .mapToDouble(f -> f.ventasHistoricasCop().doubleValue()).sorted().toArray(), 0.6);
        for (FichaClientes.Ficha c : fichas) {
            if (!FichaClientes.FRIO.equals(c.segmento()) || c.ventasHistoricasCop().doubleValue() < p60) continue;
            BigDecimal anual = c.ventasHistoricasCop().divide(BigDecimal.valueOf(Math.max(c.antiguedadDias() / 365.0, 1)), 2, RoundingMode.HALF_UP);
            a.add(new Alerta(null, c.clienteId(), c.nombre(), REACTIVACION, null,
                    "Última compra " + c.ultimaCompra().format(F) + "; compró " + c.productoPrincipal(), anual,
                    "Campaña de reactivación con oferta sobre su producto principal", corte.plusDays(30),
                    "Última venta " + c.ultimaVentaId() + " del " + c.ultimaCompra().format(F), c.ultimaVentaId(),
                    c.canalPreferido(), corte));
        }

        a.sort(Comparator.<Alerta>comparingInt(x -> PESO.get(x.tipo())).reversed()
                .thenComparing(Alerta::valorEnJuegoCop, Comparator.reverseOrder())
                .thenComparing(Alerta::clienteId));
        Set<String> vistos = new HashSet<>();
        List<Alerta> out = new ArrayList<>();
        String pref = "AL-" + corte.format(DateTimeFormatter.ofPattern("yyyyMM")) + "-";
        for (Alerta x : a) {
            if (!vistos.add(x.clienteId() + "|" + x.tipo() + "|" + x.detalle())) continue;
            int peso = PESO.get(x.tipo());
            out.add(new Alerta(pref + String.format("%04d", out.size() + 1), x.clienteId(), x.nombre(), x.tipo(),
                    peso >= 3 ? "Alta" : peso == 2 ? "Media" : "Baja", x.detalle(), x.valorEnJuegoCop(), x.accion(),
                    x.fechaLimite(), x.evidencia(), x.evidenciaId(), x.canalPreferido(), x.fechaCorte()));
        }
        return out;
    }

    /** Percentil con interpolación lineal (como pandas.Series.quantile). */
    static double percentil(double[] ordenados, double q) {
        if (ordenados.length == 0) return Double.POSITIVE_INFINITY;
        double pos = q * (ordenados.length - 1);
        int i = (int) Math.floor(pos);
        if (i + 1 >= ordenados.length) return ordenados[ordenados.length - 1];
        return ordenados[i] + (pos - i) * (ordenados[i + 1] - ordenados[i]);
    }
}
