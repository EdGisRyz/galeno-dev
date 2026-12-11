package com.intoglobe.clinicas.mapper;

import java.time.OffsetDateTime;

import com.intoglobe.clinicas.dto.response.CitaResponse;
import com.intoglobe.clinicas.model.Cita;
import com.intoglobe.clinicas.model.Consultorio;
import com.intoglobe.clinicas.model.Medico;
import com.intoglobe.clinicas.model.Organizacion;
import com.intoglobe.clinicas.model.Paciente;

/**
 * Mapeo manual entre {@link Cita} y su DTO: el contrato HTTP nunca ve la entidad ni sus asociaciones
 * perezosas. Sin estado, y por eso la clase no se instancia.
 */
public final class CitaMapper {

    private CitaMapper() {
    }

    /** La duración llega resuelta desde el bloque de horario: la cita hereda el tamaño y nunca lo elige. */
    public static Cita aEntidad(Organizacion organizacion, Paciente paciente, Medico medico,
            Consultorio consultorio, OffsetDateTime fechaHora, short duracionMin, String motivo) {
        return new Cita(organizacion, paciente, medico, consultorio, fechaHora, duracionMin, motivo);
    }

    /** Copia paciente, médico y motivo del origen: en la reprogramación el cliente solo elige fecha y consultorio. */
    public static Cita aCopiaReprogramada(Cita original, Consultorio consultorio,
            OffsetDateTime fechaHora, short duracionMin) {
        return new Cita(original.getOrganizacion(), original.getPaciente(), original.getMedico(),
                consultorio, fechaHora, duracionMin, original.getMotivo(), original);
    }

    /** Solo el identificador de cada asociación: el proxy lo resuelve sin consultar y otro getter la cargaría. */
    public static CitaResponse aResponse(Cita cita) {
        return new CitaResponse(
                cita.getId(),
                cita.getOrganizacion().getId(),
                cita.getPaciente().getId(),
                cita.getMedico().getId(),
                cita.getConsultorio().getId(),
                cita.getFechaHora(),
                cita.getDuracionMin(),
                cita.getEstado(),
                cita.getMotivo(),
                cita.getMotivoCancelacion(),
                cita.getCanceladaEn(),
                cita.getCanceladaPor(),
                cita.getCitaOrigen() == null ? null : cita.getCitaOrigen().getId(),
                cita.getCreatedAt());
    }
}
