package com.greenservices.carga;

/** La operación pediría sobrescribir o cargar datos con problemas: se detiene y se explica por qué. */
public class ConflictoException extends RuntimeException {
    public ConflictoException(String mensaje) { super(mensaje); }
}
