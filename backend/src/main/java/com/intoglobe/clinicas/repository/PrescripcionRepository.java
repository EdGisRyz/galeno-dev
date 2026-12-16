package com.intoglobe.clinicas.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.intoglobe.clinicas.model.Prescripcion;

/**
 * Acceso a datos de {@link Prescripcion}. La organización viaja en el {@code WHERE} a través de
 * {@code notaConsulta.cita}: una prescripción siempre cuelga de una nota original, que siempre tiene
 * cita, así que a diferencia de {@code NotaConsultaRepository} no hace falta el salto por
 * {@code correccionDe}.
 */
public interface PrescripcionRepository extends JpaRepository<Prescripcion, UUID> {

    @Query("SELECT p FROM Prescripcion p WHERE p.notaConsulta.id = :notaId "
            + "AND p.notaConsulta.cita.organizacion.id = :organizacionId "
            + "ORDER BY p.createdAt, p.id")
    List<Prescripcion> listarPorNota(@Param("notaId") UUID notaId,
            @Param("organizacionId") UUID organizacionId);

    @Query("SELECT p FROM Prescripcion p WHERE p.id = :id "
            + "AND p.notaConsulta.cita.organizacion.id = :organizacionId")
    Optional<Prescripcion> buscarPorIdYOrganizacion(@Param("id") UUID id,
            @Param("organizacionId") UUID organizacionId);
}
