import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.regex.*;

/**
 * Puente para Claude Desktop: Claude habla por la entrada/salida estándar y este puente lo pasa al tablero
 * (http://localhost:8080/mcp). No necesita instalar nada: solo Java 21.
 *
 * Uso en claude_desktop_config.json:  "command": "java", "args": ["C:\\ruta\\backend\\asesor-claude\\PuenteMcp.java"]
 * Opcional: un segundo argumento con otra dirección, y la variable GREEN_MCP_TOKEN si el tablero la exige.
 */
public class PuenteMcp {
    public static void main(String[] args) throws Exception {
        String url = args.length > 0 ? args[0] : "http://localhost:8080/mcp";
        String token = System.getenv("GREEN_MCP_TOKEN");
        var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).proxy(HttpClient.Builder.NO_PROXY).build();
        var entrada = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        var salida = new PrintStream(new FileOutputStream(FileDescriptor.out), true, StandardCharsets.UTF_8);
        Pattern idRe = Pattern.compile("\"id\"\\s*:\\s*(\"(?:[^\"\\\\]|\\\\.)*\"|-?\\d+)");
        String linea;
        while ((linea = entrada.readLine()) != null) {
            if (linea.isBlank()) continue;
            try {
                var b = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(120))
                        .header("Content-Type", "application/json").header("Accept", "application/json, text/event-stream")
                        .POST(HttpRequest.BodyPublishers.ofString(linea, StandardCharsets.UTF_8));
                if (token != null && !token.isBlank()) b.header("Authorization", "Bearer " + token.trim());
                var r = http.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                String cuerpo = r.body() == null ? "" : r.body().trim();
                if (!cuerpo.isEmpty()) salida.println(cuerpo.replace("\r", "").replace("\n", ""));
            } catch (Exception e) {
                Matcher m = idRe.matcher(linea);
                if (m.find() && linea.contains("\"method\""))
                    salida.println("{\"jsonrpc\":\"2.0\",\"id\":" + m.group(1) + ",\"error\":{\"code\":-32000,\"message\":"
                            + "\"No se pudo conectar con el tablero de Green Services en " + url
                            + ". Abralo primero con doble clic en iniciar.cmd y vuelva a intentar.\"}}");
                System.err.println("PuenteMcp: " + e);
            }
        }
    }
}
