package com.intoglobe.clinicas.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

/**
 * Cuerpo de la corrección, separado del alta a propósito: el verbo de corrección tiene su propio contrato y
 * no admite que se le cuele un alta. Sin cita ni autor: la cita se deriva del original y el autor sale del
 * token.
 */
public record CorreccionNotaRequest(

        @Schema(description = "Contenido de la corrección en texto libre. Obligatorio y sin límite de "
                + "longitud: la columna no lo declara.",
                example = "Se corrige la evolución: el dolor inició hace un mes y no hace dos semanas")
        @NotBlank
        String contenido) {
}
