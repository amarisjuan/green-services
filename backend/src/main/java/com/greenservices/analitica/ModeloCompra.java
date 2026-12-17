package com.greenservices.analitica;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Probabilidad de compra en los próximos N días (horizonte_prediccion_dias, 30 en el paquete).
 * Port fiel de 04_Codigo/modelo_compra.py: regresión logística con partición TEMPORAL
 * (entrenamiento → validación → prueba). El umbral se elige solo en validación.
 * Solo usa datos conocidos en cada fecha de corte: nunca ve el futuro.
 */
public final class ModeloCompra {
    private ModeloCompra() {}

    static final String[] VARIABLES = {"recencia_dias", "frecuencia_30d", "frecuencia_90d", "historial_n"};
    static final double[] UMBRALES = {.2, .3, .4, .5, .6, .7, .8};
    private static final int EPOCAS = 600;
    private static final double TASA = .1, L2 = .001;
    private static final int RECENCIA_SIN_COMPRAS = 730;

    public record Fotografia(String clienteId, LocalDate corte, double[] x, int compra) {}

    public record Matriz(int n, int tp, int tn, int fp, int fn, double precision, double recall, double f1) {}

    public record Resultado(String modelo, List<String> variables, LocalDate entrenamientoHasta,
                            String validacion, String prueba, int ventanaObjetivoDias, double umbral,
                            double[] media, double[] desviacion, double[] pesos,
                            Matriz metricasValidacion, Matriz metricasPrueba, Matriz lineaBasePrueba,
                            String advertencia) {

        public double probabilidad(double[] x) {
            double z = pesos[0];
            for (int j = 0; j < x.length; j++) z += pesos[j + 1] * ((x[j] - media[j]) / desviacion[j]);
            return sigmoide(z);
        }
    }

    public record Puntaje(String clienteId, LocalDate corte, double probabilidad, boolean comprariaSegunModelo) {}

    /** Entrena con fotografías mensuales. Cortes: fin de mes desde el 3.er mes de historia hasta corte − horizonte. */
    public static Resultado entrenar(Datos.Negocio n, Datos.Parametros p) {
        int h = p.horizontePrediccionDias();
        Map<String, List<LocalDate>> hist = historial(n);
        LocalDate primera = n.ventas().stream().filter(Datos.Venta::confirmada).map(Datos.Venta::fecha)
                .min(Comparator.naturalOrder()).orElseThrow(() -> new IllegalStateException("No hay ventas confirmadas"));
        LocalDate ultimoCorte = p.fechaCorte().minusDays(h);
        List<LocalDate> cortes = new ArrayList<>();
        for (YearMonth m = YearMonth.from(primera).plusMonths(2); !m.atEndOfMonth().isAfter(ultimoCorte); m = m.plusMonths(1))
            cortes.add(m.atEndOfMonth());
        if (cortes.size() < 8) throw new IllegalStateException("Historia insuficiente para partición temporal (" + cortes.size() + " cortes)");

        List<LocalDate> prueba = cortes.subList(cortes.size() - 3, cortes.size());
        List<LocalDate> valid = cortes.subList(cortes.size() - 5, cortes.size() - 3);
        List<LocalDate> train = cortes.subList(0, cortes.size() - 5);

        List<Fotografia> tr = fotos(n, hist, train, h), va = fotos(n, hist, valid, h), te = fotos(n, hist, prueba, h);

        int k = VARIABLES.length;
        double[] mu = new double[k], sd = new double[k];
        for (int j = 0; j < k; j++) {
            double s = 0;
            for (Fotografia f : tr) s += f.x()[j];
            mu[j] = s / tr.size();
            double v = 0;
            for (Fotografia f : tr) v += (f.x()[j] - mu[j]) * (f.x()[j] - mu[j]);
            sd[j] = Math.sqrt(v / tr.size());
            if (sd[j] == 0) sd[j] = 1;
        }
        double[] w = new double[k + 1];
        for (int e = 0; e < EPOCAS; e++) {
            double[] g = new double[k + 1];
            for (Fotografia f : tr) {
                double[] a = vector(f.x(), mu, sd);
                double z = 0;
                for (int j = 0; j <= k; j++) z += w[j] * a[j];
                double err = sigmoide(z) - f.compra();
                for (int j = 0; j <= k; j++) g[j] += err * a[j];
            }
            double[] nw = new double[k + 1];
            for (int j = 0; j <= k; j++) nw[j] = w[j] - TASA * (g[j] / tr.size() + (j > 0 ? L2 * w[j] : 0));
            w = nw;
        }
        Resultado base = new Resultado(null, null, null, null, null, h, 0, mu, sd, w, null, null, null, null);
        double mejor = UMBRALES[0], mejorF1 = -1;
        for (double u : UMBRALES) {
            double f1 = matriz(va, f -> base.probabilidad(f.x()) >= u).f1();
            if (f1 > mejorF1) { mejorF1 = f1; mejor = u; }
        }
        final double umbral = mejor;
        return new Resultado("Regresión logística (port de 04_Codigo/modelo_compra.py)", List.of(VARIABLES),
                train.get(train.size() - 1), rango(valid), rango(prueba), h, umbral, mu, sd, w,
                matriz(va, f -> base.probabilidad(f.x()) >= umbral),
                matriz(te, f -> base.probabilidad(f.x()) >= umbral),
                matriz(te, f -> f.x()[1] > 0),
                "Datos de prueba: no demuestra rendimiento sobre operaciones reales. El umbral no se ajusta con la prueba final.");
    }

    /** Puntúa a cada cliente con lo conocido al corte. */
    public static List<Puntaje> puntuar(Resultado r, Datos.Negocio n, Datos.Parametros p) {
        Map<String, List<LocalDate>> hist = historial(n);
        return fotos(n, hist, List.of(p.fechaCorte()), p.horizontePrediccionDias()).stream()
                .map(f -> { double pr = r.probabilidad(f.x()); return new Puntaje(f.clienteId(), f.corte(), pr, pr >= r.umbral()); })
                .toList();
    }

    static List<Fotografia> fotos(Datos.Negocio n, Map<String, List<LocalDate>> hist, List<LocalDate> cortes, int h) {
        List<Fotografia> out = new ArrayList<>();
        for (LocalDate cut : cortes) {
            for (Datos.Cliente c : n.clientes()) {
                if (c.fechaAlta().isAfter(cut)) continue;
                List<LocalDate> todas = hist.getOrDefault(c.id(), List.of());
                List<LocalDate> ds = todas.stream().filter(d -> !d.isAfter(cut)).toList();
                double rec = ds.isEmpty() ? RECENCIA_SIN_COMPRAS : ReglasNegocio.dias(ds.stream().max(Comparator.naturalOrder()).get(), cut);
                long f30 = ds.stream().filter(d -> { long x = ReglasNegocio.dias(d, cut); return x >= 0 && x < 30; }).count();
                long f90 = ds.stream().filter(d -> { long x = ReglasNegocio.dias(d, cut); return x >= 0 && x < 90; }).count();
                int y = todas.stream().anyMatch(d -> d.isAfter(cut) && !d.isAfter(cut.plusDays(h))) ? 1 : 0;
                out.add(new Fotografia(c.id(), cut, new double[]{rec, f30, f90, ds.size()}, y));
            }
        }
        return out;
    }

    private static Map<String, List<LocalDate>> historial(Datos.Negocio n) {
        return n.ventas().stream().filter(Datos.Venta::confirmada)
                .collect(Collectors.groupingBy(Datos.Venta::clienteId, Collectors.mapping(Datos.Venta::fecha, Collectors.toList())));
    }

    private static double[] vector(double[] x, double[] mu, double[] sd) {
        double[] a = new double[x.length + 1];
        a[0] = 1;
        for (int j = 0; j < x.length; j++) a[j + 1] = (x[j] - mu[j]) / sd[j];
        return a;
    }

    static double sigmoide(double z) {
        return 1 / (1 + Math.exp(-Math.max(-35, Math.min(35, z))));
    }

    static Matriz matriz(List<Fotografia> datos, java.util.function.Predicate<Fotografia> predice) {
        int tp = 0, tn = 0, fp = 0, fn = 0;
        for (Fotografia f : datos) {
            boolean p = predice.test(f), y = f.compra() == 1;
            if (p && y) tp++; else if (!p && !y) tn++; else if (p) fp++; else fn++;
        }
        double prec = tp + fp > 0 ? (double) tp / (tp + fp) : 0, rec = tp + fn > 0 ? (double) tp / (tp + fn) : 0;
        double f1 = prec + rec > 0 ? 2 * prec * rec / (prec + rec) : 0;
        return new Matriz(datos.size(), tp, tn, fp, fn, r4(prec), r4(rec), r4(f1));
    }

    private static double r4(double v) { return Math.round(v * 10000) / 10000.0; }

    private static String rango(List<LocalDate> c) { return c.get(0) + " a " + c.get(c.size() - 1); }
}
