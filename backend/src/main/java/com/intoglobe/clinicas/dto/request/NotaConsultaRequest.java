package com.intoglobe.clinicas.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

/**
 * Cuerpo del alta de la nota de una cita.
 *
 * <p>No lleva cita —viene del path—, ni autor —sale del token—, ni estado, ni fechas: el cierre lo pone el
 * servidor y una corrección no se declara a sí misma. El contenido es texto libre y su obligatoriedad vive
 * aquí, no en la entidad, porque la columna es {@code TEXT} y no declara límite.</p>
 */
public record NotaConsultaRequest(

        @Schema(description = "Contenido de la consulta en texto libre. Obligatorio y sin límite de "
                + "longitud: la columna no lo declara.",
                example = "Paciente con dolor lumbar de dos semanas; se indica reposo relativo y "
                        + "control en dos semanas")
        @NotBlank
        String contenido) {
}
