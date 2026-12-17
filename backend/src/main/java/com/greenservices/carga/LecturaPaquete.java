package com.greenservices.carga;

import com.greenservices.analitica.Datos;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** Resultado de leer y validar el paquete: lo válido (con su traza) y lo rechazado (con su motivo). */
public record LecturaPaquete(
        List<ConTraza<Datos.Cliente>> clientes,
        List<ConTraza<Datos.Producto>> productos,
        List<ConTraza<Trm>> trm,
        List<ConTraza<Datos.Venta>> ventas,
        List<ConTraza<Datos.Instalacion>> instalaciones,
        Datos.Parametros parametros,
        Map<String, BigDecimal> referencia,
        List<Rechazo> rechazos,
        List<Bitacora> bitacora) {

    public record Traza(String archivo, int fila, String hash) {}
    public record ConTraza<T>(T dato, Traza traza, String origenDatos) {}
    public record Trm(LocalDate fecha, BigDecimal copPorUsd) {}
    public record Rechazo(String archivo, int fila, String registroId, String motivo, String contenido) {}
    public record Bitacora(String archivo, String hashArchivo, int leidas, int rechazadas) {
        public int cargadas() { return leidas - rechazadas; }
    }

    public Datos.Negocio negocio() {
        return new Datos.Negocio(clientes.stream().map(ConTraza::dato).toList(),
                productos.stream().map(ConTraza::dato).toList(),
                ventas.stream().map(ConTraza::dato).toList(),
                instalaciones.stream().map(ConTraza::dato).toList());
    }
}
