package com.intoglobe.clinicas.exception;

/**
 * El rol {@code MEDICO} no dice de quién es la agenda: sin esta comprobación cualquier médico reescribiría
 * la de un colega. Es 403 —el recurso existe y falta el permiso— y el mensaje no nombra el registro ajeno.
 * Una cuenta sin vínculo tampoco pasa: sin médico no significa cualquier médico.
 *
 * <p>La comparten los tres módulos que tienen agenda propia —citas, horarios y consultorios asignados— con
 * una factoría por módulo: el motivo tiene que decir qué se estaba operando, o el cliente lee un 403 que
 * habla de citas cuando estaba escribiendo un bloque de horario.</p>
 */
public class AgendaDeOtroMedicoException extends RuntimeException {

    private AgendaDeOtroMedicoException(String mensaje) {
        super(mensaje);
    }

    public static AgendaDeOtroMedicoException porAgendaAjena() {
        return new AgendaDeOtroMedicoException(
                "Un médico solo puede operar sobre las citas de su propia agenda");
    }

    public static AgendaDeOtroMedicoException porHorarioAjeno() {
        return new AgendaDeOtroMedicoException(
                "Un médico solo puede operar sobre los horarios de su propia agenda");
    }

    public static AgendaDeOtroMedicoException porConsultoriosAjenos() {
        return new AgendaDeOtroMedicoException(
                "Un médico solo puede consultar los consultorios de su propia agenda");
    }

    public static AgendaDeOtroMedicoException porFaltaDeVinculo() {
        return new AgendaDeOtroMedicoException(
                "La cuenta no está vinculada a ningún médico de la organización, así que no tiene agenda "
                        + "propia: un administrador debe asociarla a un médico");
    }
}
