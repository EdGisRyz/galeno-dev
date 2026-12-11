package com.intoglobe.clinicas.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

/**
 * Cuerpo del alta y de la edición del borrador: el mismo contrato para los dos verbos, porque la validación
 * no diverge entre crear y actualizar. Sin cita —viene del path—, sin autor —sale del token—, sin cierre ni
 * creación —los pone el servidor— y sin corrección —una corrección no se declara a sí misma—.
 */
public record NotaConsultaRequest(

        @Schema(description = "Contenido de la consulta en texto libre. Obligatorio y sin límite de "
                + "longitud: la columna no lo declara.",
                example = "Paciente con dolor lumbar de dos semanas; se indica reposo relativo y "
                        + "control en dos semanas")
        @NotBlank
        String contenido) {
}
