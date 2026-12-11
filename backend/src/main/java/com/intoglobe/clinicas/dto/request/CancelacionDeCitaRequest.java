package com.intoglobe.clinicas.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

/**
 * Cuerpo de la cancelación de una cita.
 *
 * <p>El motivo es obligatorio —una cita cancelada sin razón no explica nada a quien la tenía—, y sin
 * límite de longitud porque la columna es {@code TEXT}. La fecha y la categoría de quien cancela las
 * pone el servidor: la primera sale del reloj y la segunda del rol del token.</p>
 */
public record CancelacionDeCitaRequest(

        @Schema(description = "Razón de la cancelación. Obligatoria y sin límite de longitud.",
                example = "La paciente reprogramó por viaje")
        @NotBlank
        String motivo) {
}
