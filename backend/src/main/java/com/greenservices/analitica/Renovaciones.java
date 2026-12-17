package com.greenservices.analitica;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Estado de cobertura por cliente y producto desde base_instalada (fechas reales, no estimadas).
 * Se toma la instalación más reciente por cliente+producto: si ya se renovó, no hay alerta
 * («no recomendar renovar un servicio ya renovado»).
 */
public final class Renovaciones {
    private Renovaciones() {}

    public enum Estado { VENCIDA, PROXIMA, VIGENTE }

    public record Renovacion(String clienteId, String productoId, String producto, String familia, int vigenciaMeses,
                             String instalacionId, int unidades, LocalDate fechaInicio, LocalDate fechaFin,
                             long diasParaVencer, Estado estado, BigDecimal valorUltimoCop, String ultimaVentaId) {}

    public static List<Renovacion> calcular(Datos.Negocio n, Datos.Parametros p) {
        LocalDate corte = p.fechaCorte();
        Map<String, Datos.Producto> prod = n.productos().stream().collect(Collectors.toMap(Datos.Producto::id, x -> x));
        Map<String, Datos.Instalacion> ultima = new TreeMap<>();
        n.instalaciones().stream().filter(i -> !i.inicio().isAfter(corte))
                .sorted(Comparator.comparing(Datos.Instalacion::fin).thenComparing(Datos.Instalacion::id))
                .forEach(i -> ultima.put(i.clienteId() + "|" + i.productoId(), i));
        Map<String, Datos.Venta> ultimaVenta = new HashMap<>();
        n.ventas().stream().filter(v -> v.confirmada() && !v.fecha().isAfter(corte))
                .sorted(Comparator.comparing(Datos.Venta::fecha).thenComparing(Datos.Venta::id))
                .forEach(v -> ultimaVenta.put(v.clienteId() + "|" + v.productoId(), v));

        List<Renovacion> out = new ArrayList<>();
        for (var e : ultima.entrySet()) {
            Datos.Instalacion i = e.getValue();
            Datos.Producto pr = prod.get(i.productoId());
            long dias = ReglasNegocio.dias(corte, i.fin());
            Estado est = ReglasNegocio.esCoberturaVencida(i.fin(), p) ? Estado.VENCIDA
                    : ReglasNegocio.esRenovacionProxima(i.fin(), p) ? Estado.PROXIMA : Estado.VIGENTE;
            Datos.Venta v = ultimaVenta.get(e.getKey());
            out.add(new Renovacion(i.clienteId(), i.productoId(), pr == null ? i.productoId() : pr.nombre(),
                    pr == null ? null : pr.familia(), pr == null ? 0 : pr.vigenciaMeses(), i.id(), i.unidades(),
                    i.inicio(), i.fin(), dias, est,
                    v == null ? BigDecimal.ZERO : v.importeCop().setScale(2, RoundingMode.HALF_UP), v == null ? null : v.id()));
        }
        return out;
    }
}
