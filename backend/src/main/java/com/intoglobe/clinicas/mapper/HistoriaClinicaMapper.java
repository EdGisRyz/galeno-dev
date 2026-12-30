package com.intoglobe.clinicas.mapper;

import java.util.UUID;

import com.intoglobe.clinicas.dto.response.HistoriaClinicaResponse;
import com.intoglobe.clinicas.model.HistoriaClinica;

/**
 * Mapeo manual entre {@link HistoriaClinica} y su DTO de salida: el contrato HTTP nunca ve la entidad ni
 * sus asociaciones perezosas. Sin estado, y por eso la clase no se instancia.
 */
public final class HistoriaClinicaMapper {

    private HistoriaClinicaMapper() {
    }

    /** Solo se lee el identificador del paciente y del autor: nunca se inicializan sus asociaciones. */
    public static HistoriaClinicaResponse aResponse(HistoriaClinica historia) {
        return new HistoriaClinicaResponse(
                historia.getPaciente().getId(),
                historia.getAntecedentesHeredofamiliares(),
                historia.getAntecedentesPersonalesPatologicos(),
                historia.getAntecedentesPersonalesNoPatologicos(),
                historia.getAutor().getId(),
                historia.getUpdatedAt());
    }

    /**
     * La fila todavía no existe —alta perezosa—: el paciente existe y lo que no se ha registrado es su
     * contenido, así que se responde con los tres antecedentes, el autor y la fecha en {@code null} en
     * vez de un 404 que daría a entender que el paciente mismo no existe.
     */
    public static HistoriaClinicaResponse vacia(UUID pacienteId) {
        return new HistoriaClinicaResponse(pacienteId, null, null, null, null, null);
    }
}
