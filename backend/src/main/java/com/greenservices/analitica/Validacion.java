package com.greenservices.analitica;

import java.math.BigDecimal;
import java.util.*;

/** Compara lo calculado contra las cifras oficiales de 05_Validacion. */
public final class Validacion {
    private Validacion() {}

    public record Fila(String indicador, BigDecimal referencia, BigDecimal calculado, boolean coincide, String nota) {}

    public record Resultado(boolean todoCoincide, List<Fila> comparacion) {}

    /** Tolerancia de 1 COP en el ingreso: la referencia se sumó en coma flotante (…456,36) y el valor exacto es …456,3725. */
    public static Resultado comparar(ResumenClientes.Totales t, Map<String, BigDecimal> referencia) {
        Map<String, BigDecimal> nuestro = new LinkedHashMap<>();
        nuestro.put("clientes", BigDecimal.valueOf(t.clientes()));
        nuestro.put("transacciones_confirmadas", BigDecimal.valueOf(t.transaccionesConfirmadas()));
        nuestro.put("ingreso_cop", t.ingresoCop());
        nuestro.put("clientes_frios", BigDecimal.valueOf(t.clientesFrios()));
        nuestro.put("renovaciones_proximas", BigDecimal.valueOf(t.renovacionesProximas()));
        List<Fila> filas = new ArrayList<>();
        for (var e : nuestro.entrySet()) {
            BigDecimal ref = referencia.get(e.getKey());
            if (ref == null) continue;
            BigDecimal tol = e.getKey().equals("ingreso_cop") ? BigDecimal.ONE : BigDecimal.ZERO;
            boolean ok = ref.subtract(e.getValue()).abs().compareTo(tol) <= 0;
            filas.add(new Fila(e.getKey(), ref, e.getValue(), ok,
                    e.getKey().equals("ingreso_cop") ? "Tolerancia ±1 COP por redondeo de la referencia" : null));
        }
        return new Resultado(!filas.isEmpty() && filas.stream().allMatch(Fila::coincide), filas);
    }
}
