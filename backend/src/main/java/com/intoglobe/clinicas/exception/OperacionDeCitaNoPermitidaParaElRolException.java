package com.intoglobe.clinicas.exception;

import com.intoglobe.clinicas.model.EstadoCita;

/**
 * El rol {@code MEDICO} registra la atención y no decide el ciclo de la cita: solo puede llevarla a
 * {@code ATENDIDA} o {@code NO_ASISTIO}. Es 403 y no el 409 de
 * {@link TransicionDeEstadoNoPermitidaException} porque el estado pedido sería válido —la matriz lo
 * admite para otro rol— y lo que falta es el permiso.
 */
public class OperacionDeCitaNoPermitidaParaElRolException extends RuntimeException {

    private OperacionDeCitaNoPermitidaParaElRolException(String mensaje) {
        super(mensaje);
    }

    /**
     * Nombra la operación denegada y las dos que el rol sí puede registrar, para que el cliente no
     * tenga que adivinar cuál es el estado permitido.
     *
     * @param solicitado estado que el rol {@code MEDICO} intentó aplicar
     * @return la excepción con el motivo del rol
     */
    public static OperacionDeCitaNoPermitidaParaElRolException paraElRolMedico(
            EstadoCita solicitado) {
        return new OperacionDeCitaNoPermitidaParaElRolException(
                "La agenda del médico solo registra la atención: puede marcar una cita "
                        + "como ATENDIDA o NO_ASISTIO, no como " + solicitado
                        + ". Confirmar, cancelar y reprogramar son de administración y recepción");
    }
}
