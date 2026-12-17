package com.greenservices.carga;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

/** Lector CSV UTF-8 (con o sin BOM), separador coma, sin comillas (formato del paquete oficial). */
public final class CsvLector {
    private CsvLector() {}

    public record Fila(int numero, String crudo, Map<String, String> valores) {
        public String get(String col) { return valores.getOrDefault(col, "").trim(); }
    }

    public record Archivo(String nombre, String hashArchivo, List<String> columnas, List<Fila> filas) {}

    public static Archivo leer(Path ruta, List<String> columnasMinimas) throws IOException {
        byte[] bytes = Files.readAllBytes(ruta);
        String texto = new String(bytes, StandardCharsets.UTF_8);
        if (texto.startsWith("﻿")) texto = texto.substring(1);
        String[] lineas = texto.split("\r?\n");
        if (lineas.length == 0 || lineas[0].isBlank()) throw new ErrorDeDatos(ruta.getFileName() + ": archivo vacío");
        List<String> cols = Arrays.stream(lineas[0].split(",", -1)).map(String::trim).toList();
        List<String> faltan = columnasMinimas.stream().filter(c -> !cols.contains(c)).toList();
        if (!faltan.isEmpty()) throw new ErrorDeDatos(ruta.getFileName() + ": faltan columnas " + faltan);
        List<Fila> filas = new ArrayList<>();
        for (int i = 1; i < lineas.length; i++) {
            if (lineas[i].isBlank()) continue;
            String[] v = lineas[i].split(",", -1);
            Map<String, String> m = new LinkedHashMap<>();
            for (int j = 0; j < cols.size(); j++) m.put(cols.get(j), j < v.length ? v[j] : "");
            filas.add(new Fila(i + 1, lineas[i], m)); // fila 2 = primera después del encabezado
        }
        return new Archivo(ruta.getFileName().toString(), sha256(bytes).substring(0, 16), cols, filas);
    }

    /** Huella corta del contenido de una fila: si alguien edita el archivo fuente, cambia. */
    public static String hashFila(String crudo) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-1").digest(crudo.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(d).substring(0, 12);
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    static String sha256(byte[] b) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b)); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
