package com.greenservices.repositorio;

import com.greenservices.carga.LecturaPaquete;
import com.greenservices.carga.LecturaPaquete.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Date;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Escrituras de una carga. Todo o nada: si algo falla, no queda nada a medias. */
@Repository
public class CargaRepositorio {

    private final JdbcTemplate jdbc;

    public CargaRepositorio(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Transactional
    public void guardar(String lote, String ruta, LecturaPaquete l, boolean reemplazar) {
        if (reemplazar) {
            // Solo datos de negocio. La bitácora, los lotes y los rechazos se conservan como historial.
            for (String t : List.of("base_instalada", "ventas", "trm", "clientes", "productos"))
                jdbc.update("delete from " + t);
        }
        jdbc.update("insert into lotes_carga (lote_id, ruta_origen, estado) values (?, ?, 'CARGADO')", lote, ruta);

        insertar(lote, "insert into productos (producto_id, nombre, familia, tipo, moneda_lista, precio_lista, costo_referencia, vigencia_meses, origen_datos, %s) values (?, ?, ?, ?, ?, ?, ?, ?, ?, %s)",
                l.productos(), p -> new Object[]{p.id(), p.nombre(), p.familia(), p.tipo(), p.moneda(), p.precioLista(), p.costoReferencia(), p.vigenciaMeses()});
        insertar(lote, "insert into clientes (cliente_id, nombre, sector, ciudad, fecha_alta, canal_preferido, origen_datos, %s) values (?, ?, ?, ?, ?, ?, ?, %s)",
                l.clientes(), c -> new Object[]{c.id(), c.nombre(), c.sector(), c.ciudad(), Date.valueOf(c.fechaAlta()), c.canal()});
        insertar(lote, "insert into trm (fecha, cop_por_usd, origen, %s) values (?, ?, ?, %s)",
                l.trm(), t -> new Object[]{Date.valueOf(t.fecha()), t.copPorUsd()});
        insertar(lote, "insert into ventas (venta_id, fecha, cliente_id, producto_id, cantidad, moneda, precio_unitario, descuento_pct, estado, trm_aplicada, importe_origen, importe_cop, origen_datos, %s) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, %s)",
                l.ventas(), v -> new Object[]{v.id(), Date.valueOf(v.fecha()), v.clienteId(), v.productoId(), v.cantidad(), v.moneda(), v.precioUnitario(),
                        v.descuentoPct(), v.estado(), v.trm(), v.importeOrigen(), v.importeCop()});
        insertar(lote, "insert into base_instalada (instalacion_id, cliente_id, producto_id, fecha_inicio, fecha_fin, unidades, origen_datos, %s) values (?, ?, ?, ?, ?, ?, ?, %s)",
                l.instalaciones(), i -> new Object[]{i.id(), i.clienteId(), i.productoId(), Date.valueOf(i.inicio()), Date.valueOf(i.fin()), i.unidades()});

        var p = l.parametros();
        jdbc.update("""
                insert into parametros (id, fecha_corte, frecuente_min_transacciones, frio_dias_sin_compra, renovacion_dias, horizonte_prediccion_dias)
                values (1, ?, ?, ?, ?, ?) on conflict (id) do update set fecha_corte = excluded.fecha_corte,
                  frecuente_min_transacciones = excluded.frecuente_min_transacciones, frio_dias_sin_compra = excluded.frio_dias_sin_compra,
                  renovacion_dias = excluded.renovacion_dias, horizonte_prediccion_dias = excluded.horizonte_prediccion_dias, actualizado_en = now()
                """, Date.valueOf(p.fechaCorte()), p.frecuenteMinTransacciones(), p.frioDiasSinCompra(), p.renovacionDias(), p.horizontePrediccionDias());
        for (Map.Entry<String, BigDecimal> e : l.referencia().entrySet())
            jdbc.update("insert into referencia_validacion (indicador, valor, fuente) values (?, ?, '05_Validacion') on conflict (indicador) do update set valor = excluded.valor",
                    e.getKey(), e.getValue());

        registrarBitacoraYRechazos(lote, l);
    }

    /** Validación sin guardar datos de negocio: solo queda constancia del lote, su bitácora y sus rechazos. */
    @Transactional
    public void registrarValidacion(String lote, String ruta, LecturaPaquete l) {
        jdbc.update("insert into lotes_carga (lote_id, ruta_origen, estado) values (?, ?, 'VALIDADO_SIN_GUARDAR')", lote, ruta);
        registrarBitacoraYRechazos(lote, l);
    }

    private void registrarBitacoraYRechazos(String lote, LecturaPaquete l) {
        jdbc.batchUpdate("insert into bitacora_cargas (lote_id, archivo, hash_archivo, filas_leidas, filas_rechazadas, filas_cargadas) values (?, ?, ?, ?, ?, ?)",
                l.bitacora().stream().map(b -> new Object[]{lote, b.archivo(), b.hashArchivo(), b.leidas(), b.rechazadas(), b.cargadas()}).toList());
        jdbc.batchUpdate("insert into rechazos (lote_id, archivo_origen, fila_origen, registro_id, motivo, contenido) values (?, ?, ?, ?, ?, ?)",
                l.rechazos().stream().map(r -> new Object[]{lote, r.archivo(), r.fila(), r.registroId(), r.motivo(), r.contenido()}).toList());
    }

    private <T> void insertar(String lote, String plantilla, List<ConTraza<T>> filas, Function<T, Object[]> valores) {
        String sql = plantilla.formatted("lote_id, archivo_origen, fila_origen, hash_registro", "?, ?, ?, ?");
        List<Object[]> lotes = new ArrayList<>();
        for (ConTraza<T> f : filas) {
            Object[] v = valores.apply(f.dato());
            Object[] todo = new Object[v.length + 5];
            System.arraycopy(v, 0, todo, 0, v.length);
            todo[v.length] = f.origenDatos();
            todo[v.length + 1] = lote;
            todo[v.length + 2] = f.traza().archivo();
            todo[v.length + 3] = f.traza().fila();
            todo[v.length + 4] = f.traza().hash();
            lotes.add(todo);
        }
        jdbc.batchUpdate(sql, lotes);
    }
}
