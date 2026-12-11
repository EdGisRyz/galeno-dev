package com.intoglobe.clinicas.exception;

/**
 * Tres factorías y una excepción porque la regla es una —no se agenda con un recurso dado de baja— y solo
 * cambia cuál se nombra, que es lo que le dice al administrador qué reactivar. Es 409: el recurso existe.
 */
public class RecursoInactivoParaCitaException extends RuntimeException {

    private RecursoInactivoParaCitaException(String mensaje) {
        super(mensaje);
    }

    public static RecursoInactivoParaCitaException porPacienteDadoDeBaja() {
        return new RecursoInactivoParaCitaException("No se puede agendar una cita con un paciente "
                + "dado de baja. Reactívalo primero y después agenda");
    }

    public static RecursoInactivoParaCitaException porMedicoDadoDeBaja() {
        return new RecursoInactivoParaCitaException("No se puede agendar una cita con un médico "
                + "dado de baja. Reactívalo primero y después agenda");
    }

    public static RecursoInactivoParaCitaException porConsultorioDadoDeBaja() {
        return new RecursoInactivoParaCitaException("No se puede agendar una cita en un consultorio "
                + "dado de baja. Reactívalo primero y después agenda");
    }
}
