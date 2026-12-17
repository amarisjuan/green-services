package com.greenservices.web;

import com.greenservices.analitica.*;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api")
public class AnaliticaController {

    private final AnaliticaService analitica;
    private final com.greenservices.envios.EnvioRepositorio envios;
    private final com.greenservices.repositorio.NegocioRepositorio negocio;

    public AnaliticaController(AnaliticaService analitica, com.greenservices.envios.EnvioRepositorio envios,
                               com.greenservices.repositorio.NegocioRepositorio negocio) {
        this.analitica = analitica;
        this.envios = envios;
        this.negocio = negocio;
    }

    /** Ventas confirmadas por línea de negocio: producto, fecha, monto en dólares, TRM aplicada y valor en pesos. */
    @GetMapping("/ventas/lineas")
    public VentasPorLinea.Informe ventasPorLinea() {
        var f = analitica.foto();
        return VentasPorLinea.calcular(f.negocio(), f.parametros(), negocio.lineasProducto());
    }

    /** Una fila de la tabla "¿Cómo está la cartera de clientes?" del informe de la data. */
    public record SegmentoCartera(String segmento, long clientes, java.math.BigDecimal ventas12mCop,
                                  java.math.BigDecimal ventasHistoricasCop, Double medianaDiasSinComprar) {}

    public record Tablero(ResumenClientes.Totales totales, Map<String, Long> segmentos, List<SegmentoCartera> cartera,
                          Map<String, Long> alertasPorTipo,
                          long clientesConBaseInstalada, String aclaracion) {}

    /** Indicadores comerciales al corte. */
    @GetMapping("/resumen")
    public Tablero resumen() {
        var f = analitica.foto();
        Map<String, Long> seg = new TreeMap<>(), al = new TreeMap<>();
        f.fichas().forEach(x -> seg.merge(x.segmento(), 1L, Long::sum));
        f.alertas().forEach(x -> al.merge(x.tipo(), 1L, Long::sum));
        return new Tablero(f.totales(), seg, cartera(), al, f.fichas().stream().filter(FichaClientes.Ficha::baseInstalada).count(),
                "Indicadores de prueba. No son resultados reales de Green Services.");
    }

    private static final List<String> ORDEN_SEGMENTOS = List.of("Frecuente", "Ocasional", "Nuevo", "En riesgo", "Frío", "Sin compras");

    /** Segmentos del documento: clientes, ventas 12 meses, ventas históricas y mediana de días sin comprar. */
    @GetMapping("/segmentos")
    public List<SegmentoCartera> cartera() {
        var fichas = analitica.foto().fichas();
        List<String> orden = new ArrayList<>(ORDEN_SEGMENTOS);
        fichas.stream().map(FichaClientes.Ficha::segmento).distinct().filter(s -> !orden.contains(s)).forEach(orden::add);
        return orden.stream().map(s -> {
            var del = fichas.stream().filter(x -> s.equals(x.segmento())).toList();
            var dias = del.stream().map(FichaClientes.Ficha::recenciaDias).filter(Objects::nonNull).sorted().toList();
            Double mediana = dias.isEmpty() ? null : dias.size() % 2 == 1 ? dias.get(dias.size() / 2).doubleValue()
                    : (dias.get(dias.size() / 2 - 1) + dias.get(dias.size() / 2)) / 2.0;
            return new SegmentoCartera(s, del.size(), suma(del, FichaClientes.Ficha::ventas12mCop),
                    suma(del, FichaClientes.Ficha::ventasHistoricasCop), mediana);
        }).filter(x -> x.clientes() > 0).toList();
    }

    private static java.math.BigDecimal suma(List<FichaClientes.Ficha> l, java.util.function.Function<FichaClientes.Ficha, java.math.BigDecimal> g) {
        return l.stream().map(g).filter(Objects::nonNull).reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
    }

    /** Vista por cliente con las reglas oficiales del paquete (igual a Referencia_resumen_clientes.csv). */
    @GetMapping("/resumen-clientes")
    public List<ResumenClientes.ResumenCliente> resumenClientes(@RequestParam(required = false) String prioridad) {
        return analitica.foto().resumen().stream()
                .filter(r -> prioridad == null || prioridad.equalsIgnoreCase(r.prioridadRegla())).toList();
    }

    @GetMapping("/renovaciones")
    public List<Renovaciones.Renovacion> renovaciones(@RequestParam(required = false) Renovaciones.Estado estado) {
        return analitica.foto().renovaciones().stream()
                .filter(r -> estado == null || r.estado() == estado)
                .sorted(Comparator.comparingLong(Renovaciones.Renovacion::diasParaVencer)).toList();
    }

    @GetMapping("/alertas")
    public List<Alertas.Alerta> alertas(@RequestParam(required = false) String tipo, @RequestParam(required = false) String prioridad) {
        return analitica.foto().alertas().stream()
                .filter(a -> tipo == null || tipo.equalsIgnoreCase(a.tipo()))
                .filter(a -> prioridad == null || prioridad.equalsIgnoreCase(a.prioridad())).toList();
    }

    /** Llamada del día: los clientes a llamar primero (por defecto 5), con razón, oferta y mensaje de WhatsApp. */
    @GetMapping("/llamada-del-dia")
    public List<LlamadaDelDia.Llamada> llamadaDelDia(@RequestParam(defaultValue = "5") int cantidad,
                                                     @RequestParam(defaultValue = "0") int desde) {
        var f = analitica.foto();
        var todas = LlamadaDelDia.calcular(f.fichas(), f.renovaciones(), f.alertas(), f.modelo() == null ? null : f.modelo().umbral());
        int i = Math.max(0, Math.min(desde, todas.size()));
        var contactos = envios.contactos();
        return todas.subList(i, Math.min(todas.size(), i + Math.max(1, Math.min(cantidad, 50)))).stream()
                .map(l -> { var k = contactos.get(l.clienteId()); return k == null ? l : LlamadaDelDia.conCorreo(l, (String) k.get("correo")); })
                .toList();
    }

    public record EstadoModelo(ModeloCompra.Resultado modelo, String aviso) {}

    /** Métricas del modelo de compra a N días, probado con partición temporal y comparado con la regla base. */
    @GetMapping("/modelo")
    public EstadoModelo modelo() {
        var f = analitica.foto();
        return new EstadoModelo(f.modelo(), f.avisoModelo());
    }

    @GetMapping("/ingresos/mensual")
    public List<AnaliticaService.IngresoMensual> ingresoMensual() { return analitica.ingresoMensual(); }

    @GetMapping("/productos")
    public List<Datos.Producto> productos() { return analitica.foto().negocio().productos(); }

    // ---------------- umbrales vigentes (parametros_prueba.json), solo lectura

    @GetMapping("/parametros")
    public Datos.Parametros parametros() { return analitica.foto().parametros(); }
}
