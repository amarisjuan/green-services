package com.greenservices.envios;

import com.greenservices.carga.ConflictoException;
import com.greenservices.analitica.LlamadaDelDia;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.*;

@RestController
@RequestMapping("/api/envios")
public class EnvioController {

    private final EnvioService servicio;
    private final EnvioRepositorio repo;

    public EnvioController(EnvioService servicio, EnvioRepositorio repo) {
        this.servicio = servicio;
        this.repo = repo;
    }

    @GetMapping("/estado")
    public EnvioService.Estado estado() { return servicio.estado(); }

    public record CambioConfig(boolean activo, @Pattern(regexp = "PRUEBA|REAL") String modo, @Email(message = "no es un correo válido") String correoPrueba,
                               @NotNull List<String> diasSemana, @NotNull List<LocalDate> fechas, @NotNull LocalTime hora,
                               @Min(1) @Max(50) int cantidad, @Min(0) @Max(90) Integer noRepetirDias) {}

    @PutMapping("/config")
    public EnvioService.Estado guardar(@Valid @RequestBody CambioConfig c) {
        var dias = c.diasSemana().stream().map(String::toUpperCase).filter(Calendario.DIAS::contains).distinct().toList();
        if (c.activo() && dias.isEmpty() && c.fechas().isEmpty())
            throw new ConflictoException("Para activar el calendario marque al menos un día o una fecha.");
        repo.guardar(new ConfigEnvios(c.activo(), c.modo() == null ? ConfigEnvios.PRUEBA : c.modo(), c.correoPrueba(), dias,
                c.fechas().stream().distinct().sorted().toList(), c.hora(), c.cantidad(),
                c.noRepetirDias() == null ? repo.config().noRepetirDias() : c.noRepetirDias()));
        return servicio.estado();
    }

    /** Clientes que recibirían el correo, con su correo de contacto. */
    @GetMapping("/destinatarios")
    public List<LlamadaDelDia.Llamada> destinatarios(@RequestParam(defaultValue = "0") int cantidad) {
        return servicio.delDia(cantidad > 0 ? Math.min(cantidad, 50) : repo.config().cantidad());
    }

    @GetMapping(value = "/vista-previa", produces = MediaType.TEXT_HTML_VALUE)
    public String vistaPrevia(@RequestParam(defaultValue = "1") int posicion, @RequestParam(required = false) String cliente) {
        return cliente != null && !cliente.isBlank() ? servicio.vistaPreviaCliente(cliente.trim()) : servicio.vistaPrevia(posicion);
    }

    /** Cola de correos programados: a quién le escribe cada uno de los próximos envíos. */
    @GetMapping("/bandeja")
    public EnvioService.VistaBandeja bandeja(@RequestParam(defaultValue = "10") int envios) { return servicio.bandeja(envios); }

    public record PedidoPausa(@NotBlank String clienteId, LocalDate fecha, String motivo) {}

    /** Pausa a un cliente (sin fecha) o le quita solo el envío de una fecha. */
    @PostMapping("/pausas")
    public Map<String, Object> pausar(@Valid @RequestBody PedidoPausa p) {
        repo.pausar(p.clienteId().trim().toUpperCase(), p.fecha(), p.motivo());
        return Map.of("ok", true);
    }

    @DeleteMapping("/pausas")
    public Map<String, Object> reanudar(@RequestParam String cliente, @RequestParam(required = false) LocalDate fecha) {
        return Map.of("quitadas", repo.reanudar(cliente.trim().toUpperCase(), fecha));
    }

    public record PedidoUno(@NotBlank String clienteId, boolean confirmarReal) {}

    /** Envía ya el correo de un solo cliente. */
    @PostMapping("/enviar-uno")
    public EnvioService.Resultado enviarUno(@Valid @RequestBody PedidoUno p) { return servicio.enviarUno(p.clienteId().trim(), p.confirmarReal()); }

    public record PedidoEnvio(boolean confirmarReal) {}

    @PostMapping("/enviar")
    public EnvioService.Resultado enviar(@RequestBody(required = false) PedidoEnvio p) {
        return servicio.enviarAhora(p != null && p.confirmarReal());
    }

    @GetMapping("/historial")
    public List<Map<String, Object>> historial(@RequestParam(defaultValue = "100") int limite) { return repo.historial(Math.min(limite, 500)); }

    public record Contacto(String nombreContacto, @Email(message = "no es un correo válido") String correo) {}

    @PutMapping("/contactos/{clienteId}")
    public Map<String, Object> contacto(@PathVariable String clienteId, @Valid @RequestBody Contacto c) {
        repo.guardarContacto(clienteId, c.nombreContacto(), c.correo());
        return Map.of("clienteId", clienteId, "correo", c.correo() == null ? "" : c.correo());
    }
}
