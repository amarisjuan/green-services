package com.greenservices.asesor;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;

/**
 * Transporte HTTP del servidor MCP («Streamable HTTP», solo respuestas JSON): POST /mcp.
 * Protección: solo acepta páginas de localhost como origen y, si se define GREEN_MCP_TOKEN, exige
 * «Authorization: Bearer <token>».
 */
@RestController
@RequestMapping("/mcp")
public class McpController {

    private final McpServidor servidor;
    private final ObjectMapper json;
    private final String token;

    public McpController(McpServidor servidor, ObjectMapper json, @Value("${green.asesor.token:}") String token) {
        this.servidor = servidor;
        this.json = json;
        this.token = token == null ? "" : token.trim();
    }

    @PostMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<String> mensaje(@RequestBody(required = false) String cuerpo,
                                          @RequestHeader(value = "Origin", required = false) String origen,
                                          @RequestHeader(value = "Authorization", required = false) String autorizacion) throws Exception {
        if (!origenPermitido(origen))
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(json.writeValueAsString(servidor.error(null, -32000, "Origen no permitido")));
        if (!token.isEmpty() && !iguales(autorizacion, "Bearer " + token))
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(json.writeValueAsString(servidor.error(null, -32001, "Falta el token del asesor (GREEN_MCP_TOKEN)")));
        JsonNode entrada;
        try {
            entrada = cuerpo == null || cuerpo.isBlank() ? null : json.readTree(cuerpo);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(json.writeValueAsString(servidor.error(null, -32700, "JSON inválido")));
        }
        JsonNode r = servidor.atender(entrada);
        if (r == null) return ResponseEntity.accepted().build();
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(json.writeValueAsString(r));
    }

    /** Este servidor no abre flujos SSE: todo va en la respuesta del POST. */
    @GetMapping
    public ResponseEntity<Void> flujo() { return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED).build(); }

    @DeleteMapping
    public ResponseEntity<Void> cerrar() { return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED).build(); }

    static boolean origenPermitido(String origen) {
        if (origen == null || origen.isBlank() || origen.equals("null")) return true;
        try {
            String h = URI.create(origen).getHost();
            return h != null && (h.equals("localhost") || h.equals("127.0.0.1") || h.equals("[::1]") || h.equals("::1"));
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean iguales(String a, String b) {
        return a != null && MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }
}
