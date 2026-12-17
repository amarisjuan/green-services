package com.greenservices.envios;

import com.greenservices.analitica.AnaliticaService;
import com.greenservices.analitica.LlamadaDelDia;
import com.greenservices.carga.ConflictoException;
import jakarta.mail.internet.InternetAddress;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;

/**
 * Envía por correo los mensajes de la Llamada del día, a mano o según el calendario.
 * Salvaguardas: sin SMTP no se envía nada; en modo PRUEBA todo va al correo de prueba;
 * el modo REAL a mano exige confirmación y solo llega a clientes con correo registrado.
 */
@Service
public class EnvioService {

    private static final Logger log = LoggerFactory.getLogger(EnvioService.class);

    private final ObjectProvider<JavaMailSender> correo;
    private final EnvioRepositorio repo;
    private final AnaliticaService analitica;
    private final String remitente, remitenteNombre, usuarioSmtp, hostSmtp;
    private final ZoneId zona;

    public EnvioService(ObjectProvider<JavaMailSender> correo, EnvioRepositorio repo, AnaliticaService analitica,
                        @Value("${green.correo.remitente:}") String remitente,
                        @Value("${green.correo.remitente-nombre:Green Services}") String remitenteNombre,
                        @Value("${spring.mail.username:}") String usuarioSmtp,
                        @Value("${spring.mail.host:}") String hostSmtp,
                        @Value("${green.correo.zona:America/Bogota}") String zona) {
        this.correo = correo;
        this.repo = repo;
        this.analitica = analitica;
        this.remitente = remitente;
        this.remitenteNombre = remitenteNombre;
        this.usuarioSmtp = usuarioSmtp;
        this.hostSmtp = hostSmtp;
        this.zona = ZoneId.of(zona);
    }

    /** Hay correo de salida solo si hay host y remitente (con host vacío Spring igual puede crear el JavaMailSender). */
    public boolean smtpConfigurado() {
        return hostSmtp != null && !hostSmtp.isBlank() && correo.getIfAvailable() != null && !desde().isBlank();
    }

    private String desde() { return remitente != null && !remitente.isBlank() ? remitente : usuarioSmtp == null ? "" : usuarioSmtp; }

    public LocalDateTime ahora() { return LocalDateTime.now(zona); }

    public String zona() { return zona.getId(); }

    public record Estado(boolean smtpConfigurado, String remitente, ConfigEnvios config, LocalDateTime proximoEnvio,
                         boolean enviadoHoy, String zona, int clientesConCorreo) {}

    public Estado estado() {
        var c = repo.config();
        boolean hoy = repo.huboProgramado(ahora().toLocalDate(), zona.getId());
        return new Estado(smtpConfigurado(), desde(), c, Calendario.proximo(c, ahora(), hoy).orElse(null), hoy, zona.getId(),
                (int) repo.contactos().values().stream().filter(x -> x.get("correo") != null).count());
    }

    /** Los clientes del día con su correo de contacto (si lo hay). */
    public List<LlamadaDelDia.Llamada> delDia(int cantidad) {
        var f = analitica.foto();
        var contactos = repo.contactos();
        return LlamadaDelDia.calcular(f.fichas(), f.renovaciones(), f.alertas(), f.modelo() == null ? null : f.modelo().umbral())
                .stream().limit(cantidad)
                .map(l -> { var k = contactos.get(l.clienteId()); return k == null ? l : LlamadaDelDia.conCorreo(l, (String) k.get("correo")); })
                .toList();
    }

    /** Toda la lista de la Llamada del día (en orden de prioridad), con el correo de contacto de cada cliente. */
    public List<LlamadaDelDia.Llamada> candidatos() {
        var f = analitica.foto();
        var contactos = repo.contactos();
        return LlamadaDelDia.calcular(f.fichas(), f.renovaciones(), f.alertas(), f.modelo() == null ? null : f.modelo().umbral())
                .stream()
                .map(l -> { var k = contactos.get(l.clienteId()); return k == null ? l : LlamadaDelDia.conCorreo(l, (String) k.get("correo")); })
                .toList();
    }

    private Bandeja.Reglas reglas(ConfigEnvios c) {
        Set<String> pausados = new HashSet<>(), saltos = new HashSet<>();
        for (var p : repo.pausas(ahora().toLocalDate())) {
            Object f = p.get("fecha");
            if (f == null) pausados.add((String) p.get("cliente_id"));
            else saltos.add(p.get("cliente_id") + "|" + f);
        }
        return new Bandeja.Reglas(repo.ultimosEnvios(c.modo(), zona.getId()), pausados, saltos);
    }

    /** Clientes que reciben el envío de hoy (respeta pausas, saltos, la regla de no repetir y, en REAL, que tengan correo). */
    public List<LlamadaDelDia.Llamada> seleccionDeHoy(ConfigEnvios c) {
        var r = reglas(c);
        return Bandeja.elegir(c, ahora().toLocalDate(), candidatos(), r.ultimoEnvio(), r);
    }

    public record ClienteBandeja(String clienteId, String nombre, String razon, String prioridad, String correo, boolean pausado) {}

    public record Pausa(String clienteId, String nombre, LocalDate fecha, String motivo) {}

    public record VistaBandeja(LocalDateTime ahora, List<Bandeja.Programado> proximos, List<ClienteBandeja> clientes,
                               List<Pausa> pausas, int sinCorreo) {}

    /** La cola de los próximos envíos programados, más los clientes de la lista y sus pausas. */
    public VistaBandeja bandeja(int maxEnvios) {
        var c = repo.config();
        var ahora = ahora();
        var cand = candidatos();
        var r = reglas(c);
        boolean hoy = repo.huboProgramado(ahora.toLocalDate(), zona.getId());
        var fechas = Bandeja.proximasFechas(c, ahora, hoy, Math.max(1, Math.min(maxEnvios, 30)), 120);
        Map<String, String> nombres = new HashMap<>();
        cand.forEach(l -> nombres.put(l.clienteId(), l.nombre()));
        List<Pausa> pausas = repo.pausas(ahora.toLocalDate()).stream().map(p -> new Pausa((String) p.get("cliente_id"),
                nombres.getOrDefault((String) p.get("cliente_id"), (String) p.get("cliente_id")),
                p.get("fecha") == null ? null : ((java.sql.Date) p.get("fecha")).toLocalDate(), (String) p.get("motivo"))).toList();
        var clientes = cand.stream().map(l -> new ClienteBandeja(l.clienteId(), l.nombre(), l.razon(), l.prioridad(), l.correo(),
                r.pausados().contains(l.clienteId()))).toList();
        int sinCorreo = (int) cand.stream().filter(l -> l.correo() == null || l.correo().isBlank()).count();
        return new VistaBandeja(ahora, Bandeja.proyectar(c, fechas, cand, r), clientes, pausas, sinCorreo);
    }

    private LlamadaDelDia.Llamada buscar(String clienteId) {
        return candidatos().stream().filter(x -> x.clienteId().equalsIgnoreCase(clienteId)).findFirst()
                .orElseThrow(() -> new ConflictoException("El cliente " + clienteId + " no está en la lista de la Llamada del día."));
    }

    /** Vista previa del correo de un cliente puntual (si no está en la lista, una nota sencilla en vez de un error). */
    public String vistaPreviaCliente(String clienteId) {
        var c = repo.config();
        var l = candidatos().stream().filter(x -> x.clienteId().equalsIgnoreCase(clienteId)).findFirst().orElse(null);
        if (l == null)
            return "<!doctype html><html lang=\"es\"><body style=\"font:15px Arial,sans-serif;color:#5B6675;padding:40px;text-align:center\">"
                    + "El cliente " + PlantillaCorreo.esc(clienteId) + " ya no está en la lista de la Llamada del día, así que no hay correo para mostrar.</body></html>";
        return PlantillaCorreo.html(l, desde(), remitenteNombre, c.esPrueba() ? avisoPrueba(l) : null);
    }

    /** Envía ya el correo de un solo cliente (mismas salvaguardas que el envío a mano). */
    public Resultado enviarUno(String clienteId, boolean confirmarReal) {
        var c = repo.config();
        if (!c.esPrueba() && !confirmarReal)
            throw new ConflictoException("El modo REAL envía al cliente. Confirme el envío para continuar.");
        return enviar("MANUAL", c, List.of(buscar(clienteId)));
    }

    public String vistaPrevia(int posicion) {
        var c = repo.config();
        var l = delDia(Math.max(posicion, 1)).stream().filter(x -> x.posicion() == posicion).findFirst()
                .orElseThrow(() -> new ConflictoException("No hay cliente en la posición " + posicion));
        return PlantillaCorreo.html(l, desde(), remitenteNombre, c.esPrueba() ? avisoPrueba(l) : null);
    }

    private static String avisoPrueba(LlamadaDelDia.Llamada l) {
        return "Correo de PRUEBA. En modo real iría a " + l.nombre() + (l.correo() == null ? " (todavía sin correo registrado)." : " <" + l.correo() + ">.");
    }

    public record Resultado(String modo, int enviados, int omitidos, int fallidos, List<String> detalle) {}

    /** Envío a mano desde el tablero. */
    public Resultado enviarAhora(boolean confirmarReal) {
        var c = repo.config();
        if (!c.esPrueba() && !confirmarReal)
            throw new ConflictoException("El modo REAL envía a los clientes. Confirme el envío para continuar.");
        return enviar("MANUAL", c);
    }

    private volatile LocalDate sinNadieEl;

    /** Revisa el calendario cada minuto. Solo dispara si está activo y hoy toca. */
    @Scheduled(fixedDelayString = "${green.correo.revision-ms:60000}", initialDelayString = "${green.correo.revision-ms:60000}")
    public void revisarCalendario() {
        try {
            var c = repo.config();
            var ahora = ahora();
            if (!Calendario.debeEnviar(c, ahora, repo.huboProgramado(ahora.toLocalDate(), zona.getId()))) return;
            if (ahora.toLocalDate().equals(sinNadieEl)) return;
            var hoy = seleccionDeHoy(c);
            if (hoy.isEmpty()) {
                // Todos pausados, ya contactados hace poco o sin correo: no hay a quién escribir hoy (se avisa una sola vez).
                sinNadieEl = ahora.toLocalDate();
                log.info("Envío programado de hoy: no hay clientes disponibles (pausados, contactados hace poco o sin correo).");
                return;
            }
            log.info("Envío programado de la Llamada del día ({} clientes, modo {})", hoy.size(), c.modo());
            enviar("PROGRAMADO", c, hoy);
        } catch (Exception e) {
            log.warn("No se pudo revisar el calendario de envíos: {}", e.getMessage());
        }
    }

    /**
     * Campaña pedida desde el Asesor comercial (por ejemplo, renovaciones): envía a la lista dada con las mismas
     * salvaguardas del envío a mano (sin SMTP no sale nada, modo PRUEBA va al correo de prueba, REAL exige confirmación).
     */
    public Resultado enviarCampana(List<LlamadaDelDia.Llamada> lista, boolean confirmarReal) {
        var c = repo.config();
        if (!c.esPrueba() && !confirmarReal)
            throw new ConflictoException("El modo REAL envía a los clientes. Confirme el envío para continuar.");
        return enviar("MANUAL", c, lista);
    }

    /** Correo interno (por ejemplo, el informe del lunes al gerente). No va a clientes. */
    public void enviarInterno(String para, String asunto, String texto, String html) {
        JavaMailSender mail = correo.getIfAvailable();
        if (mail == null || !smtpConfigurado())
            throw new ConflictoException("Falta configurar el correo de salida (GREEN_SMTP_HOST, usuario, clave y remitente en .env). No se envió nada.");
        try {
            var msg = mail.createMimeMessage();
            var h = new MimeMessageHelper(msg, true, "UTF-8");
            h.setFrom(new InternetAddress(desde(), remitenteNombre, "UTF-8"));
            h.setTo(para);
            h.setSubject(asunto);
            h.setText(texto, html);
            mail.send(msg);
        } catch (Exception e) {
            throw new ConflictoException("No se pudo enviar el correo a " + para + ": " + e.getMessage());
        }
    }

    private Resultado enviar(String origen, ConfigEnvios c) {
        return enviar(origen, c, null);
    }

    private synchronized Resultado enviar(String origen, ConfigEnvios c, List<LlamadaDelDia.Llamada> lista) {
        JavaMailSender mail = correo.getIfAvailable();
        if (mail == null || !smtpConfigurado())
            throw new ConflictoException("Falta configurar el correo de salida (GREEN_SMTP_HOST, usuario, clave y remitente en .env). No se envió nada.");
        if (c.esPrueba() && (c.correoPrueba() == null || c.correoPrueba().isBlank()))
            throw new ConflictoException("Modo PRUEBA sin correo de prueba. Escriba su correo en Envíos programados.");
        int ok = 0, om = 0, mal = 0;
        List<String> det = new ArrayList<>();
        for (var l : lista != null ? lista : seleccionDeHoy(c)) {
            String para = c.esPrueba() ? c.correoPrueba() : l.correo();
            if (para == null || para.isBlank()) {
                om++;
                repo.registrar(origen, c.modo(), l.clienteId(), null, l.asuntoCorreo(), "OMITIDO", "El cliente no tiene correo registrado");
                det.add(l.clienteId() + ": omitido, sin correo");
                continue;
            }
            try {
                var msg = mail.createMimeMessage();
                var h = new MimeMessageHelper(msg, true, "UTF-8");
                h.setFrom(new InternetAddress(desde(), remitenteNombre, "UTF-8"));
                h.setTo(para);
                h.setReplyTo(desde());
                h.setSubject((c.esPrueba() ? "[PRUEBA] " : "") + l.asuntoCorreo());
                String aviso = c.esPrueba() ? avisoPrueba(l) : null;
                h.setText(PlantillaCorreo.texto(l, aviso), PlantillaCorreo.html(l, desde(), remitenteNombre, aviso));
                mail.send(msg);
                ok++;
                repo.registrar(origen, c.modo(), l.clienteId(), para, l.asuntoCorreo(), "ENVIADO", null);
                det.add(l.clienteId() + ": enviado a " + para);
            } catch (Exception e) {
                mal++;
                repo.registrar(origen, c.modo(), l.clienteId(), para, l.asuntoCorreo(), "FALLIDO", e.getMessage());
                det.add(l.clienteId() + ": falló (" + e.getMessage() + ")");
                log.warn("Falló el correo a {}: {}", para, e.getMessage());
            }
        }
        return new Resultado(c.modo(), ok, om, mal, det);
    }
}
