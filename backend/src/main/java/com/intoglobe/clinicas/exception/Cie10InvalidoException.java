package com.intoglobe.clinicas.exception;

/**
 * El código CIE-10 del diagnóstico no existe en el catálogo: la petición está bien formada, pero el dato
 * que trae no corresponde a ningún código sembrado. Es dato, no estado: 400.
 */
public class Cie10InvalidoException extends RuntimeException {

    private Cie10InvalidoException(String mensaje) {
        super(mensaje);
    }

    public static Cie10InvalidoException porCodigoInexistente(String codigo) {
        return new Cie10InvalidoException(
                "El código CIE-10 '" + codigo + "' no existe en el catálogo");
    }
}
