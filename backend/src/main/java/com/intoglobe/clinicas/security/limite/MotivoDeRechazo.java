package com.intoglobe.clinicas.security.limite;

/**
 * Qué dimensión del límite rechazó una petición de registro (ADR-018).
 *
 * <p>El motivo no viaja al cliente —el {@code 429} es el mismo en los tres casos, para no contar cómo
 * está configurado el limitador— pero sí queda en el log y permite fijar por prueba que cada dimensión
 * rechaza por su cuenta.</p>
 */
public enum MotivoDeRechazo {

    /** Se agotaron los intentos de la ventana corta (un minuto). */
    VENTANA_CORTA,

    /** Se agotó la cuota de las últimas 24 horas de esa IP. */
    CUOTA_DIARIA,

    /**
     * Se agotó la cuota de altas del servicio en las últimas 24 horas, sin importar la IP: es el techo
     * que no se esquiva repartiendo intentos.
     */
    CUOTA_GLOBAL_DE_ALTAS
}
