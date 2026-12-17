package com.greenservices.web;

import com.greenservices.carga.CargaService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;

@RestController
@RequestMapping("/api/cargas")
public class CargaController {

    private final CargaService carga;
    private final com.greenservices.carga.SubidaService subida;

    public CargaController(CargaService carga, com.greenservices.carga.SubidaService subida) {
        this.carga = carga;
        this.subida = subida;
    }

    /** Qué archivos se pueden subir desde el tablero y si se pide clave. */
    @GetMapping("/archivos")
    public com.greenservices.carga.SubidaService.Info infoSubida() { return subida.info(); }

    /** Revisa los archivos subidos con las reglas de calidad. No guarda nada. */
    @PostMapping(value = "/archivos/revisar", consumes = "multipart/form-data")
    public com.greenservices.carga.SubidaService.Revision revisar(
            @RequestParam("archivos") java.util.List<org.springframework.web.multipart.MultipartFile> archivos) throws IOException {
        return subida.revisar(archivos);
    }

    /** Vuelve a revisar y, si no hay filas con problemas, reemplaza los datos de la base. Escribe en Supabase. */
    @PostMapping(value = "/archivos", consumes = "multipart/form-data")
    @ResponseStatus(HttpStatus.CREATED)
    public com.greenservices.carga.SubidaService.Resultado subir(
            @RequestParam("archivos") java.util.List<org.springframework.web.multipart.MultipartFile> archivos,
            @RequestParam(value = "clave", required = false) String clave) throws IOException {
        return subida.cargar(archivos, clave);
    }

    public record PedidoCarga(String ruta, Boolean reemplazar) {}

    /** Carga el paquete (01_Datos, parámetros y referencia) en la base. Escribe en Supabase. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CargaService.ResumenCarga cargar(@RequestBody(required = false) PedidoCarga p) throws IOException {
        return carga.cargar(p == null ? null : p.ruta(), p != null && Boolean.TRUE.equals(p.reemplazar()));
    }
}
