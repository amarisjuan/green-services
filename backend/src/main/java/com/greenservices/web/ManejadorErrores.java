package com.greenservices.web;

import com.greenservices.analitica.AnaliticaService;
import com.greenservices.carga.ConflictoException;
import com.greenservices.carga.ErrorDeDatos;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Errores con mensaje claro en español (RFC 7807). */
@RestControllerAdvice
public class ManejadorErrores {

    private static final Logger log = LoggerFactory.getLogger(ManejadorErrores.class);

    @ExceptionHandler(NoEncontradoException.class)
    ProblemDetail noEncontrado(NoEncontradoException e) { return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage()); }

    @ExceptionHandler(ConflictoException.class)
    ProblemDetail conflicto(ConflictoException e) { return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage()); }

    @ExceptionHandler(ErrorDeDatos.class)
    ProblemDetail datos(ErrorDeDatos e) { return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY, e.getMessage()); }

    @ExceptionHandler(AnaliticaService.SinDatosException.class)
    ProblemDetail sinDatos(AnaliticaService.SinDatosException e) { return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, e.getMessage()); }

    @ExceptionHandler(org.springframework.web.bind.MethodArgumentNotValidException.class)
    ProblemDetail invalido(org.springframework.web.bind.MethodArgumentNotValidException e) {
        String campos = e.getBindingResult().getFieldErrors().stream().map(f -> f.getField() + ": " + f.getDefaultMessage())
                .collect(java.util.stream.Collectors.joining("; "));
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Datos inválidos. " + campos);
    }

    @ExceptionHandler(java.io.IOException.class)
    ProblemDetail io(java.io.IOException e) {
        log.error("Error de lectura", e);
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY, "No se pudo leer el paquete: " + e.getMessage());
    }
}
