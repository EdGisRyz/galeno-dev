package com.intoglobe.clinicas.dto.request;

import com.intoglobe.clinicas.model.EstadoCita;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

/**
 * Cuerpo del cambio de estado de una cita.
 *
 * <p>No lleva motivo de cancelación ni categoría de quien cancela: cancelar exige los dos datos y tiene
 * verbo propio, así que {@code CANCELADA} por esta vía se rechaza en el servicio.</p>
 */
public record CambioDeEstadoDeCitaRequest(

        @Schema(description = "Estado destino. Las transiciones válidas dependen del estado actual; "
                + "CANCELADA no se admite aquí.",
                example = "CONFIRMADA",
                allowableValues = {"SIN_CONFIRMAR", "CONFIRMADA", "CANCELADA", "REAGENDADA",
                        "NO_ASISTIO", "ATENDIDA"})
        @NotNull
        EstadoCita estado) {
}
