package com.greenservices.analitica;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Vista por cliente con las reglas oficiales del paquete (equivale a 04_Codigo/ejemplo_operaciones.py
 * y a 05_Validacion/Referencia_resumen_clientes.csv). Solo ventas Confirmadas con fecha ≤ corte.
 */
public final class ResumenClientes {
    private ResumenClientes() {}

    public record ResumenCliente(String clienteId, LocalDate fechaCorte, int transaccionesConfirmadas,
                                 BigDecimal ingresoCop, LocalDate ultimaCompra, Long diasSinCompra,
                                 boolean frecuente, boolean frio, boolean sinCompras,
                                 int renovacionesProximas, int coberturasVencidas,
                                 List<String> productosHistoricos, String prioridadRegla) {}

    public record Totales(LocalDate fechaCorte, int clientes, int transaccionesConfirmadas,
                          BigDecimal ingresoCop, int clientesFrios, int clientesFrecuentes,
                          int clientesSinCompras, int renovacionesProximas, int coberturasVencidas) {}

    public static List<ResumenCliente> calcular(Datos.Negocio n, Datos.Parametros p) {
        LocalDate corte = p.fechaCorte();
        Map<String, List<Datos.Venta>> ventas = n.ventas().stream()
                .filter(v -> v.confirmada() && !v.fecha().isAfter(corte))
                .collect(Collectors.groupingBy(Datos.Venta::clienteId));
        Map<String, List<Datos.Instalacion>> inst = n.instalaciones().stream()
                .filter(i -> !i.inicio().isAfter(corte))
                .collect(Collectors.groupingBy(Datos.Instalacion::clienteId));

        List<ResumenCliente> out = new ArrayList<>();
        for (Datos.Cliente c : n.clientes()) {
            List<Datos.Venta> vs = ventas.getOrDefault(c.id(), List.of());
            LocalDate ultima = vs.stream().map(Datos.Venta::fecha).max(Comparator.naturalOrder()).orElse(null);
            Long dias = ultima == null ? null : ReglasNegocio.dias(ultima, corte);
            boolean frio = ReglasNegocio.esFrio(dias, p);
            List<Datos.Instalacion> is = inst.getOrDefault(c.id(), List.of());
            int proximas = (int) is.stream().filter(i -> ReglasNegocio.esRenovacionProxima(i.fin(), p)).count();
            int vencidas = (int) is.stream().filter(i -> ReglasNegocio.esCoberturaVencida(i.fin(), p)).count();
            BigDecimal ingreso = vs.stream().map(Datos.Venta::importeCop).reduce(BigDecimal.ZERO, BigDecimal::add)
                    .setScale(2, RoundingMode.HALF_UP);
            out.add(new ResumenCliente(c.id(), corte, vs.size(), ingreso, ultima, dias,
                    ReglasNegocio.esFrecuente(vs.size(), p), frio, vs.isEmpty(), proximas, vencidas,
                    vs.stream().map(Datos.Venta::productoId).distinct().sorted().toList(),
                    ReglasNegocio.prioridadRegla(frio, proximas, vencidas)));
        }
        return out;
    }

    public static Totales totales(List<ResumenCliente> r, Datos.Negocio n, Datos.Parametros p) {
        LocalDate corte = p.fechaCorte();
        // El ingreso total se suma sobre importes sin redondear y se redondea una sola vez.
        BigDecimal ingreso = n.ventas().stream()
                .filter(v -> v.confirmada() && !v.fecha().isAfter(corte))
                .map(Datos.Venta::importeCop).reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
        return new Totales(corte, r.size(),
                r.stream().mapToInt(ResumenCliente::transaccionesConfirmadas).sum(), ingreso,
                (int) r.stream().filter(ResumenCliente::frio).count(),
                (int) r.stream().filter(ResumenCliente::frecuente).count(),
                (int) r.stream().filter(ResumenCliente::sinCompras).count(),
                r.stream().mapToInt(ResumenCliente::renovacionesProximas).sum(),
                r.stream().mapToInt(ResumenCliente::coberturasVencidas).sum());
    }
}
