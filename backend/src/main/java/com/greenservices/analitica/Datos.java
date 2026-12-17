package com.greenservices.analitica;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Registros inmutables sobre los que trabaja el motor de reglas (sin dependencia de JPA). */
public final class Datos {
    private Datos() {}

    public record Cliente(String id, String nombre, String sector, String ciudad, LocalDate fechaAlta, String canal) {}

    public record Producto(String id, String nombre, String familia, String tipo, String moneda,
                           BigDecimal precioLista, BigDecimal costoReferencia, int vigenciaMeses) {}

    public record Venta(String id, LocalDate fecha, String clienteId, String productoId, int cantidad,
                        String moneda, BigDecimal precioUnitario, BigDecimal descuentoPct, String estado,
                        BigDecimal trm, BigDecimal importeOrigen, BigDecimal importeCop) {
        public boolean confirmada() { return ReglasNegocio.ESTADO_CONFIRMADA.equals(estado); }
    }

    public record Instalacion(String id, String clienteId, String productoId, LocalDate inicio, LocalDate fin, int unidades) {}

    /** Reglas editables; vienen de 02_Documentacion/parametros_prueba.json. */
    public record Parametros(LocalDate fechaCorte, int frecuenteMinTransacciones, int frioDiasSinCompra,
                             int renovacionDias, int horizontePrediccionDias) {}

    /** Foto completa de los datos del negocio. */
    public record Negocio(List<Cliente> clientes, List<Producto> productos, List<Venta> ventas,
                          List<Instalacion> instalaciones) {}
}
