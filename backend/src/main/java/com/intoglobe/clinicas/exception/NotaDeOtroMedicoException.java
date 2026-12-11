package com.intoglobe.clinicas.exception;

/**
 * El rol {@code MEDICO} no dice de qué cita es la nota: sin esta comprobación cualquier médico escribiría el
 * expediente de la consulta de un colega. Es 403 —la nota existe y falta el permiso— y el mensaje nombra el
 * expediente y no la agenda, que es otra cosa.
 */
public class NotaDeOtroMedicoException extends RuntimeException {

    private NotaDeOtroMedicoException(String mensaje) {
        super(mensaje);
    }

    public static NotaDeOtroMedicoException porCitaDeOtroMedico() {
        return new NotaDeOtroMedicoException("Un médico solo escribe las notas de las citas que atiende: "
                + "esta nota pertenece a la cita de otro médico de la organización");
    }
}
