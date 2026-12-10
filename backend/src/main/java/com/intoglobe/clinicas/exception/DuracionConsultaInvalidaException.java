package com.intoglobe.clinicas.exception;

/**
 * Excepción de negocio para una duración de consulta fuera del conjunto permitido.
 *
 * <p>{@code duracionConsulta} solo admite {@code {20, 30, 45, 60}} minutos, que son los tamaños de cita del
 * catálogo. La tabla {@code horario_medico} de V1 lo declara como CHECK ({@code duracion_consulta IN (20, 30, 45,
 * 60)}), pero el cliente debe recibir un 400 y no un error de integridad con forma de 500, así que el service valida
 * antes de persistir.</p>
 *
 * <p>No se expresa con Bean Validation porque un conjunto cerrado de valores exigiría un constraint propio:
 * {@code @Min} y {@code @Max} describen un rango continuo, y un {@code @Pattern} sobre un número obligaría a
 * declarar el campo como texto.</p>
 */
public class DuracionConsultaInvalidaException extends RuntimeException {

    /**
     * Construye la excepción indicando la duración rechazada.
     *
     * @param duracionConsulta duración en minutos enviada en el cuerpo
     */
    public DuracionConsultaInvalidaException(short duracionConsulta) {
        super("La duración de la consulta no es válida: " + duracionConsulta
                + " minutos. Las duraciones permitidas son 20, 30, 45 o 60 minutos");
    }
}
