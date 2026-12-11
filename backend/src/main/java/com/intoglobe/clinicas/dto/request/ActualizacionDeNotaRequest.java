package com.intoglobe.clinicas.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

/**
 * Cuerpo de la edición de un borrador.
 *
 * <p>Solo el contenido: el `PUT` no mueve la cita, ni el autor, ni el cierre, y una nota cerrada ni siquiera
 * llega a leerse este cuerpo porque el servicio responde 409 antes. La obligatoriedad se repite aquí y no se
 * hereda del alta, porque este es el contrato del verbo de edición y no debe cambiar si el del alta cambia.</p>
 */
public record ActualizacionDeNotaRequest(

        @Schema(description = "Contenido corregido de la consulta en texto libre. Obligatorio y sin "
                + "límite de longitud: la columna no lo declara.",
                example = "Paciente con dolor lumbar de un mes; se ajusta la indicación previa")
        @NotBlank
        String contenido) {
}
