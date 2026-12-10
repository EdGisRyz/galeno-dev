package com.intoglobe.clinicas.paginacion;

/**
 * Un parámetro de paginación u orden no es válido; el traductor lo publica como {@code 400}.
 *
 * <p>Es una excepción de la petición, no del negocio: el mensaje está pensado para que el cliente
 * corrija lo que envió —qué parámetro, qué rango y, en el caso de {@code sort}, qué campos sí se
 * pueden usar— y no contiene ningún dato de la base.</p>
 */
public class PeticionDePaginaInvalidaException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * Crea la excepción con el mensaje que verá el cliente.
     *
     * @param mensaje motivo del rechazo, seguro para publicar
     */
    public PeticionDePaginaInvalidaException(String mensaje) {
        super(mensaje);
    }

    /**
     * Crea la excepción conservando la causa para el registro local.
     *
     * @param mensaje  motivo del rechazo, seguro para publicar
     * @param causa    causa original, que no se publica
     */
    public PeticionDePaginaInvalidaException(String mensaje, Throwable causa) {
        super(mensaje, causa);
    }
}
