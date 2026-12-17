package com.greenservices.envios;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Date;
import java.sql.Time;
import java.time.LocalDate;
import java.util.*;

/** Lecturas y escrituras de contactos, calendario e historial de envíos. */
@Repository
public class EnvioRepositorio {

    private final JdbcTemplate jdbc;

    public EnvioRepositorio(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public ConfigEnvios config() {
        return jdbc.query("select * from config_envios where id = 1", (r, i) -> new ConfigEnvios(
                r.getBoolean("activo"), r.getString("modo"), r.getString("correo_prueba"),
                lista(r.getString("dias_semana")),
                lista(r.getString("fechas")).stream().map(LocalDate::parse).sorted().toList(),
                r.getTime("hora").toLocalTime(), r.getInt("cantidad"), r.getInt("no_repetir_dias"))).stream().findFirst()
                .orElse(new ConfigEnvios(false, ConfigEnvios.PRUEBA, null, List.of("LUN", "MIE", "VIE"), List.of(), java.time.LocalTime.of(8, 0), 5, 7));
    }

    public void guardar(ConfigEnvios c) {
        jdbc.update("""
                insert into config_envios (id, activo, modo, correo_prueba, dias_semana, fechas, hora, cantidad, no_repetir_dias, actualizado_en)
                values (1, ?, ?, ?, ?, ?, ?, ?, ?, now())
                on conflict (id) do update set activo = excluded.activo, modo = excluded.modo, correo_prueba = excluded.correo_prueba,
                  dias_semana = excluded.dias_semana, fechas = excluded.fechas, hora = excluded.hora, cantidad = excluded.cantidad,
                  no_repetir_dias = excluded.no_repetir_dias, actualizado_en = now()
                """, c.activo(), c.modo(), c.correoPrueba(), String.join(",", c.diasSemana()),
                String.join(",", c.fechas().stream().map(LocalDate::toString).toList()), Time.valueOf(c.hora()), c.cantidad(), c.noRepetirDias());
    }

    public Map<String, Map<String, Object>> contactos() {
        Map<String, Map<String, Object>> m = new HashMap<>();
        jdbc.queryForList("select cliente_id, nombre_contacto, correo from contactos_clientes").forEach(r -> m.put((String) r.get("cliente_id"), r));
        return m;
    }

    public void guardarContacto(String clienteId, String nombre, String correo) {
        jdbc.update("""
                insert into contactos_clientes (cliente_id, nombre_contacto, correo, actualizado_en) values (?, ?, ?, now())
                on conflict (cliente_id) do update set nombre_contacto = excluded.nombre_contacto, correo = excluded.correo, actualizado_en = now()
                """, clienteId, vacio(nombre), vacio(correo));
    }

    public void registrar(String origen, String modo, String clienteId, String destinatario, String asunto, String estado, String detalle) {
        jdbc.update("insert into envios (origen, modo, cliente_id, destinatario, asunto, estado, detalle) values (?, ?, ?, ?, ?, ?, ?)",
                origen, modo, clienteId, destinatario, asunto, estado, detalle);
    }

    /** ¿Ya corrió el envío programado ese día? (para no repetir). */
    public boolean huboProgramado(LocalDate dia, String zona) {
        Integer n = jdbc.queryForObject("select count(*) from envios where origen = 'PROGRAMADO' and (fecha at time zone ?)::date = ?",
                Integer.class, zona, Date.valueOf(dia));
        return n != null && n > 0;
    }

    public List<Map<String, Object>> historial(int limite) {
        return jdbc.queryForList("select id, fecha, origen, modo, cliente_id, destinatario, asunto, estado, detalle from envios order by fecha desc, id desc limit ?", limite);
    }

    /** Día del último correo que sí salió (ENVIADO) a cada cliente, en ese modo. */
    public Map<String, LocalDate> ultimosEnvios(String modo, String zona) {
        Map<String, LocalDate> m = new HashMap<>();
        jdbc.query("select cliente_id, max((fecha at time zone ?)::date) as dia from envios where estado = 'ENVIADO' and modo = ? group by cliente_id",
                rs -> { m.put(rs.getString("cliente_id"), rs.getDate("dia").toLocalDate()); }, zona, modo);
        return m;
    }

    /** Pausas vigentes: las de siempre (fecha vacía) y los saltos de hoy en adelante. */
    public List<Map<String, Object>> pausas(LocalDate hoy) {
        return jdbc.queryForList("select cliente_id, fecha, motivo, creado_en from envios_pausas where fecha is null or fecha >= ? order by fecha nulls first, cliente_id",
                Date.valueOf(hoy));
    }

    public void pausar(String clienteId, LocalDate fecha, String motivo) {
        jdbc.update("insert into envios_pausas (cliente_id, fecha, motivo) values (?, ?, ?) on conflict do nothing",
                clienteId, fecha == null ? null : Date.valueOf(fecha), vacio(motivo));
    }

    public int reanudar(String clienteId, LocalDate fecha) {
        return fecha == null
                ? jdbc.update("delete from envios_pausas where cliente_id = ? and fecha is null", clienteId)
                : jdbc.update("delete from envios_pausas where cliente_id = ? and fecha = ?", clienteId, Date.valueOf(fecha));
    }

    private static List<String> lista(String s) {
        if (s == null || s.isBlank()) return List.of();
        return Arrays.stream(s.split(",")).map(String::trim).filter(x -> !x.isEmpty()).toList();
    }

    private static String vacio(String s) { return s == null || s.isBlank() ? null : s.trim(); }
}
