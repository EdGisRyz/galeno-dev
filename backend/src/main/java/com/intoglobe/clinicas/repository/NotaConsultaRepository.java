package com.intoglobe.clinicas.repository;

import java.time.OffsetDateTime;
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
 *
 * <p><strong>La unicidad de la original no se comprueba aquí:</strong> la impone la base con
 * {@code uq_nota_consulta_cita_original}. Un pre-chequeo no añadiría ninguna garantía y solo abriría una
 * ventana entre comprobar y escribir.</p>
 */
public interface NotaConsultaRepository extends JpaRepository<NotaConsulta, UUID> {

    /**
     * Un id ajeno y uno inexistente devuelven lo mismo —vacío—, y la corrección entra por la cita de su
     * original: su fila no lleva {@code cita_id}.
     */
    @Query("SELECT n FROM NotaConsulta n "
            + "JOIN FETCH n.autor autor LEFT JOIN FETCH autor.medico "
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
     *
     * <p>El {@code JOIN FETCH} de {@code autor} —y el {@code LEFT JOIN FETCH} de su {@code medico}— evita
     * un N+1 al armar el nombre de quien firmó cada nota ({@code NotaConsultaMapper} prefiere el nombre
     * del médico sobre el de la cuenta): sin ellos, cada fila dispararía su propia consulta a
     * {@code usuario} y, si tiene médico vinculado, otra más a {@code medico}.</p>
     */
    @Query("SELECT n FROM NotaConsulta n "
            + "JOIN FETCH n.autor autor LEFT JOIN FETCH autor.medico "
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
     * doble. El rango es semiabierto como el de la agenda, para que una nota de la medianoche no se cuente
     * en dos días. El {@code JOIN FETCH} de {@code autor} evita el mismo N+1 que en {@link #listarPorCita}.
     */
    @Query("SELECT n FROM NotaConsulta n "
            + "JOIN FETCH n.autor autor LEFT JOIN FETCH autor.medico "
            + "LEFT JOIN n.cita c LEFT JOIN c.paciente pacienteCita LEFT JOIN c.organizacion org "
            + "LEFT JOIN n.correccionDe original LEFT JOIN original.cita citaOriginal "
            + "LEFT JOIN citaOriginal.paciente pacienteOriginal "
            + "LEFT JOIN citaOriginal.organizacion orgOriginal "
            + "WHERE (pacienteCita.id = :pacienteId OR pacienteOriginal.id = :pacienteId) "
            + "AND (org.id = :organizacionId OR orgOriginal.id = :organizacionId) "
            + "AND n.createdAt >= :desde AND n.createdAt < :hasta "
            + "ORDER BY n.createdAt, n.id")
    List<NotaConsulta> listarPorPaciente(@Param("pacienteId") UUID pacienteId,
            @Param("organizacionId") UUID organizacionId,
            @Param("desde") OffsetDateTime desde, @Param("hasta") OffsetDateTime hasta);

    /**
     * El piso de retención (R18) se cuenta por expediente completo, no por nota: un paciente con una
     * sola nota reciente no aparece, aunque el resto de su historial sea viejo. La "última actividad"
     * de una nota es {@code cerrada_en} si la tiene y si no {@code created_at} —nunca antes que su
     * propia creación—, así que no hace falta {@code GREATEST}, solo {@code COALESCE}. Es SQL nativo
     * y portátil a propósito: sin nada específico de Postgres, corre igual en H2.
     *
     * <p>{@code p.id} se castea a texto en la propia consulta: la proyección de Spring Data no sabe
     * convertir el {@code byte[]} que devuelve una columna UUID nativa (ni en H2 ni en el driver de
     * Postgres) al tipo declarado en {@link PacienteConUltimaActividad#getPacienteId()}, así que el
     * id viaja como texto y {@link com.intoglobe.clinicas.service.RetencionService} lo reconstruye
     * con {@code UUID.fromString}.</p>
     */
    @Query(nativeQuery = true, value = "SELECT CAST(p.id AS VARCHAR) AS pacienteId, p.nombre AS nombrePaciente, "
            + "MAX(COALESCE(n.cerrada_en, n.created_at)) AS ultimaActividad "
            + "FROM nota_consulta n "
            + "LEFT JOIN cita c ON c.id = n.cita_id "
            + "LEFT JOIN nota_consulta original ON original.id = n.correccion_de "
            + "LEFT JOIN cita cita_original ON cita_original.id = original.cita_id "
            + "JOIN paciente p ON p.id = COALESCE(c.paciente_id, cita_original.paciente_id) "
            + "WHERE COALESCE(c.organizacion_id, cita_original.organizacion_id) = :organizacionId "
            + "GROUP BY p.id, p.nombre "
            + "HAVING MAX(COALESCE(n.cerrada_en, n.created_at)) < :limite "
            + "ORDER BY ultimaActividad")
    List<PacienteConUltimaActividad> listarPacientesConExpedienteVencido(
            @Param("organizacionId") UUID organizacionId, @Param("limite") OffsetDateTime limite);
}
