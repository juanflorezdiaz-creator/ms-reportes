package co.alumbrado.reportes.dominio;

import java.util.ArrayList;
import java.util.List;

/**
 * Lee un CSV sencillo (RFC 4180): campos entre comillas dobles con comas, saltos de línea o comillas dobladas ("").
 * El separador se toma del encabezado: coma, o punto y coma si el encabezado no tiene comas (así exporta Excel con la
 * configuración regional de Colombia). Las filas vacías se omiten.
 */
public final class LectorCsv {

    private LectorCsv() {
    }

    /** Fila leída con su número en el archivo (el encabezado es la fila 1). */
    public record Fila(int numero, List<String> campos) {
    }

    public record Contenido(char separador, List<String> encabezado, List<Fila> filas) {
    }

    public static Contenido leer(String texto) {
        String limpio = texto.startsWith("﻿") ? texto.substring(1) : texto;
        int finEncabezado = limpio.indexOf('\n');
        String primeraLinea = finEncabezado < 0 ? limpio : limpio.substring(0, finEncabezado);
        char separador = primeraLinea.indexOf(',') < 0 && primeraLinea.indexOf(';') >= 0 ? ';' : ',';

        List<Fila> todas = filas(limpio, separador);
        if (todas.isEmpty()) {
            throw ErrorDeNegocio.datosInvalidos("IMPORTACION_INVALIDA", "El archivo está vacío.", "fila 1");
        }
        List<String> encabezado = todas.get(0).campos().stream()
                .map(c -> c.trim().toLowerCase(java.util.Locale.ROOT))
                .toList();
        return new Contenido(separador, encabezado, todas.subList(1, todas.size()));
    }

    private static List<Fila> filas(String texto, char separador) {
        List<Fila> filas = new ArrayList<>();
        List<String> campos = new ArrayList<>();
        StringBuilder campo = new StringBuilder();
        boolean entreComillas = false;
        int linea = 1;
        int inicioFila = 1;
        for (int i = 0; i < texto.length(); i++) {
            char c = texto.charAt(i);
            if (entreComillas) {
                if (c == '"') {
                    if (i + 1 < texto.length() && texto.charAt(i + 1) == '"') {
                        campo.append('"');
                        i++;
                    } else {
                        entreComillas = false;
                    }
                } else {
                    if (c == '\n') {
                        linea++;
                    }
                    campo.append(c);
                }
            } else if (c == '"' && campo.isEmpty()) {
                entreComillas = true;
            } else if (c == separador) {
                campos.add(campo.toString());
                campo.setLength(0);
            } else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < texto.length() && texto.charAt(i + 1) == '\n') {
                    i++;
                }
                campos.add(campo.toString());
                campo.setLength(0);
                agregar(filas, inicioFila, campos);
                campos = new ArrayList<>();
                linea++;
                inicioFila = linea;
            } else {
                campo.append(c);
            }
        }
        if (entreComillas) {
            throw ErrorDeNegocio.datosInvalidos("IMPORTACION_INVALIDA", "Hay comillas sin cerrar.", "fila " + inicioFila);
        }
        campos.add(campo.toString());
        agregar(filas, inicioFila, campos);
        return filas;
    }

    private static void agregar(List<Fila> filas, int numero, List<String> campos) {
        boolean vacia = campos.stream().allMatch(String::isBlank);
        if (!vacia) {
            filas.add(new Fila(numero, List.copyOf(campos)));
        }
    }
}
