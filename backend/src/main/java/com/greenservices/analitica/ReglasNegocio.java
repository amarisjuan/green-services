package com.greenservices.analitica;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Set;

/**
 * Reglas de negocio del reto (02_Documentacion/Guia_estudiante y Diccionario_de_datos).
 * Todas las cifras del sistema pasan por aquí para que haya una sola definición.
 */
public final class ReglasNegocio {
    private ReglasNegocio() {}

    public static final String ESTADO_CONFIRMADA = "Confirmada";
    public static final String ESTADO_ANULADA = "Anulada";
    public static final Set<String> MONEDAS = Set.of("COP", "USD");
    private static final BigDecimal CIEN = BigDecimal.valueOf(100);

    /** cantidad × precio_unitario × (1 − descuento_pct/100), en la moneda de origen. */
    public static BigDecimal importeOrigen(int cantidad, BigDecimal precioUnitario, BigDecimal descuentoPct) {
        BigDecimal factor = BigDecimal.ONE.subtract(descuentoPct.divide(CIEN, 10, RoundingMode.HALF_UP));
        return precioUnitario.multiply(BigDecimal.valueOf(cantidad)).multiply(factor).setScale(4, RoundingMode.HALF_UP);
    }

    /** COP no se convierte; USD se multiplica por la TRM de la MISMA fecha. Nunca se asume una tasa. */
    public static BigDecimal aPesos(BigDecimal importeOrigen, String moneda, BigDecimal trmDelDia) {
        return switch (moneda) {
            case "COP" -> importeOrigen;
            case "USD" -> {
                if (trmDelDia == null) throw new IllegalArgumentException("Venta en USD sin TRM para su fecha");
                yield importeOrigen.multiply(trmDelDia).setScale(4, RoundingMode.HALF_UP);
            }
            default -> throw new IllegalArgumentException("Moneda no admitida: " + moneda);
        };
    }

    public static long dias(LocalDate desde, LocalDate hasta) {
        return ChronoUnit.DAYS.between(desde, hasta);
    }

    /** Frecuente: al menos N operaciones confirmadas acumuladas al corte. */
    public static boolean esFrecuente(int transacciones, Datos.Parametros p) {
        return transacciones >= p.frecuenteMinTransacciones();
    }

    /** Frío: 90 días o más sin compra confirmada. Un cliente sin compras NO es frío (categoría aparte). */
    public static boolean esFrio(Long diasSinCompra, Datos.Parametros p) {
        return diasSinCompra != null && diasSinCompra >= p.frioDiasSinCompra();
    }

    /** Renovación próxima: fecha_fin entre el corte y corte + N días, ambos incluidos. */
    public static boolean esRenovacionProxima(LocalDate fechaFin, Datos.Parametros p) {
        long d = dias(p.fechaCorte(), fechaFin);
        return d >= 0 && d <= p.renovacionDias();
    }

    /** Vencida: fecha_fin anterior al corte. */
    public static boolean esCoberturaVencida(LocalDate fechaFin, Datos.Parametros p) {
        return fechaFin.isBefore(p.fechaCorte());
    }

    /** Prioridad transparente (regla, no probabilidad): fríos, luego cobertura, luego el resto. */
    public static String prioridadRegla(boolean frio, int renovacionesProximas, int coberturasVencidas) {
        if (frio) return "Revisar cliente frío";
        if (renovacionesProximas > 0 || coberturasVencidas > 0) return "Revisar cobertura";
        return "Seguimiento habitual";
    }
}
