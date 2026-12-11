package com.intoglobe.clinicas.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

/**
 * Cuerpo de la corrección de una nota cerrada.
 *
 * <p>Separado del alta a propósito, aunque hoy lleve el mismo campo: el verbo de corrección tiene su propio
 * contrato y no admite que se le cuele un alta. No lleva cita —la corrección la deriva de su original— ni el
 * registro que corrige, que viene del path, ni el autor, que sale del token.</p>
 */
public record CorreccionDeNotaRequest(

        @Schema(description = "Contenido de la corrección en texto libre. Obligatorio y sin límite de "
                + "longitud: la columna no lo declara.",
                example = "Se corrige la evolución: el dolor inició hace un mes y no hace dos semanas")
        @NotBlank
        String contenido) {
}
