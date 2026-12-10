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
 * <p>Toda consulta propia se declara con nombre en español y {@code @Query} JPQL
 * explícito; está prohibido depender de la derivación de nombres de Spring Data.
 * Los métodos heredados de {@link JpaRepository} ({@code findById}, {@code save},
 * {@code existsById}, ...) siguen siendo válidos.</p>
 */
public interface PacienteRepository extends JpaRepository<Paciente, UUID> {

    /**
     * Lista los pacientes activos de una organización, ordenados alfabéticamente
     * por nombre.
     *
     * <p>Es la consulta que alimenta el listado de pacientes, que muestra solo lo
     * vigente; los pacientes inactivos siguen siendo accesibles por su id. El orden
     * es parte del contrato: un listado sin orden estable obliga al cliente a
     * ordenar por su cuenta y hace irreproducible la respuesta. Filtra por
     * {@code p.organizacion.id} para apoyarse en el índice {@code idx_paciente_org}
     * de V1.</p>
     *
     * @param organizacionId organización dueña de los pacientes
     * @return pacientes con {@code activo = true} de esa organización, ordenados por
     *         nombre
     */
    @Query("SELECT p FROM Paciente p WHERE p.organizacion.id = :orgId AND p.activo = true ORDER BY p.nombre")
    List<Paciente> listarActivosPorOrganizacion(@Param("orgId") UUID organizacionId);

    /**
     * Lista todos los pacientes de una organización —activos e inactivos—, con el mismo orden que
     * la consulta anterior.
     *
     * <p>Existe porque la baja es lógica: si el listado ocultara siempre a los inactivos, un
     * paciente dado de baja desaparecería de la pantalla y la única acción visible sería volver a
     * darlo de alta, que es exactamente cómo se duplicaba un historial. Con esta consulta la
     * pantalla puede ofrecer la reactivación.</p>
     *
     * @param organizacionId organización dueña de los pacientes
     * @return todos los pacientes de esa organización, ordenados por nombre
     */
    @Query("SELECT p FROM Paciente p WHERE p.organizacion.id = :orgId ORDER BY p.nombre")
    List<Paciente> listarPorOrganizacion(@Param("orgId") UUID organizacionId);

    /**
     * Devuelve una página de los pacientes activos de una organización (H12, ADR-019).
     *
     * <p>La ventana y el orden los resuelve Spring Data: el {@link Pageable} se traduce a
     * {@code LIMIT}/{@code OFFSET} y a {@code ORDER BY} dentro de la consulta, y el {@code count} que
     * acompaña a la página cuenta el filtro completo, no las filas devueltas. Paginar en memoria
     * —traer todo y recortar— habría dejado intacto el problema que el hallazgo señala: la consulta
     * sigue trayendo la clínica entera.</p>
     *
     * <p>La consulta <strong>no</strong> lleva {@code ORDER BY}: el orden es el que pide el cliente a
     * través de su {@link Pageable}, validado antes contra la lista blanca del listado, y el orden por
     * omisión —nombre ascendente— también viaja así. Declarar aquí un {@code ORDER BY} y además uno en
     * el {@code Pageable} produciría dos órdenes encadenados.</p>
     *
     * @param organizacionId organización dueña de los pacientes
     * @param pageable       ventana y orden ya validados
     * @return la página de pacientes activos y el total que cumple el filtro
     */
    @Query("SELECT p FROM Paciente p WHERE p.organizacion.id = :orgId AND p.activo = true")
    Page<Paciente> paginarActivosPorOrganizacion(
            @Param("orgId") UUID organizacionId, Pageable pageable);

    /**
     * Devuelve una página de todos los pacientes de una organización —activos e inactivos—, con el
     * mismo criterio de ventana y orden que la consulta anterior (H12, ADR-019).
     *
     * <p>Es la pareja de {@link #listarPorOrganizacion(UUID)} en versión paginada: el total cuenta a
     * los inactivos porque son parte del filtro, y es lo que permite a la pantalla de reactivación
     * saber cuántas filas tiene sin traérselas todas.</p>
     *
     * @param organizacionId organización dueña de los pacientes
     * @param pageable       ventana y orden ya validados
     * @return la página de pacientes y el total que cumple el filtro
     */
    @Query("SELECT p FROM Paciente p WHERE p.organizacion.id = :orgId")
    Page<Paciente> paginarPorOrganizacion(@Param("orgId") UUID organizacionId, Pageable pageable);

    /**
     * Busca un paciente por su CURP dentro de una organización.
     *
     * <p>Es la comprobación previa de la unicidad de la CURP: el servicio la usa para responder un
     * 409 con un mensaje entendible en lugar del error de integridad de la base, que llegaría como
     * 500. No la sustituye —{@code paciente_organizacion_id_curp_key}, migración V8, sigue siendo
     * la última palabra si dos altas simultáneas pasan las dos la comprobación—.</p>
     *
     * <p>Filtra siempre por organización: la misma CURP en otra clínica es otro registro, no un
     * duplicado. La CURP debe venir ya canónica —recortada y en mayúsculas—, con la misma
     * definición que usa la entidad al guardar ({@code Paciente.normalizarCurp}), de modo que
     * {@code sasc850101mdfrrn01} y {@code SASC850101MDFRRN01} compitan por el mismo hueco.</p>
     *
     * @param organizacionId organización en cuyo espacio de CURP se busca
     * @param curp           CURP canónica
     * @return el paciente con esa CURP en esa organización, o vacío si no existe allí
     */
    @Query("SELECT p FROM Paciente p WHERE p.organizacion.id = :orgId AND p.curp = :curp")
    Optional<Paciente> buscarPorOrganizacionYCurp(
            @Param("orgId") UUID organizacionId, @Param("curp") String curp);

    /**
     * Recupera un paciente solo si pertenece a la organización indicada.
     *
     * <p>Es la consulta de las cinco operaciones por id ({@code GET}, {@code PUT}, {@code DELETE} y
     * las dos de estado): el filtro por organización viaja en el {@code WHERE}, así que un paciente
     * de otra clínica no se carga nunca y la respuesta es el mismo {@code 404} que el de un
     * identificador inexistente (R-SEG-04, D5.6). Es la forma que ya tenían
     * {@link ConsultorioRepository#buscarPorIdYOrganizacion(UUID, UUID)} y
     * {@link MedicoRepository#buscarPorIdYOrganizacion(UUID, UUID)}: comparar en memoria después de
     * un {@code findById} también funcionaría, pero cargaría datos de otra organización para
     * descartarlos.</p>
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
