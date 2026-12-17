package com.greenservices.envios;

import java.time.*;
import java.util.*;

/** Reglas del calendario: qué días toca enviar y cuándo es el próximo envío. Sin base de datos. */
public final class Calendario {
    private Calendario() {}

    public static final List<String> DIAS = List.of("LUN", "MAR", "MIE", "JUE", "VIE", "SAB", "DOM");

    public static String codigo(DayOfWeek d) { return DIAS.get(d.getValue() - 1); }

    /** Toca enviar ese día si es uno de los días de la semana marcados o una de las fechas puntuales. */
    public static boolean tocaEl(ConfigEnvios c, LocalDate dia) {
        return c.diasSemana().contains(codigo(dia.getDayOfWeek())) || c.fechas().contains(dia);
    }

    /** Debe dispararse ahora: calendario activo, hoy toca, ya pasó la hora y hoy no se ha enviado. */
    public static boolean debeEnviar(ConfigEnvios c, LocalDateTime ahora, boolean yaSeEnvioHoy) {
        return c.activo() && !yaSeEnvioHoy && tocaEl(c, ahora.toLocalDate()) && !ahora.toLocalTime().isBefore(c.hora());
    }

    /** Próximo envío programado a partir de ahora (busca hasta un año), o vacío si no hay ninguno. */
    public static Optional<LocalDateTime> proximo(ConfigEnvios c, LocalDateTime ahora, boolean yaSeEnvioHoy) {
        if (!c.activo()) return Optional.empty();
        for (int i = 0; i <= 366; i++) {
            LocalDate d = ahora.toLocalDate().plusDays(i);
            if (!tocaEl(c, d)) continue;
            if (i == 0 && yaSeEnvioHoy) continue;
            LocalDateTime t = d.atTime(c.hora());
            return Optional.of(i == 0 && t.isBefore(ahora) ? ahora : t);
        }
        return Optional.empty();
    }
}
