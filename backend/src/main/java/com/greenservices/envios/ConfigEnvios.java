package com.greenservices.envios;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/**
 * Programación de envíos. modo PRUEBA = todo va al correo de prueba; REAL = a cada cliente.
 * noRepetirDias: días que deben pasar antes de volver a escribirle al mismo cliente (0 = sin límite).
 */
public record ConfigEnvios(boolean activo, String modo, String correoPrueba, List<String> diasSemana,
                           List<LocalDate> fechas, LocalTime hora, int cantidad, int noRepetirDias) {
    public static final String PRUEBA = "PRUEBA", REAL = "REAL";

    public ConfigEnvios(boolean activo, String modo, String correoPrueba, List<String> diasSemana,
                        List<LocalDate> fechas, LocalTime hora, int cantidad) {
        this(activo, modo, correoPrueba, diasSemana, fechas, hora, cantidad, 0);
    }

    public boolean esPrueba() { return !REAL.equals(modo); }
}
