package com.greenservices.web;

import com.greenservices.analitica.*;
import com.greenservices.repositorio.NegocioRepositorio;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/clientes")
public class ClienteController {

    private final AnaliticaService analitica;
    private final NegocioRepositorio repo;

    public ClienteController(AnaliticaService analitica, NegocioRepositorio repo) {
        this.analitica = analitica;
        this.repo = repo;
    }

    /** Ficha 360 de todos los clientes, con filtros opcionales. */
    @GetMapping
    public List<FichaClientes.Ficha> listar(@RequestParam(required = false) String segmento,
                                            @RequestParam(required = false) String ciudad,
                                            @RequestParam(required = false) String sector,
                                            @RequestParam(required = false) Boolean baseInstalada) {
        return analitica.foto().fichas().stream()
                .filter(f -> segmento == null || segmento.equalsIgnoreCase(f.segmento()))
                .filter(f -> ciudad == null || ciudad.equalsIgnoreCase(f.ciudad()))
                .filter(f -> sector == null || sector.equalsIgnoreCase(f.sector()))
                .filter(f -> baseInstalada == null || baseInstalada == f.baseInstalada())
                .toList();
    }

    public record DetalleCliente(FichaClientes.Ficha ficha, ResumenClientes.ResumenCliente resumenOficial,
                                 List<Renovaciones.Renovacion> coberturas, List<Alertas.Alerta> alertas,
                                 List<Map<String, Object>> ventas, String aclaracion) {}

    /** Todo lo de un cliente: ficha, resumen con reglas oficiales, coberturas, alertas y ventas con su origen. */
    @GetMapping("/{id}")
    public DetalleCliente detalle(@PathVariable String id) {
        var f = analitica.foto();
        var ficha = f.fichas().stream().filter(x -> x.clienteId().equals(id)).findFirst()
                .orElseThrow(() -> new NoEncontradoException("Cliente no encontrado: " + id + ". No se inventa historial."));
        return new DetalleCliente(ficha,
                f.resumen().stream().filter(x -> x.clienteId().equals(id)).findFirst().orElse(null),
                f.renovaciones().stream().filter(x -> x.clienteId().equals(id)).toList(),
                f.alertas().stream().filter(x -> x.clienteId().equals(id)).toList(),
                repo.ventasDeCliente(id),
                "Datos de prueba al corte " + f.parametros().fechaCorte() + ". No son resultados reales de Green Services.");
    }

    @GetMapping("/{id}/ventas")
    public List<Map<String, Object>> ventas(@PathVariable String id) {
        if (analitica.foto().fichas().stream().noneMatch(x -> x.clienteId().equals(id)))
            throw new NoEncontradoException("Cliente no encontrado: " + id + ". No se inventa historial.");
        return repo.ventasDeCliente(id);
    }
}
