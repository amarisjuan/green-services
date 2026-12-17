package com.greenservices.analitica;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;

/**
 * Pronóstico de ventas mensuales por línea de negocio, a 12 meses.
 *
 * Hay menos de 24 meses de historia, así que no se modela la estacionalidad. Para cada línea se prueban
 * tres métodos sencillos y se elige el que menos se equivocó en los últimos 6 meses (que se dejan por
 * fuera al ajustar):
 *   1. Promedio de los últimos 6 meses (sin tendencia).
 *   2. Suavizado exponencial simple (da más peso a lo reciente).
 *   3. Holt con tendencia amortiguada (la tendencia se aplana con el tiempo).
 * Se descartan los 4 primeros meses porque son de arranque. El total es la suma de las líneas.
 * La banda es un rango aproximado del 80 % que crece con el horizonte. Son datos de prueba.
 */
public final class PronosticoLineas {
    private PronosticoLineas() {}

    public static final int HORIZONTE = 12, PRUEBA = 6, MESES_ARRANQUE = 4;
    private static final double Z80 = 1.2816, PHI = 0.85;

    public record Punto(LocalDate mes, BigDecimal real, BigDecimal pronostico, BigDecimal minimo, BigDecimal maximo) {}

    public record Serie(String linea, String metodo, List<Punto> puntos, BigDecimal proximos12m, BigDecimal ultimos12m,
                        Double errorPrueba) {}

    public record Resultado(List<Serie> series, String metodo, String aclaracion) {}

    /** Un método ya ajustado: predice h meses adelante y sabe cuánto se equivoca a un paso (sigma). */
    record Modelo(String nombre, double nivel, double tendencia, double phi, double sigma) {
        double prever(int h) {
            double suma = 0, f = 1;
            for (int i = 1; i <= h; i++) { f *= phi; suma += f; }
            return Math.max(0, nivel + suma * tendencia);
        }
    }

    public static Resultado calcular(List<VentasPorLinea.Mes> mensual, List<String> lineas) {
        if (mensual.size() < MESES_ARRANQUE + PRUEBA + 6)
            return new Resultado(List.of(), "Sin datos suficientes", "Se necesitan al menos 16 meses de ventas para pronosticar.");
        List<LocalDate> meses = mensual.stream().map(VentasPorLinea.Mes::mes).toList();
        LocalDate ultimo = meses.get(meses.size() - 1);
        int n = meses.size();

        List<Serie> series = new ArrayList<>();
        double[] totY = new double[n], totP = new double[HORIZONTE], totVar = new double[HORIZONTE];
        double totErr = 0, totReal = 0;
        double[] totPrueba = new double[PRUEBA], totRealPrueba = new double[PRUEBA];

        for (String l : lineas) {
            double[] y = mensual.stream().mapToDouble(m -> m.copPorLinea().getOrDefault(l, BigDecimal.ZERO).doubleValue()).toArray();
            double[] base = Arrays.copyOfRange(y, MESES_ARRANQUE, n);
            double[] entreno = Arrays.copyOfRange(base, 0, base.length - PRUEBA);

            // Elegir el método con menor error en los 6 meses de prueba.
            Modelo elegido = null; double menorError = Double.MAX_VALUE; double[] prediccionPrueba = null;
            for (String metodo : List.of("Promedio de 6 meses", "Suavizado simple", "Holt amortiguado")) {
                Modelo m = ajustar(metodo, entreno);
                double err = 0; double[] pp = new double[PRUEBA];
                for (int h = 1; h <= PRUEBA; h++) { pp[h - 1] = m.prever(h); err += Math.abs(base[base.length - PRUEBA + h - 1] - pp[h - 1]); }
                if (err < menorError) { menorError = err; elegido = m; prediccionPrueba = pp; }
            }
            double real = 0;
            for (int h = 0; h < PRUEBA; h++) {
                double r = base[base.length - PRUEBA + h]; real += Math.abs(r);
                totPrueba[h] += prediccionPrueba[h]; totRealPrueba[h] += r;
            }

            Modelo m = ajustar(elegido.nombre(), base);   // reajuste con toda la historia útil
            List<Punto> puntos = new ArrayList<>();
            for (int i = 0; i < n; i++) { puntos.add(new Punto(meses.get(i), bd(y[i]), null, null, null)); totY[i] += y[i]; }
            double prox = 0;
            for (int h = 1; h <= HORIZONTE; h++) {
                double p = m.prever(h), banda = Z80 * m.sigma() * Math.sqrt(h);
                prox += p; totP[h - 1] += p; totVar[h - 1] += Math.pow(m.sigma(), 2) * h;
                puntos.add(new Punto(ultimo.plusMonths(h), null, bd(p), bd(Math.max(0, p - banda)), bd(p + banda)));
            }
            series.add(new Serie(l, m.nombre(), puntos, bd(prox), bd(ultimos12(y)), real == 0 ? null : menorError / real));
        }

        // Total = suma de las líneas.
        for (int h = 0; h < PRUEBA; h++) { totErr += Math.abs(totRealPrueba[h] - totPrueba[h]); totReal += Math.abs(totRealPrueba[h]); }
        List<Punto> pt = new ArrayList<>();
        for (int i = 0; i < n; i++) pt.add(new Punto(meses.get(i), bd(totY[i]), null, null, null));
        double prox = 0;
        for (int h = 1; h <= HORIZONTE; h++) {
            double p = totP[h - 1], banda = Z80 * Math.sqrt(totVar[h - 1]);
            prox += p;
            pt.add(new Punto(ultimo.plusMonths(h), null, bd(p), bd(Math.max(0, p - banda)), bd(p + banda)));
        }
        series.add(new Serie("Total", "Suma de las líneas", pt, bd(prox), bd(ultimos12(totY)), totReal == 0 ? null : totErr / totReal));

        return new Resultado(series,
                "Para cada línea se probaron tres métodos (promedio de 6 meses, suavizado simple y Holt amortiguado) dejando por fuera los últimos "
                        + PRUEBA + " meses, y se eligió el que menos se equivocó. Se omiten los " + MESES_ARRANQUE + " primeros meses de arranque. Rango aproximado del 80 %.",
                "Pronóstico con datos de prueba: muestra la dirección probable, no una cifra prometida. Hay menos de dos años de historia, así que no se modela la estacionalidad.");
    }

    static Modelo ajustar(String metodo, double[] y) {
        return switch (metodo) {
            case "Promedio de 6 meses" -> {
                int k = Math.min(6, y.length);
                double prom = Arrays.stream(Arrays.copyOfRange(y, y.length - k, y.length)).average().orElse(0);
                double sse = 0; int c = 0;
                for (int t = k; t < y.length; t++) {
                    double p = Arrays.stream(Arrays.copyOfRange(y, t - k, t)).average().orElse(0);
                    sse += Math.pow(y[t] - p, 2); c++;
                }
                yield new Modelo(metodo, prom, 0, 1, Math.sqrt(sse / Math.max(1, c)));
            }
            case "Suavizado simple" -> holt(metodo, y, false);
            default -> holt(metodo, y, true);
        };
    }

    /** Holt (o suavizado simple si conTendencia = false), con alfa y beta elegidos por mínimo error a un paso. */
    static Modelo holt(String nombre, double[] y, boolean conTendencia) {
        Modelo mejor = null; double mejorSse = Double.MAX_VALUE;
        double maxBeta = conTendencia ? 0.301 : 0.001;
        for (double alfa = 0.05; alfa <= 0.951; alfa += 0.05)
            for (double beta = conTendencia ? 0.05 : 0; beta <= maxBeta; beta += 0.05) {
                double nivel = y[0], tend = 0, sse = 0; int c = 0;
                for (int t = 1; t < y.length; t++) {
                    double prev = nivel + PHI * tend, e = y[t] - prev;
                    sse += e * e; c++;
                    double nuevo = alfa * y[t] + (1 - alfa) * prev;
                    tend = conTendencia ? beta * (nuevo - nivel) + (1 - beta) * PHI * tend : 0;
                    nivel = nuevo;
                }
                if (sse < mejorSse) { mejorSse = sse; mejor = new Modelo(nombre, nivel, tend, PHI, Math.sqrt(sse / Math.max(1, c - 1))); }
            }
        return mejor;
    }

    private static double ultimos12(double[] y) { return Arrays.stream(Arrays.copyOfRange(y, Math.max(0, y.length - 12), y.length)).sum(); }

    private static BigDecimal bd(double x) { return BigDecimal.valueOf(x).setScale(0, RoundingMode.HALF_UP); }
}
