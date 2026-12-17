package com.greenservices.repositorio;

import com.greenservices.analitica.Datos;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.*;

/** Lecturas de la base de datos (Supabase / PostgreSQL). */
@Repository
public class NegocioRepositorio {

    private final JdbcTemplate jdbc;

    public NegocioRepositorio(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public boolean hayDatos() {
        Integer n = jdbc.queryForObject("select count(*) from ventas", Integer.class);
        return n != null && n > 0;
    }

    public Optional<Datos.Parametros> parametros() {
        return jdbc.query("select * from parametros where id = 1", (r, i) -> new Datos.Parametros(
                r.getDate("fecha_corte").toLocalDate(), r.getInt("frecuente_min_transacciones"), r.getInt("frio_dias_sin_compra"),
                r.getInt("renovacion_dias"), r.getInt("horizonte_prediccion_dias"))).stream().findFirst();
    }

    @Transactional
    public void guardarParametros(Datos.Parametros p) {
        jdbc.update("""
                insert into parametros (id, fecha_corte, frecuente_min_transacciones, frio_dias_sin_compra, renovacion_dias,
                  horizonte_prediccion_dias, actualizado_en)
                values (1, ?, ?, ?, ?, ?, now())
                on conflict (id) do update set fecha_corte = excluded.fecha_corte,
                  frecuente_min_transacciones = excluded.frecuente_min_transacciones, frio_dias_sin_compra = excluded.frio_dias_sin_compra,
                  renovacion_dias = excluded.renovacion_dias, horizonte_prediccion_dias = excluded.horizonte_prediccion_dias, actualizado_en = now()
                """, Date.valueOf(p.fechaCorte()), p.frecuenteMinTransacciones(), p.frioDiasSinCompra(), p.renovacionDias(),
                p.horizontePrediccionDias());
    }

    public Map<String, BigDecimal> referencia() {
        Map<String, BigDecimal> m = new LinkedHashMap<>();
        jdbc.query("select indicador, valor from referencia_validacion order by indicador", r -> { m.put(r.getString(1), r.getBigDecimal(2).stripTrailingZeros()); });
        return m;
    }

    public Datos.Negocio negocio() {
        var clientes = jdbc.query("select * from clientes order by cliente_id", (r, i) -> new Datos.Cliente(
                r.getString("cliente_id"), r.getString("nombre"), r.getString("sector"), r.getString("ciudad"),
                r.getDate("fecha_alta").toLocalDate(), r.getString("canal_preferido")));
        var productos = jdbc.query("select * from productos order by producto_id", (r, i) -> new Datos.Producto(
                r.getString("producto_id"), r.getString("nombre"), r.getString("familia"), r.getString("tipo"),
                r.getString("moneda_lista").trim(), r.getBigDecimal("precio_lista"), r.getBigDecimal("costo_referencia"), r.getInt("vigencia_meses")));
        var ventas = jdbc.query("select * from ventas order by fecha, venta_id", (r, i) -> new Datos.Venta(
                r.getString("venta_id"), r.getDate("fecha").toLocalDate(), r.getString("cliente_id"), r.getString("producto_id"),
                r.getInt("cantidad"), r.getString("moneda").trim(), r.getBigDecimal("precio_unitario"), r.getBigDecimal("descuento_pct"),
                r.getString("estado"), r.getBigDecimal("trm_aplicada"), r.getBigDecimal("importe_origen"), r.getBigDecimal("importe_cop")));
        var inst = jdbc.query("select * from base_instalada order by instalacion_id", (r, i) -> new Datos.Instalacion(
                r.getString("instalacion_id"), r.getString("cliente_id"), r.getString("producto_id"),
                r.getDate("fecha_inicio").toLocalDate(), r.getDate("fecha_fin").toLocalDate(), r.getInt("unidades")));
        return new Datos.Negocio(clientes, productos, ventas, inst);
    }

    /**
     * Línea de negocio de cada producto (tabla lineas_producto, migración V7).
     * Si la tabla no existe todavía (Flyway apagado) o está vacía, devuelve vacío y se usa la propuesta del código.
     */
    public Map<String, String> lineasProducto() {
        Map<String, String> m = new LinkedHashMap<>();
        try {
            jdbc.query("select producto_id, linea from lineas_producto order by producto_id", r -> { m.put(r.getString(1), r.getString(2)); });
        } catch (org.springframework.dao.DataAccessException e) {
            m.clear();
        }
        return m;
    }

    /** Trazabilidad de una venta: de dónde salió y con qué TRM se convirtió. */
    public List<Map<String, Object>> ventasDeCliente(String clienteId) {
        return jdbc.queryForList("""
                select v.venta_id, v.fecha, v.producto_id, p.nombre as producto, v.cantidad, v.moneda, v.precio_unitario,
                       v.descuento_pct, v.estado, v.trm_aplicada, v.importe_origen, round(v.importe_cop, 2) as importe_cop,
                       v.lote_id, v.archivo_origen, v.fila_origen, v.hash_registro
                from ventas v join productos p on p.producto_id = v.producto_id
                where v.cliente_id = ? order by v.fecha desc, v.venta_id desc
                """, clienteId);
    }
}
