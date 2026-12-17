package com.greenservices;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.greenservices.analitica.*;
import com.greenservices.carga.CsvLector;
import com.greenservices.carga.LecturaPaquete;
import com.greenservices.carga.LectorPaquete;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.*;

/** Corre todo el motor sobre el paquete oficial y lo compara con 05_Validacion y con el prototipo. */
class PaqueteOficialTest {

    static final Path RAIZ = Path.of("src/test/resources/paquete");
    static LecturaPaquete lectura;
    static Datos.Negocio n;
    static Datos.Parametros p;

    @BeforeAll
    static void cargar() throws Exception {
        lectura = new LectorPaquete().leer(RAIZ, "ventas.csv");
        n = lectura.negocio();
        p = lectura.parametros();
    }

    @Test
    void lee_el_paquete_completo_sin_rechazos() {
        assertThat(lectura.rechazos()).isEmpty();
        assertThat(n.clientes()).hasSize(120);
        assertThat(n.productos()).hasSize(10);
        assertThat(n.ventas()).hasSize(1407);
        assertThat(n.instalaciones()).hasSize(243);
        assertThat(lectura.trm()).hasSize(669);
        assertThat(p.fechaCorte()).hasToString("2026-10-31");
    }

    @Test
    void totales_coinciden_con_la_referencia_oficial() {
        var r = ResumenClientes.calcular(n, p);
        var t = ResumenClientes.totales(r, n, p);
        assertThat(t.transaccionesConfirmadas()).isEqualTo(1371);
        assertThat(t.clientesFrios()).isEqualTo(41);
        assertThat(t.ingresoCop()).isEqualByComparingTo("5647449456.37");
        var v = Validacion.comparar(t, lectura.referencia());
        assertThat(v.todoCoincide()).as(v.toString()).isTrue();
        assertThat(v.comparacion()).hasSize(5);
    }

    @Test
    void resumen_por_cliente_coincide_fila_a_fila_con_la_referencia() throws Exception {
        var ref = CsvLector.leer(RAIZ.resolve("05_Validacion/Referencia_resumen_clientes.csv"), List.of("cliente_id"));
        Map<String, ResumenClientes.ResumenCliente> nuestro = ResumenClientes.calcular(n, p).stream()
                .collect(Collectors.toMap(ResumenClientes.ResumenCliente::clienteId, Function.identity()));
        assertThat(nuestro).hasSize(ref.filas().size());
        for (var f : ref.filas()) {
            var c = nuestro.get(f.get("cliente_id"));
            assertThat(c.transaccionesConfirmadas()).as(f.get("cliente_id")).isEqualTo(Integer.parseInt(f.get("transacciones_confirmadas")));
            assertThat(c.ingresoCop().doubleValue()).as(f.get("cliente_id")).isCloseTo(Double.parseDouble(f.get("ingreso_cop")), within(0.02));
            assertThat(String.valueOf(c.ultimaCompra())).isEqualTo(f.get("ultima_compra"));
            assertThat(String.valueOf(c.diasSinCompra())).isEqualTo(f.get("dias_sin_compra"));
            assertThat(c.frecuente()).isEqualTo(Boolean.parseBoolean(f.get("frecuente").toLowerCase()));
            assertThat(c.frio()).isEqualTo(Boolean.parseBoolean(f.get("frio").toLowerCase()));
            assertThat(c.sinCompras()).isEqualTo(Boolean.parseBoolean(f.get("sin_compras").toLowerCase()));
            assertThat(c.renovacionesProximas()).isEqualTo(Integer.parseInt(f.get("renovaciones_proximas")));
            assertThat(c.coberturasVencidas()).isEqualTo(Integer.parseInt(f.get("coberturas_vencidas")));
            assertThat(String.join("|", c.productosHistoricos())).isEqualTo(f.get("productos_historicos"));
            assertThat(c.prioridadRegla()).isEqualTo(f.get("prioridad_regla"));
        }
    }

    @Test
    void modelo_reproduce_las_metricas_oficiales() throws Exception {
        JsonNode ref = new ObjectMapper().readTree(Files.readString(RAIZ.resolve("05_Validacion/Referencia_metricas_modelo.json")));
        var m = ModeloCompra.entrenar(n, p);
        assertThat(m.umbral()).isEqualTo(ref.get("umbral_elegido_solo_en_validacion").asDouble());
        assertThat(m.entrenamientoHasta()).hasToString(ref.get("entrenamiento_hasta").asText());
        comparar(m.metricasValidacion(), ref.get("validacion"));
        comparar(m.metricasPrueba(), ref.get("prueba_modelo"));
        comparar(m.lineaBasePrueba(), ref.get("prueba_linea_base_compra_ultimos_30d"));
        for (int j = 0; j < 5; j++) assertThat(m.pesos()[j]).isCloseTo(ref.get("pesos").get(j).asDouble(), within(1e-9));
    }

    private static void comparar(ModeloCompra.Matriz m, JsonNode r) {
        assertThat(new int[]{m.n(), m.tp(), m.tn(), m.fp(), m.fn()})
                .containsExactly(r.get("n").asInt(), r.get("TP").asInt(), r.get("TN").asInt(), r.get("FP").asInt(), r.get("FN").asInt());
        assertThat(m.f1()).isEqualTo(r.get("F1").asDouble());
    }

    @Test
    void segmentos_y_renovaciones_coinciden_con_el_prototipo() throws Exception {
        var fichas = FichaClientes.calcular(n, p, null);
        Map<String, Long> seg = fichas.stream().collect(Collectors.groupingBy(FichaClientes.Ficha::segmento, Collectors.counting()));
        assertThat(seg).containsEntry("Frecuente", 58L).containsEntry("Frío", 41L)
                .containsEntry("En riesgo", 13L).containsEntry("Ocasional", 8L);
        var proto = CsvLector.leer(RAIZ.resolve("prototipo/prototipo_segmentos.csv"), List.of("cliente_id", "segmento"));
        Map<String, String> s = fichas.stream().collect(Collectors.toMap(FichaClientes.Ficha::clienteId, FichaClientes.Ficha::segmento));
        for (var f : proto.filas()) assertThat(s.get(f.get("cliente_id"))).as(f.get("cliente_id")).isEqualTo(f.get("segmento"));

        var ren = Renovaciones.calcular(n, p);
        assertThat(ren.stream().filter(r -> r.estado() == Renovaciones.Estado.PROXIMA)).hasSize(26);
        var protoRen = CsvLector.leer(RAIZ.resolve("prototipo/prototipo_renovaciones.csv"), List.of("cliente_id"));
        assertThat(ren).hasSize(protoRen.filas().size());
        Map<String, Long> dias = ren.stream().collect(Collectors.toMap(r -> r.clienteId() + "|" + r.productoId(), Renovaciones.Renovacion::diasParaVencer));
        for (var f : protoRen.filas())
            assertThat(dias.get(f.get("cliente_id") + "|" + f.get("producto_id"))).isEqualTo(Long.parseLong(f.get("dias_para_vencer")));
    }

    @Test
    void alertas_de_renovacion_y_reactivacion_coinciden_con_el_prototipo() throws Exception {
        var modelo = ModeloCompra.entrenar(n, p);
        Map<String, Double> prob = ModeloCompra.puntuar(modelo, n, p).stream()
                .collect(Collectors.toMap(ModeloCompra.Puntaje::clienteId, ModeloCompra.Puntaje::probabilidad));
        var fichas = FichaClientes.calcular(n, p, prob);
        var al = Alertas.generar(fichas, Renovaciones.calcular(n, p), p, modelo.umbral());
        Map<String, Long> tipos = al.stream().collect(Collectors.groupingBy(Alertas.Alerta::tipo, Collectors.counting()));
        // Prototipo: 37 vencidas, 26 próximas, 10 reactivación (las de «valioso en riesgo» dependen del modelo usado)
        assertThat(tipos).containsEntry(Alertas.RENOVACION_VENCIDA, 37L)
                .containsEntry(Alertas.RENOVACION_PROXIMA, 26L).containsEntry(Alertas.REACTIVACION, 10L);
        assertThat(al).allSatisfy(a -> assertThat(a.evidenciaId()).isNotBlank());
        assertThat(al.get(0).alertaId()).isEqualTo("AL-202610-0001");
        System.out.println("Alertas: " + tipos);
    }

    @Test
    void solo_los_segmentos_del_documento() {
        var fichas = FichaClientes.calcular(n, p, null);
        Set<String> doc = Set.of("Frecuente", "Ocasional", "Nuevo", "En riesgo", "Frío", "Sin compras");
        assertThat(fichas).allMatch(f -> doc.contains(f.segmento()));
        assertThat(fichas).hasSize(120);
    }

    @Test
    void archivo_con_incidencias_se_aisla_con_su_motivo() throws Exception {
        var l = new LectorPaquete().leer(RAIZ, "ventas_con_incidencias_OPCIONAL.csv");
        Set<String> motivos = l.rechazos().stream().map(LecturaPaquete.Rechazo::motivo).collect(Collectors.toSet());
        assertThat(motivos).contains("registro duplicado (venta_id repetido)", "cliente no existe en el maestro",
                "fecha vacía o inválida", "moneda distinta de COP o USD",
                "cantidad o precio no positivos (nota crédito o error)", "valor vacío", "producto no existe en el maestro");
        assertThat(l.rechazos()).hasSize(7);
        System.out.println("Rechazos: " + l.rechazos());
    }

    @Test
    void llamada_del_dia_prioriza_y_trae_oferta_y_whatsapp() {
        var m = ModeloCompra.entrenar(n, p);
        var prob = new java.util.HashMap<String, Double>();
        ModeloCompra.puntuar(m, n, p).forEach(x -> prob.put(x.clienteId(), x.probabilidad()));
        var fichas = FichaClientes.calcular(n, p, prob);
        var ren = Renovaciones.calcular(n, p);
        var al = Alertas.generar(fichas, ren, p, m.umbral());
        var l = LlamadaDelDia.calcular(fichas, ren, al, m.umbral());
        l.stream().limit(6).forEach(x -> System.out.println("LLAMADA " + x.posicion() + " " + x.clienteId() + " | " + x.razon() + " | " + x.porQue() + " | " + x.oferta() + " | " + x.porQueOferta() + " | " + x.mensajeWhatsapp()));
        System.out.println("LLAMADA razones " + l.stream().collect(java.util.stream.Collectors.groupingBy(LlamadaDelDia.Llamada::razon, java.util.stream.Collectors.counting())));
        assertThat(l).hasSizeGreaterThanOrEqualTo(5);
        assertThat(l.stream().map(LlamadaDelDia.Llamada::clienteId).distinct().count()).as("un cliente una vez").isEqualTo(l.size());
        assertThat(l.get(0).razon()).isEqualTo(Alertas.RENOVACION_VENCIDA);
        assertThat(l.subList(0, 5).stream().map(LlamadaDelDia.Llamada::razon).distinct().count()).as("los 5 del día mezclan razones").isGreaterThanOrEqualTo(4);
        assertThat(l).allSatisfy(x -> {
            assertThat(x.oferta()).isNotBlank();
            assertThat(x.enlaceWhatsapp()).startsWith("https://wa.me/?text=");
            assertThat(x.mensajeWhatsapp()).contains(x.nombre());
            assertThat(x.enlaceCorreo()).startsWith("mailto:?subject=");
            assertThat(x.guionLlamada()).contains(x.oferta());
        });
    }
}
