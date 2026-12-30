package com.intoglobe.clinicas.dto.response;

import java.time.OffsetDateTime;
import java.util.UUID;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Un paciente cuyo expediente ya pasó el piso de retención (R18, cinco años desde la última
 * actividad). No implica ningún borrado: la NOM-004 fija un mínimo de conservación, no un máximo ni
 * una obligación de destruir, así que esta salida es solo para que una persona decida, con su propia
 * política, qué hacer con cada expediente vencido.
 */
public record CandidatoAPurgaResponse(

        @Schema(description = "Identificador del paciente cuyo expediente ya pasó el piso de retención.",
                example = "0c9f8a1b-2d3e-4f56-8a9b-1c2d3e4f5a6b")
        UUID pacienteId,

        @Schema(description = "Nombre del paciente, para que la lista se pueda revisar sin una "
                + "consulta aparte.", example = "María López García")
        String nombrePaciente,

        @Schema(description = "Última actividad del expediente: el máximo entre createdAt y "
                + "cerradaEn de todas sus notas de consulta.",
                example = "2021-11-30T10:00:00-06:00")
        OffsetDateTime ultimaActividad) {
}
