package com.greenservices.envios;

import com.greenservices.analitica.LlamadaDelDia;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Cola de correos programados: a quién le escribe cada envío del calendario. Sin base de datos.
 * Reglas: se salta a los clientes pausados, a los que se les quitó ese envío puntual, a los que recibieron
 * un correo hace menos de noRepetirDias y, en modo REAL, a los que no tienen correo (no les llegaría).
 */
public final class Bandeja {
    private Bandeja() {}

    public record Programado(LocalDateTime fecha, int envio, String clienteId, String nombre, String razon, String prioridad,
                             String asunto, String oferta, String correo, String destinatario) {}

    /** Datos de contexto: último correo enviado por cliente, pausados y saltos puntuales ("CLI001|2026-12-01"). */
    public record Reglas(Map<String, LocalDate> ultimoEnvio, Set<String> pausados, Set<String> saltos) {
        public static Reglas vacias() { return new Reglas(Map.of(), Set.of(), Set.of()); }
        public boolean saltado(String clienteId, LocalDate dia) { return saltos.contains(clienteId + "|" + dia); }
    }

    /** Clientes que recibirían el envío de ese día, en orden de prioridad. */
    public static List<LlamadaDelDia.Llamada> elegir(ConfigEnvios c, LocalDate dia, List<LlamadaDelDia.Llamada> candidatos,
                                                     Map<String, LocalDate> ultimo, Reglas r) {
        List<LlamadaDelDia.Llamada> out = new ArrayList<>();
        for (var l : candidatos) {
            if (out.size() >= c.cantidad()) break;
            if (r.pausados().contains(l.clienteId()) || r.saltado(l.clienteId(), dia)) continue;
            if (!c.esPrueba() && (l.correo() == null || l.correo().isBlank())) continue;
            LocalDate u = ultimo.get(l.clienteId());
            if (c.noRepetirDias() > 0 && u != null && dia.isBefore(u.plusDays(c.noRepetirDias()))) continue;
            out.add(l);
        }
        return out;
    }

    /** Fechas y horas de los próximos envíos del calendario (como máximo 'maximo', dentro de 'dias' días). */
    public static List<LocalDateTime> proximasFechas(ConfigEnvios c, LocalDateTime ahora, boolean yaSeEnvioHoy, int maximo, int dias) {
        List<LocalDateTime> out = new ArrayList<>();
        var primero = Calendario.proximo(c, ahora, yaSeEnvioHoy);
        if (primero.isEmpty()) return out;
        out.add(primero.get());
        for (int i = 1; out.size() < maximo && i <= dias; i++) {
            LocalDate d = primero.get().toLocalDate().plusDays(i);
            if (d.isAfter(ahora.toLocalDate().plusDays(dias))) break;
            if (Calendario.tocaEl(c, d)) out.add(d.atTime(c.hora()));
        }
        return out;
    }

    /** Proyección de la cola: simula cada envío en orden, para que la rotación entre clientes se vea igual que pasará. */
    public static List<Programado> proyectar(ConfigEnvios c, List<LocalDateTime> fechas, List<LlamadaDelDia.Llamada> candidatos, Reglas r) {
        Map<String, LocalDate> ultimo = new HashMap<>(r.ultimoEnvio());
        List<Programado> out = new ArrayList<>();
        int n = 0;
        for (LocalDateTime f : fechas) {
            n++;
            for (var l : elegir(c, f.toLocalDate(), candidatos, ultimo, r)) {
                ultimo.put(l.clienteId(), f.toLocalDate());
                out.add(new Programado(f, n, l.clienteId(), l.nombre(), l.razon(), l.prioridad(), l.asuntoCorreo(), l.oferta(),
                        l.correo(), c.esPrueba() ? c.correoPrueba() : l.correo()));
            }
        }
        return out;
    }
}
