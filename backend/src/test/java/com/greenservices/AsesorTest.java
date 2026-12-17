package com.greenservices;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.greenservices.analitica.*;
import com.greenservices.asesor.Asesor;
import com.greenservices.asesor.McpServidor;
import com.greenservices.carga.LectorPaquete;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.*;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** Asesor comercial (servidor MCP) sobre el paquete oficial, sin base de datos ni servidor de correo. */
class AsesorTest {

    static AnaliticaService.Foto foto;
    static final ObjectMapper JSON = new ObjectMapper();

    /** Envíos de mentira: registra lo que se habría enviado. */
    static class EnviosFalsos implements Asesor.Envios {
        boolean smtp = true;
        String modo = "PRUEBA";
        List<List<LlamadaDelDia.Llamada>> campanas = new ArrayList<>();
        List<String> internos = new ArrayList<>();
        public boolean smtpConfigurado() { return smtp; }
        public String modo() { return modo; }
        public String correoPrueba() { return "yo@ejemplo.com"; }
        public Map<String, String> correosClientes() { return Map.of("CLI025", "compras@cliente025.co"); }
        public String enviarCampana(List<LlamadaDelDia.Llamada> l, boolean r) { campanas.add(l); return l.size() + " enviados."; }
        public void enviarInterno(String para, String asunto, String texto, String html) { internos.add(para); }
    }

    @BeforeAll
    static void cargar() throws Exception {
        var l = new LectorPaquete().leer(Path.of("src/test/resources/paquete"), "ventas.csv");
        var n = l.negocio();
        var p = l.parametros();
        var modelo = ModeloCompra.entrenar(n, p);
        Map<String, Double> prob = ModeloCompra.puntuar(modelo, n, p).stream()
                .collect(Collectors.toMap(ModeloCompra.Puntaje::clienteId, ModeloCompra.Puntaje::probabilidad));
        var resumen = ResumenClientes.calcular(n, p);
        var fichas = FichaClientes.calcular(n, p, prob);
        var ren = Renovaciones.calcular(n, p);
        foto = new AnaliticaService.Foto(n, p, modelo, resumen, ResumenClientes.totales(resumen, n, p), fichas, ren,
                Alertas.generar(fichas, ren, p, modelo.umbral()), null, null);
    }

    static Asesor asesor(EnviosFalsos e) { return new Asesor(() -> foto, e, Clock.fixed(Instant.parse("2026-11-30T12:00:00Z"), ZoneId.of("America/Bogota"))); }

    @Test
    void llamar_hoy_coincide_con_la_llamada_del_dia() {
        String r = asesor(new EnviosFalsos()).llamarHoy(5);
        assertThat(r).contains("CLI025", "CLI089", "CLI003", "Renovación de Licencia de gestión documental", "Datos de prueba");
    }

    @Test
    void ficha_de_reunion_acepta_codigo_corto() {
        String r = asesor(new EnviosFalsos()).fichaReunion("025");
        assertThat(r).contains("Cliente de prueba 025", "Coberturas instaladas", "Riesgos y alertas", "Qué ofrecerle", "Guion sugerido");
        assertThat(asesor(new EnviosFalsos()).fichaReunion("CLI999")).contains("No encontré");
    }

    @Test
    void renovaciones_del_periodo() {
        String r = asesor(new EnviosFalsos()).renovaciones(null, 45, false);
        long filas = r.lines().filter(x -> x.startsWith("- **")).count();
        assertThat(filas).as("las 26 renovaciones próximas oficiales están en los 45 días").isGreaterThanOrEqualTo(26);
        assertThat(asesor(new EnviosFalsos()).renovaciones("2026-11", null, true)).contains("noviembre de 2026", "Ya vencidas");
    }

    @Test
    void simulador_de_clientes_frios() {
        String r = asesor(new EnviosFalsos()).simular(10, null, null);
        assertThat(r).contains("recuperar 10 clientes del segmento Frío", "al año", "30%");
        assertThat(r.lines().filter(x -> x.startsWith("- Cliente")).count()).isEqualTo(10);
    }

    @Test
    void campana_exige_vista_previa_codigo_y_aprobacion() {
        var e = new EnviosFalsos();
        var a = asesor(e);
        String vista = a.prepararCampanaRenovacion("AMBAS", 10);
        assertThat(vista).contains("Todavía no se ha enviado nada", "PRUEBA", "va al correo de prueba");
        assertThat(e.campanas).isEmpty();
        var m = Pattern.compile("GS-[A-Z0-9]{6}").matcher(vista);
        assertThat(m.find()).isTrue();
        String codigo = m.group();

        assertThat(a.enviarCampana(codigo, false, false)).contains("falta la aprobación");
        assertThat(a.enviarCampana("GS-XXXXXX", true, false)).contains("no existe");
        e.modo = "REAL";
        assertThat(a.enviarCampana(codigo, true, false)).contains("modo REAL");
        assertThat(e.campanas).isEmpty();
        e.modo = "PRUEBA";
        assertThat(a.enviarCampana(codigo, true, false)).contains("10 enviados");
        assertThat(e.campanas).hasSize(1);
        assertThat(e.campanas.get(0)).allMatch(l -> l.razon().startsWith("Renovación"));
        assertThat(a.enviarCampana(codigo, true, false)).as("el código se usa una sola vez").contains("no existe");
    }

    @Test
    void sin_smtp_no_se_envia_nada() {
        var e = new EnviosFalsos();
        e.smtp = false;
        var a = asesor(e);
        var m = Pattern.compile("GS-[A-Z0-9]{6}").matcher(a.prepararCampanaRenovacion(null, 5));
        assertThat(m.find()).isTrue();
        assertThat(a.enviarCampana(m.group(), true, false)).contains("No se envió nada");
        assertThat(a.enviarInforme("gerente@ejemplo.com")).contains("No se envió");
        assertThat(e.campanas).isEmpty();
        assertThat(e.internos).isEmpty();
    }

    @Test
    void informe_semanal() {
        var i = asesor(new EnviosFalsos()).informeSemanal();
        assertThat(i.texto()).contains("Qué pasó", "Dinero en juego", "A quién llamar");
        assertThat(i.html()).contains("<h1", "<li>").doesNotContain("**");
    }

    @Test
    void protocolo_mcp() throws Exception {
        var s = new McpServidor(JSON, asesor(new EnviosFalsos()));
        JsonNode ini = s.atender(JSON.readTree("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{\"protocolVersion\":\"2025-06-18\"}}"));
        assertThat(ini.at("/result/protocolVersion").asText()).isEqualTo("2025-06-18");
        assertThat(ini.at("/result/capabilities/tools").isObject()).isTrue();
        assertThat(s.atender(JSON.readTree("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}"))).isNull();

        JsonNode lista = s.atender(JSON.readTree("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\"}"));
        List<String> nombres = new ArrayList<>();
        lista.at("/result/tools").forEach(t -> nombres.add(t.get("name").asText()));
        assertThat(nombres).contains("llamar_hoy", "renovaciones_por_vencer", "preparar_reunion", "simular_recuperacion",
                "informe_semanal", "preparar_campana_renovacion", "enviar_campana");
        lista.at("/result/tools").forEach(t -> {
            if (t.get("name").asText().equals("enviar_campana")) assertThat(t.at("/annotations/destructiveHint").asBoolean()).isTrue();
        });

        JsonNode r = s.atender(JSON.readTree("{\"jsonrpc\":\"2.0\",\"id\":\"a\",\"method\":\"tools/call\",\"params\":{\"name\":\"preparar_reunion\",\"arguments\":{\"cliente\":\"025\"}}}"));
        assertThat(r.get("id").asText()).isEqualTo("a");
        assertThat(r.at("/result/isError").asBoolean()).isFalse();
        assertThat(r.at("/result/content/0/text").asText()).contains("Cliente de prueba 025");

        assertThat(s.atender(JSON.readTree("{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"tools/call\",\"params\":{\"name\":\"no_existe\"}}"))
                .at("/result/isError").asBoolean()).isTrue();
        assertThat(s.atender(JSON.readTree("{\"jsonrpc\":\"2.0\",\"id\":4,\"method\":\"otra_cosa\"}")).at("/error/code").asInt()).isEqualTo(-32601);
    }
}
