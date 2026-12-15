package com.intoglobe.clinicas.repository;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.intoglobe.clinicas.model.HistoriaClinica;

/**
 * Acceso a datos de {@link HistoriaClinica}.
 *
 * <p>Toda consulta propia se declara con nombre en español y {@code @Query} JPQL explícito; la
 * derivación de nombres de Spring Data queda para los métodos heredados de {@link JpaRepository}
 * ({@code findById}, {@code save}, ...).</p>
 */
public interface HistoriaClinicaRepository extends JpaRepository<HistoriaClinica, UUID> {

    /**
     * Es la consulta de lectura y de escritura: el filtro por organización viaja en el {@code WHERE} a
     * través del paciente, así que la historia clínica de otra clínica no se carga nunca y la respuesta
     * es el mismo 404 que la de un paciente inexistente.
     *
     * @param pacienteId     paciente dueño de la historia clínica
     * @param organizacionId organización dueña según el token de la petición
     * @return la historia clínica si existe <em>y</em> el paciente pertenece a esa organización; vacío
     *         si aún no se ha creado o si el paciente es de otra clínica
     */
    @Query("SELECT h FROM HistoriaClinica h WHERE h.paciente.id = :pacienteId "
            + "AND h.paciente.organizacion.id = :orgId")
    Optional<HistoriaClinica> buscarPorPacienteYOrganizacion(
            @Param("pacienteId") UUID pacienteId, @Param("orgId") UUID organizacionId);
}
