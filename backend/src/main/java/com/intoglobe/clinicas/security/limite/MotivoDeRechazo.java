package com.intoglobe.clinicas.security.limite;

/**
 * Qué dimensión del límite rechazó una petición de registro (H7, ADR-018).
 *
 * <p>El motivo no viaja al cliente —la respuesta {@code 429} es la misma en los dos casos y no
 * distingue la cuota de la ventana, para no contar por adelantado cómo está configurado el
 * limitador— pero sí se registra en el log y se usa en las pruebas para fijar que cada dimensión
 * rechaza por su cuenta.</p>
 */
public enum MotivoDeRechazo {

    /** Se agotaron los intentos de la ventana corta (un minuto). */
    VENTANA_CORTA,

    /** Se agotó la cuota de las últimas 24 horas de esa IP. */
    CUOTA_DIARIA,

    /**
     * Se agotó la cuota de altas del servicio en las últimas 24 horas, sin importar la IP.
     *
     * <p>Es el techo que no se puede esquivar repartiendo intentos entre muchas IP, y el único tope
     * honesto del número de clínicas que pueden nacer en un día mientras no exista verificación de
     * correo.</p>
     */
    CUOTA_GLOBAL_DE_ALTAS
}
