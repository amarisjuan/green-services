package com.greenservices.asesor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.greenservices.analitica.AnaliticaService;
import com.greenservices.analitica.LlamadaDelDia;
import com.greenservices.envios.EnvioRepositorio;
import com.greenservices.envios.EnvioService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.ZoneId;
import java.util.*;

/** Arma el asesor con los servicios del tablero (analítica y envíos). */
@Configuration
public class AsesorConfig {

    @Bean
    Asesor asesor(AnaliticaService analitica, EnvioService envioService, EnvioRepositorio envioRepo) {
        Asesor.Envios envios = new Asesor.Envios() {
            public boolean smtpConfigurado() { return envioService.smtpConfigurado(); }
            public String modo() { return envioRepo.config().modo(); }
            public String correoPrueba() { return envioRepo.config().correoPrueba(); }
            public Map<String, String> correosClientes() {
                Map<String, String> m = new HashMap<>();
                envioRepo.contactos().forEach((k, v) -> { if (v.get("correo") != null) m.put(k, (String) v.get("correo")); });
                return m;
            }
            public String enviarCampana(List<LlamadaDelDia.Llamada> lista, boolean confirmarReal) {
                var r = envioService.enviarCampana(lista, confirmarReal);
                return "modo " + r.modo() + ": " + r.enviados() + " enviados, " + r.omitidos() + " omitidos (sin correo), " + r.fallidos() + " fallidos.";
            }
            public void enviarInterno(String para, String asunto, String texto, String html) { envioService.enviarInterno(para, asunto, texto, html); }
        };
        return new Asesor(analitica::foto, envios, Clock.system(ZoneId.of(envioService.zona())));
    }

    @Bean
    McpServidor mcpServidor(ObjectMapper json, Asesor asesor) { return new McpServidor(json, asesor); }
}
