package com.greenservices.carga;

/** El archivo no cumple el esquema mínimo o falta: la carga se detiene sin guardar nada. */
public class ErrorDeDatos extends RuntimeException {
    public ErrorDeDatos(String mensaje) { super(mensaje); }
}
