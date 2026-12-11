package com.intoglobe.clinicas.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.intoglobe.clinicas.model.NotaConsulta;

/**
 * Acceso a datos de {@link NotaConsulta}. La organización viaja en el {@code WHERE} de todas las consultas
 * —una nota de otra clínica no se carga para descartarla— y los {@code LEFT JOIN} son explícitos porque una
 * corrección no tiene {@code cita_id}: un join implícito la descartaría.
 */
public interface NotaConsultaRepository extends JpaRepository<NotaConsulta, UUID> {

    /**
     * Un id ajeno y uno inexistente devuelven lo mismo —vacío—, y la corrección entra por la cita de su
     * original: su fila no lleva {@code cita_id}.
     */
    @Query("SELECT n FROM NotaConsulta n "
            + "LEFT JOIN n.cita c LEFT JOIN c.organizacion org "
            + "LEFT JOIN n.correccionDe original LEFT JOIN original.cita citaOriginal "
            + "LEFT JOIN citaOriginal.organizacion orgOriginal "
            + "WHERE n.id = :id "
            + "AND (org.id = :organizacionId OR orgOriginal.id = :organizacionId)")
    Optional<NotaConsulta> buscarPorIdYOrganizacion(@Param("id") UUID id,
            @Param("organizacionId") UUID organizacionId);

    /**
     * Incluye las correcciones, que entran por su original: sin ese camino el expediente mostraría la nota
     * como si nunca se hubiera corregido. El {@code id} cierra el desempate de las notas del mismo instante.
     */
    @Query("SELECT n FROM NotaConsulta n "
            + "LEFT JOIN n.cita c LEFT JOIN c.organizacion org "
            + "LEFT JOIN n.correccionDe original LEFT JOIN original.cita citaOriginal "
            + "LEFT JOIN citaOriginal.organizacion orgOriginal "
            + "WHERE (c.id = :citaId OR citaOriginal.id = :citaId) "
            + "AND (org.id = :organizacionId OR orgOriginal.id = :organizacionId) "
            + "ORDER BY n.createdAt, n.id")
    List<NotaConsulta> listarPorCita(@Param("citaId") UUID citaId,
            @Param("organizacionId") UUID organizacionId);

    /**
     * Es la lectura del expediente: el join a la cita da el paciente y, en una corrección, el salto es
     * doble.
     */
    @Query("SELECT n FROM NotaConsulta n "
            + "LEFT JOIN n.cita c LEFT JOIN c.paciente pacienteCita LEFT JOIN c.organizacion org "
            + "LEFT JOIN n.correccionDe original LEFT JOIN original.cita citaOriginal "
            + "LEFT JOIN citaOriginal.paciente pacienteOriginal "
            + "LEFT JOIN citaOriginal.organizacion orgOriginal "
            + "WHERE (pacienteCita.id = :pacienteId OR pacienteOriginal.id = :pacienteId) "
            + "AND (org.id = :organizacionId OR orgOriginal.id = :organizacionId) "
            + "ORDER BY n.createdAt, n.id")
    List<NotaConsulta> listarPorPaciente(@Param("pacienteId") UUID pacienteId,
            @Param("organizacionId") UUID organizacionId);

    /**
     * Es la comprobación previa del alta y no sustituye a {@code uq_nota_consulta_cita_original}: dos altas
     * simultáneas pueden pasar las dos por aquí y la restricción sigue siendo la última palabra.
     */
    @Query("SELECT CASE WHEN COUNT(n) > 0 THEN TRUE ELSE FALSE END FROM NotaConsulta n "
            + "WHERE n.cita.id = :citaId AND n.correccionDe IS NULL "
            + "AND n.cita.organizacion.id = :organizacionId")
    boolean existeOriginalDeCita(@Param("citaId") UUID citaId,
            @Param("organizacionId") UUID organizacionId);
}
