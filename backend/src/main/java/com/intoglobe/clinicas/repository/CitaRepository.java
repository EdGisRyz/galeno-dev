package com.intoglobe.clinicas.repository;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.intoglobe.clinicas.model.Cita;

/**
 * Acceso a datos de {@link Cita}. Las consultas acotan por organización dentro del {@code WHERE}, nunca
 * filtrando en memoria la tabla entera: así una cita de otra clínica no se carga siquiera.
 */
public interface CitaRepository extends JpaRepository<Cita, UUID> {

    /**
     * Margen de un día con el que se amplía la ventana de solapamiento. Un bloque de horario no cruza el
     * día, así que ninguna cita de una agenda diaria queda fuera, y no se repite aquí el catálogo de
     * duraciones del horario, que es su dueño.
     */
    Duration MARGEN_DE_SOLAPAMIENTO = Duration.ofHours(24);

    /** Un id ajeno y uno inexistente devuelven lo mismo —vacío—: el filtro por tenant viaja en el {@code WHERE}. */
    @Query("SELECT c FROM Cita c WHERE c.id = :id AND c.organizacion.id = :organizacionId")
    Optional<Cita> buscarPorIdYOrganizacion(@Param("id") UUID id,
            @Param("organizacionId") UUID organizacionId);

    /** Semiabierto como los intervalos del horario: con el extremo cerrado, una cita se contaría en dos días. */
    @Query("SELECT c FROM Cita c WHERE c.medico.id = :medicoId "
            + "AND c.organizacion.id = :organizacionId "
            + "AND c.fechaHora >= :desde AND c.fechaHora < :hasta ORDER BY c.fechaHora")
    List<Cita> listarPorMedicoYRango(@Param("medicoId") UUID medicoId,
            @Param("organizacionId") UUID organizacionId,
            @Param("desde") OffsetDateTime desde, @Param("hasta") OffsetDateTime hasta);

    /**
     * Predicado de intervalo semiabierto: una cita que termina justo cuando empieza la pedida no cuenta, y
     * {@code CANCELADA} y {@code REAGENDADA} tampoco, porque una cita muerta no ocupa agenda.
     */
    default long contarCitasVivasSolapadas(UUID medicoId, UUID organizacionId,
            OffsetDateTime desde, OffsetDateTime hasta, UUID idExcluido) {
        return listarVivasDelMedicoDesde(medicoId, organizacionId,
                desde.minus(MARGEN_DE_SOLAPAMIENTO), hasta, idExcluido).stream()
                .filter(cita -> cita.getFechaHora().isBefore(hasta)
                        && cita.getFechaHora().plusMinutes(cita.getDuracionMin()).isAfter(desde))
                .count();
    }

    /**
     * Candidatas al conteo: las vivas del médico que empiezan en la ventana. La segunda mitad del predicado
     * —sumar {@code duracion_min} a una fecha— se resuelve en Java sobre este conjunto acotado porque en
     * JPQL depende del dialecto, y una consulta probada solo en la base de los tests sería una trampa.
     */
    @Query("SELECT c FROM Cita c WHERE c.medico.id = :medicoId "
            + "AND c.organizacion.id = :organizacionId "
            + "AND c.estado <> com.intoglobe.clinicas.model.EstadoCita.CANCELADA "
            + "AND c.estado <> com.intoglobe.clinicas.model.EstadoCita.REAGENDADA "
            + "AND c.fechaHora >= :ventanaDesde AND c.fechaHora < :hasta "
            + "AND c.id <> :idExcluido")
    List<Cita> listarVivasDelMedicoDesde(@Param("medicoId") UUID medicoId,
            @Param("organizacionId") UUID organizacionId,
            @Param("ventanaDesde") OffsetDateTime ventanaDesde,
            @Param("hasta") OffsetDateTime hasta, @Param("idExcluido") UUID idExcluido);
}
