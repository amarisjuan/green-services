package com.greenservices.asesor;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.greenservices.analitica.AnaliticaService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.function.Function;

/**
 * Servidor MCP (Model Context Protocol) del «Asesor comercial Green Services».
 * Habla JSON-RPC 2.0: initialize, tools/list, tools/call y ping. El transporte HTTP está en {@link McpController}.
 */
public class McpServidor {

    private static final Logger log = LoggerFactory.getLogger(McpServidor.class);
    static final List<String> VERSIONES = List.of("2025-06-18", "2025-03-26", "2024-11-05");
    static final String NOMBRE = "asesor-comercial-green-services";

    private final ObjectMapper json;
    private final Asesor asesor;
    private final Map<String, Herramienta> herramientas = new LinkedHashMap<>();

    record Herramienta(String nombre, String titulo, String descripcion, ObjectNode esquema, boolean soloLectura,
                       Function<JsonNode, String> ejecutar) {}

    public McpServidor(ObjectMapper json, Asesor asesor) {
        this.json = json;
        this.asesor = asesor;
        registrar();
    }

    // ------------------------------------------------------------------ herramientas

    private void registrar() {
        agregar("llamar_hoy", "¿A quién llamo hoy?",
                "Lista de clientes a llamar hoy, ordenados por urgencia, con la razón, qué ofrecerles, el dinero en juego y un mensaje listo. "
                        + "Úsela para «¿a quién llamo hoy y qué le ofrezco?».",
                esquema().num("cantidad", "Cuántos clientes (1 a 20). Por defecto 5."), true,
                a -> asesor.llamarHoy(entero(a, "cantidad", 5)));

        agregar("renovaciones_por_vencer", "Renovaciones por vencer",
                "Coberturas de clientes que vencen en un mes (AAAA-MM) o en los próximos N días desde la fecha de corte de los datos. "
                        + "Para «este mes» sin más detalle use dias = 30. Puede incluir las ya vencidas en los últimos 90 días.",
                esquema().txt("mes", "Mes en formato AAAA-MM, por ejemplo 2026-11. Opcional.")
                        .num("dias", "Días desde la fecha de corte (por defecto 30). Se ignora si hay mes.")
                        .bool("incluir_vencidas", "Incluir las coberturas vencidas en los últimos 90 días."), true,
                a -> asesor.renovaciones(texto(a, "mes"), a.hasNonNull("dias") ? a.get("dias").asInt() : null, a.path("incluir_vencidas").asBoolean(false)));

        agregar("resumen_negocio", "Resumen del negocio",
                "Foto general: ventas confirmadas, ventas de 12 meses, segmentos de clientes y alertas con el dinero en juego.",
                esquema(), true, a -> asesor.resumenNegocio());

        agregar("buscar_clientes", "Buscar clientes",
                "Busca clientes por segmento (Frecuente, Ocasional, Nuevo, En riesgo, Frío, Sin compras), ciudad o sector.",
                esquema().txt("segmento", "Segmento, opcional.").txt("ciudad", "Ciudad, opcional.").txt("sector", "Sector, opcional.")
                        .num("limite", "Máximo de clientes a mostrar (por defecto 20)."), true,
                a -> asesor.buscarClientes(texto(a, "segmento"), texto(a, "ciudad"), texto(a, "sector"), entero(a, "limite", 20)));

        agregar("preparar_reunion", "Preparar reunión con un cliente",
                "Ficha de una página para reunirse con un cliente: historial de compras, coberturas, riesgos, qué ofrecerle y guion. "
                        + "Úsela para «voy a ver al cliente 025 mañana».",
                esquema().txt("cliente", "Código del cliente (025, CLI025) o su nombre.").req("cliente"), true,
                a -> asesor.fichaReunion(texto(a, "cliente")));

        agregar("preparar_correo_cliente", "Preparar correo para un cliente",
                "Redacta el correo (asunto y cuerpo) para un cliente según su situación. No lo envía.",
                esquema().txt("cliente", "Código del cliente (025, CLI025) o su nombre.").req("cliente"), true,
                a -> asesor.correoCliente(texto(a, "cliente")));

        agregar("simular_recuperacion", "Simulador de recuperación",
                "Calcula cuánto se ganaría al año si se recuperan N clientes de un segmento (por defecto Frío), con una tasa de éxito opcional. "
                        + "Úsela para «¿qué pasa si recupero 10 clientes fríos?».",
                esquema().num("cantidad", "Cuántos clientes recuperar.").txt("segmento", "Segmento (por defecto Frío).")
                        .num("tasa_exito", "Porcentaje de éxito esperado, 1 a 100 (por defecto 100).").req("cantidad"), true,
                a -> asesor.simular(entero(a, "cantidad", 10), texto(a, "segmento"), a.hasNonNull("tasa_exito") ? a.get("tasa_exito").asInt() : null));

        agregar("informe_semanal", "Informe del lunes",
                "Informe de la semana para el gerente: qué pasó, a quién llamar y cuánto dinero está en juego. Solo lo muestra.",
                esquema(), true, a -> asesor.informeSemanal().texto());

        agregar("enviar_informe_semanal", "Enviar el informe del lunes por correo",
                "Envía el informe semanal a un correo interno (el gerente). Úsela solo si el usuario lo pide y da el correo.",
                esquema().txt("correo", "Correo del destinatario.").req("correo"), false,
                a -> asesor.enviarInforme(texto(a, "correo")));

        agregar("preparar_campana_renovacion", "Preparar campaña de renovación (vista previa)",
                "Paso 1 de 2. Arma la campaña de correos de renovación y muestra destinatarios, modo de envío y un ejemplo. "
                        + "NO envía nada. Devuelve un código de aprobación. Muestre la vista previa al usuario y pregúntele si la aprueba.",
                esquema().txt("estado", "VENCIDA, PROXIMA o AMBAS (por defecto AMBAS).").num("limite", "Máximo de clientes (por defecto 20, tope 50)."), true,
                a -> asesor.prepararCampanaRenovacion(texto(a, "estado"), entero(a, "limite", 20)));

        agregar("enviar_campana", "Enviar campaña aprobada",
                "Paso 2 de 2. Envía la campaña preparada. Úsela SOLO después de que el usuario vio la vista previa y dijo explícitamente que la aprueba. "
                        + "Pasa por el módulo de envíos del tablero: en modo PRUEBA todo llega al correo de prueba. En modo REAL exige confirmar_real.",
                esquema().txt("codigo", "Código de aprobación que dio preparar_campana_renovacion.")
                        .bool("aprobado_por_el_usuario", "true solo si el usuario aprobó el envío en esta conversación.")
                        .bool("confirmar_real", "true solo si el tablero está en modo REAL y el usuario confirmó que va a clientes reales.")
                        .req("codigo").req("aprobado_por_el_usuario"), false,
                a -> asesor.enviarCampana(texto(a, "codigo"), a.path("aprobado_por_el_usuario").asBoolean(false), a.path("confirmar_real").asBoolean(false)));
    }

    private void agregar(String nombre, String titulo, String desc, Esquema e, boolean soloLectura, Function<JsonNode, String> f) {
        herramientas.put(nombre, new Herramienta(nombre, titulo, desc, e.nodo, soloLectura, f));
    }

    // ------------------------------------------------------------------ JSON-RPC

    /** Atiende un mensaje (o lote). Devuelve null cuando no hay respuesta (notificaciones). */
    public JsonNode atender(JsonNode entrada) {
        if (entrada == null || entrada.isMissingNode()) return error(null, -32700, "Mensaje vacío o JSON inválido");
        if (entrada.isArray()) {
            ArrayNode out = json.createArrayNode();
            entrada.forEach(m -> { var r = uno(m); if (r != null) out.add(r); });
            return out.isEmpty() ? null : out;
        }
        return uno(entrada);
    }

    private JsonNode uno(JsonNode m) {
        if (!m.isObject() || !m.has("method")) return m.has("id") ? null : error(null, -32600, "Solicitud inválida"); // respuestas del cliente: se ignoran
        JsonNode id = m.get("id");
        String metodo = m.get("method").asText();
        if (id == null || id.isNull()) return null; // notificación (initialized, cancelled…)
        JsonNode p = m.path("params");
        try {
            return switch (metodo) {
                case "initialize" -> ok(id, inicializar(p));
                case "ping" -> ok(id, json.createObjectNode());
                case "tools/list" -> ok(id, listar());
                case "tools/call" -> ok(id, llamar(p));
                case "resources/list" -> ok(id, json.createObjectNode().set("resources", json.createArrayNode()));
                case "prompts/list" -> ok(id, json.createObjectNode().set("prompts", json.createArrayNode()));
                default -> error(id, -32601, "Método no soportado: " + metodo);
            };
        } catch (Exception e) {
            log.warn("Error MCP en {}: {}", metodo, e.toString());
            return error(id, -32603, "Error interno: " + e.getMessage());
        }
    }

    private ObjectNode inicializar(JsonNode p) {
        String pedida = p.path("protocolVersion").asText("");
        ObjectNode r = json.createObjectNode();
        r.put("protocolVersion", VERSIONES.contains(pedida) ? pedida : VERSIONES.get(0));
        r.putObject("capabilities").putObject("tools").put("listChanged", false);
        r.putObject("serverInfo").put("name", NOMBRE).put("title", "Asesor comercial Green Services").put("version", "1.0.0");
        r.put("instructions", """
                Eres el asesor comercial de Green Services. Responde en español sencillo, con cifras en pesos colombianos (COP).
                Usa las herramientas para cada dato: no inventes clientes ni cifras. Los datos son de prueba y tienen una fecha de corte.
                Para enviar correos usa siempre dos pasos: preparar_campana_renovacion (vista previa) y, solo con la aprobación explícita
                del usuario, enviar_campana. Nunca envíes sin que el usuario haya dicho que sí.""");
        return r;
    }

    private ObjectNode listar() {
        ObjectNode r = json.createObjectNode();
        ArrayNode l = r.putArray("tools");
        herramientas.values().forEach(h -> {
            ObjectNode t = l.addObject();
            t.put("name", h.nombre()).put("title", h.titulo()).put("description", h.descripcion());
            t.set("inputSchema", h.esquema());
            ObjectNode an = t.putObject("annotations");
            an.put("title", h.titulo()).put("readOnlyHint", h.soloLectura()).put("destructiveHint", !h.soloLectura())
                    .put("idempotentHint", h.soloLectura()).put("openWorldHint", !h.soloLectura());
        });
        return r;
    }

    private ObjectNode llamar(JsonNode p) {
        String nombre = p.path("name").asText("");
        var h = herramientas.get(nombre);
        if (h == null) return resultado("No existe la herramienta «" + nombre + "».", true);
        JsonNode args = p.path("arguments").isObject() ? p.get("arguments") : json.createObjectNode();
        try {
            return resultado(h.ejecutar().apply(args), false);
        } catch (AnaliticaService.SinDatosException e) {
            return resultado("Todavía no hay datos en la base. Abra el tablero (http://localhost:8080) y use «Cargar datos ahora». " + e.getMessage(), true);
        } catch (Exception e) {
            log.warn("Falló la herramienta {}: {}", nombre, e.toString());
            return resultado("No se pudo completar «" + h.titulo() + "»: " + e.getMessage(), true);
        }
    }

    private ObjectNode resultado(String texto, boolean esError) {
        ObjectNode r = json.createObjectNode();
        r.putArray("content").addObject().put("type", "text").put("text", texto);
        r.put("isError", esError);
        return r;
    }

    private ObjectNode ok(JsonNode id, JsonNode res) {
        ObjectNode r = json.createObjectNode().put("jsonrpc", "2.0");
        r.set("id", id);
        r.set("result", res);
        return r;
    }

    ObjectNode error(JsonNode id, int codigo, String msg) {
        ObjectNode r = json.createObjectNode().put("jsonrpc", "2.0");
        r.set("id", id == null ? json.nullNode() : id);
        r.putObject("error").put("code", codigo).put("message", msg);
        return r;
    }

    // ------------------------------------------------------------------ apoyo

    private static String texto(JsonNode a, String k) { return a.hasNonNull(k) ? a.get(k).asText() : null; }

    private static int entero(JsonNode a, String k, int defecto) { return a.hasNonNull(k) ? a.get(k).asInt(defecto) : defecto; }

    private Esquema esquema() { return new Esquema(json); }

    /** Constructor pequeño de JSON Schema para los argumentos. */
    static final class Esquema {
        final ObjectNode nodo;
        private final ObjectNode props;
        private final ArrayNode requeridos;

        Esquema(ObjectMapper json) {
            nodo = json.createObjectNode().put("type", "object");
            props = nodo.putObject("properties");
            requeridos = nodo.putArray("required");
        }

        Esquema txt(String k, String d) { props.putObject(k).put("type", "string").put("description", d); return this; }
        Esquema num(String k, String d) { props.putObject(k).put("type", "integer").put("description", d); return this; }
        Esquema bool(String k, String d) { props.putObject(k).put("type", "boolean").put("description", d); return this; }
        Esquema req(String k) { requeridos.add(k); return this; }
    }
}
