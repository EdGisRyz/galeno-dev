package com.intoglobe.clinicas.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.intoglobe.clinicas.model.Paciente;

/**
 * Acceso a datos de {@link Paciente}.
 *
 * <p>Toda consulta propia se declara con nombre en español y {@code @Query} JPQL explícito; la
 * derivación de nombres de Spring Data queda para los métodos heredados de {@link JpaRepository}
 * ({@code findById}, {@code save}, {@code existsById}, ...).</p>
 */
public interface PacienteRepository extends JpaRepository<Paciente, UUID> {

    /**
     * Alimenta el listado, que muestra solo lo vigente; los inactivos siguen accesibles por id. El orden
     * es parte del contrato —uno sin orden estable obliga al cliente a reordenar y hace irreproducible la
     * respuesta— y el filtro por {@code p.organizacion.id} usa el índice {@code idx_paciente_org} de V1.
     *
     * @param organizacionId organización dueña de los pacientes
     * @return pacientes con {@code activo = true} de esa organización, ordenados por nombre
     */
    @Query("SELECT p FROM Paciente p WHERE p.organizacion.id = :orgId AND p.activo = true ORDER BY p.nombre")
    List<Paciente> listarActivosPorOrganizacion(@Param("orgId") UUID organizacionId);

    /**
     * Existe porque la baja es lógica: si el listado ocultara siempre a los inactivos, un paciente dado de
     * baja desaparecería de la pantalla y la única acción visible sería volver a darlo de alta, que es como
     * se duplicaba un historial.
     *
     * @param organizacionId organización dueña de los pacientes
     * @return todos los pacientes de esa organización, ordenados por nombre
     */
    @Query("SELECT p FROM Paciente p WHERE p.organizacion.id = :orgId ORDER BY p.nombre")
    List<Paciente> listarPorOrganizacion(@Param("orgId") UUID organizacionId);

    /**
     * La ventana y el orden los resuelve Spring Data dentro del {@code SQL}, y el {@code count} cuenta el
     * filtro completo: paginar en memoria —traer todo y recortar— dejaría intacto el problema, la consulta
     * sigue trayendo la clínica entera. La consulta <strong>no</strong> lleva {@code ORDER BY} porque el
     * orden es el del {@link Pageable} ya validado (ADR-019).
     *
     * @param organizacionId organización dueña de los pacientes
     * @param pageable       ventana y orden ya validados
     * @return la página de pacientes activos y el total que cumple el filtro
     */
    @Query("SELECT p FROM Paciente p WHERE p.organizacion.id = :orgId AND p.activo = true")
    Page<Paciente> paginarActivosPorOrganizacion(
            @Param("orgId") UUID organizacionId, Pageable pageable);

    /**
     * El total cuenta a los inactivos porque son parte del filtro: es lo que permite a la pantalla de
     * reactivación saber cuántas filas tiene sin traérselas todas.
     *
     * @param organizacionId organización dueña de los pacientes
     * @param pageable       ventana y orden ya validados
     * @return la página de pacientes y el total que cumple el filtro
     */
    @Query("SELECT p FROM Paciente p WHERE p.organizacion.id = :orgId")
    Page<Paciente> paginarPorOrganizacion(@Param("orgId") UUID organizacionId, Pageable pageable);

    /**
     * Es la comprobación previa de la unicidad: permite responder un 409 entendible en lugar del error de
     * integridad de la base, que llegaría como 500, y no la sustituye —{@code paciente_organizacion_id_curp_key}
     * es la última palabra si dos altas simultáneas pasan las dos la comprobación—. Filtra siempre por
     * organización, porque la misma CURP en otra clínica es otro registro, y recibe la CURP ya canónica
     * ({@code Paciente.normalizarCurp}), así que {@code sasc850101mdfrrn01} y
     * {@code SASC850101MDFRRN01} compiten por el mismo hueco.
     *
     * @param organizacionId organización en cuyo espacio de CURP se busca
     * @param curp           CURP canónica
     * @return el paciente con esa CURP en esa organización, o vacío si no existe allí
     */
    @Query("SELECT p FROM Paciente p WHERE p.organizacion.id = :orgId AND p.curp = :curp")
    Optional<Paciente> buscarPorOrganizacionYCurp(
            @Param("orgId") UUID organizacionId, @Param("curp") String curp);

    /**
     * Es la consulta de las cinco operaciones por id. El filtro por organización viaja en el
     * {@code WHERE}, así que un paciente de otra clínica no se carga nunca y la respuesta es el mismo
     * {@code 404} que el de un identificador inexistente (ADR-021). Comparar en memoria después de un
     * {@code findById} también funcionaría, pero cargaría datos de otra organización para descartarlos.
     *
     * @param id             identificador del paciente solicitado
     * @param organizacionId organización dueña según el token de la petición
     * @return el paciente si existe <em>y</em> pertenece a esa organización; vacío en cualquier otro
     *         caso
     */
    @Query("SELECT p FROM Paciente p WHERE p.id = :id AND p.organizacion.id = :orgId")
    Optional<Paciente> buscarPorIdYOrganizacion(
            @Param("id") UUID id, @Param("orgId") UUID organizacionId);
}
