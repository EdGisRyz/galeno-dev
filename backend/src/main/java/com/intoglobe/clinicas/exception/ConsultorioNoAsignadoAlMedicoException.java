package com.intoglobe.clinicas.exception;

import java.util.UUID;

/**
 * Excepción de negocio para el intento de crear o mover un bloque de horario a un consultorio que no está asignado
 * al médico.
 *
 * <p>Es la regla «primero asignar, después agendar»: elegir un consultorio no asignado dejaría la agenda mintiendo
 * sobre dónde se atiende, y la base lo rechazaría con la clave
 * {@code horario_medico_consultorio_asignado_fkey} de la migración V6.</p>
 *
 * <p>El código es <b>409</b> y no 400 porque la petición está bien formada y el consultorio puede existir en la
 * organización; tampoco es un 404, porque el recurso existe y lo que falta es el vínculo. El mensaje dice
 * <em>qué</em> hacer porque un conflicto genérico dejaría al usuario sin saber cómo continuar. La excepción
 * representa la regla, no el protocolo, y el {@code GlobalExceptionHandler} la traduce.</p>
 */
public class ConsultorioNoAsignadoAlMedicoException extends RuntimeException {

    private ConsultorioNoAsignadoAlMedicoException(String mensaje) {
        super(mensaje);
    }

    /**
     * Construye la excepción para el intento de usar en un bloque un consultorio que no está
     * asignado al médico.
     *
     * @param medicoId      médico al que se le quiere asignar el bloque
     * @param consultorioId consultorio que no está asignado a ese médico
     * @return la excepción lista para lanzar
     */
    public static ConsultorioNoAsignadoAlMedicoException porNoEstarAsignado(UUID medicoId,
            UUID consultorioId) {
        return new ConsultorioNoAsignadoAlMedicoException(
                "El consultorio " + consultorioId + " no está asignado al médico " + medicoId
                        + ": primero hay que asignarlo al médico y después crear o mover el bloque"
                        + " de horario a ese consultorio");
    }
}
