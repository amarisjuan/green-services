package com.greenservices.analitica;

import com.greenservices.repositorio.NegocioRepositorio;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Calcula todo sobre una foto de la base. La foto se guarda en memoria y se descarta
 * al cargar datos o cambiar parámetros (los datos son pequeños: ~3.000 filas).
 */
@Service
public class AnaliticaService {

    private final NegocioRepositorio repo;
    private volatile Foto foto;

    public AnaliticaService(NegocioRepositorio repo) { this.repo = repo; }

    public record Foto(Datos.Negocio negocio, Datos.Parametros parametros, ModeloCompra.Resultado modelo,
                       List<ResumenClientes.ResumenCliente> resumen, ResumenClientes.Totales totales,
                       List<FichaClientes.Ficha> fichas, List<Renovaciones.Renovacion> renovaciones,
                       List<Alertas.Alerta> alertas, Validacion.Resultado validacion, String avisoModelo) {}

    public record IngresoMensual(LocalDate mes, int transacciones, BigDecimal ingresoCop, BigDecimal ingresoUsdEnCop) {}

    public void invalidar() { foto = null; }

    public Foto foto() {
        Foto f = foto;
        if (f == null) {
            synchronized (this) {
                if (foto == null) foto = calcular();
                f = foto;
            }
        }
        return f;
    }

    private Foto calcular() {
        Datos.Parametros p = repo.parametros().orElseThrow(() -> new SinDatosException(
                "No hay parámetros ni datos cargados. Cargue el paquete con POST /api/cargas."));
        Datos.Negocio n = repo.negocio();
        if (n.ventas().isEmpty()) throw new SinDatosException("No hay ventas cargadas. Cargue el paquete con POST /api/cargas.");
        ModeloCompra.Resultado modelo = null;
        String aviso = null;
        Map<String, Double> prob = Map.of();
        try {
            modelo = ModeloCompra.entrenar(n, p);
            prob = ModeloCompra.puntuar(modelo, n, p).stream()
                    .collect(Collectors.toMap(ModeloCompra.Puntaje::clienteId, ModeloCompra.Puntaje::probabilidad));
        } catch (IllegalStateException e) {
            aviso = "Modelo no disponible: " + e.getMessage() + ". Las alertas usan la regla de atraso frente al ciclo de compra.";
        }
        var resumen = ResumenClientes.calcular(n, p);
        var totales = ResumenClientes.totales(resumen, n, p);
        var fichas = FichaClientes.calcular(n, p, prob);
        var ren = Renovaciones.calcular(n, p);
        var alertas = Alertas.generar(fichas, ren, p, modelo == null ? null : modelo.umbral());
        var val = Validacion.comparar(totales, repo.referencia());
        return new Foto(n, p, modelo, resumen, totales, fichas, ren, alertas, val, aviso);
    }

    public List<IngresoMensual> ingresoMensual() {
        Foto f = foto();
        Map<LocalDate, List<Datos.Venta>> m = f.negocio().ventas().stream()
                .filter(v -> v.confirmada() && !v.fecha().isAfter(f.parametros().fechaCorte()))
                .collect(Collectors.groupingBy(v -> v.fecha().withDayOfMonth(1), TreeMap::new, Collectors.toList()));
        return m.entrySet().stream().map(e -> new IngresoMensual(e.getKey(), e.getValue().size(),
                suma(e.getValue()), suma(e.getValue().stream().filter(v -> v.moneda().equals("USD")).toList()))).toList();
    }

    private static BigDecimal suma(List<Datos.Venta> vs) {
        return vs.stream().map(Datos.Venta::importeCop).reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
    }

    public static class SinDatosException extends RuntimeException {
        public SinDatosException(String m) { super(m); }
    }
}
