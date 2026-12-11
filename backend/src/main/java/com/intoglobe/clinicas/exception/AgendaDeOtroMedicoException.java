package com.intoglobe.clinicas.exception;

/**
 * El rol {@code MEDICO} no dice de quién es la agenda: sin esta comprobación cualquier médico reescribiría
 * la de un colega. Es 403 —el recurso existe y falta el permiso— y el mensaje no nombra la cita ajena.
 * Una cuenta sin vínculo tampoco pasa: sin médico no significa cualquier médico.
 */
public class AgendaDeOtroMedicoException extends RuntimeException {

    private AgendaDeOtroMedicoException(String mensaje) {
        super(mensaje);
    }

    public static AgendaDeOtroMedicoException porAgendaAjena() {
        return new AgendaDeOtroMedicoException(
                "Un médico solo puede operar sobre las citas de su propia agenda");
    }

    public static AgendaDeOtroMedicoException porFaltaDeVinculo() {
        return new AgendaDeOtroMedicoException(
                "La cuenta no está vinculada a ningún médico de la organización, así que no tiene agenda "
                        + "propia: un administrador debe asociarla a un médico");
    }
}
