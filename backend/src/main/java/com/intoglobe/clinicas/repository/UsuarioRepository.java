package com.intoglobe.clinicas.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.intoglobe.clinicas.model.RolUsuario;
import com.intoglobe.clinicas.model.Usuario;

/**
 * Acceso a datos de {@link Usuario}.
 *
 * <p>Toda consulta propia se declara con nombre en español y {@code @Query} JPQL explícito; está prohibido
 * depender de la derivación de nombres de Spring Data. Los métodos heredados de {@link JpaRepository} siguen
 * siendo válidos.</p>
 */
public interface UsuarioRepository extends JpaRepository<Usuario, UUID> {

    /**
     * Lista las cuentas de una organización —activas e inactivas— ordenadas por correo ascendente.
     *
     * <p>Devuelve las dos cosas a propósito: la baja es lógica, así que ocultar las inactivas dejaría al
     * administrador sin forma de reactivar a quien vuelve, y la única salida visible sería crear una cuenta nueva
     * con el mismo correo, que la unicidad rechaza. El orden es parte del contrato: sin orden estable la respuesta
     * deja de ser reproducible. Filtra por {@code u.organizacion.id} para apoyarse en el índice
     * {@code idx_usuario_org} de V1.</p>
     *
     * @param organizacionId organización dueña de las cuentas
     * @return todas las cuentas de esa organización, ordenadas por correo ascendente
     */
    @Query("SELECT u FROM Usuario u WHERE u.organizacion.id = :orgId ORDER BY u.email")
    List<Usuario> listarPorOrganizacion(@Param("orgId") UUID organizacionId);

    /**
     * Busca la cuenta de una organización por correo.
     *
     * <p>El correo debe llegar <strong>ya normalizado</strong> a minúsculas
     * ({@link Usuario#normalizarEmail(String)}): es la misma forma en la que la entidad lo guarda, así que la
     * comparación es exacta y puede apoyarse en {@code usuario_organizacion_id_email_key}. Normalizar en la
     * consulta con {@code lower()} daría el mismo resultado pero renunciaría al índice.</p>
     *
     * <p>Se usa para comprobar que un correo no esté ocupado antes de guardar —el servicio debe responder 409 en
     * vez de dejar que el choque contra la unicidad llegue como error de integridad— y para el flujo de identidad
     * que resuelve la cuenta de una persona a partir de su correo.</p>
     *
     * @param organizacionId organización en cuyo espacio de correos se busca
     * @param email          correo normalizado a minúsculas
     * @return la cuenta con ese correo en esa organización, o vacío si no existe allí
     */
    @Query("SELECT u FROM Usuario u WHERE u.organizacion.id = :orgId AND u.email = :email")
    Optional<Usuario> buscarPorOrganizacionYEmail(
            @Param("orgId") UUID organizacionId, @Param("email") String email);

    /**
     * Cuenta las cuentas activas de una organización que tienen un rol dado.
     *
     * <p>Solo se usa con {@link RolUsuario#ADMIN}, para la regla de la última administradora: dar de baja —o
     * retirarle el rol— a la última cuenta {@code ADMIN} activa dejaría a la organización sin nadie que pueda
     * administrar cuentas desde la interfaz. Las inactivas no cuentan, porque una administradora dada de baja no
     * administra nada, y se filtra por organización porque cada clínica tiene su propia administración.</p>
     *
     * @param organizacionId organización en la que se cuenta
     * @param rol            rol a contar
     * @return número de cuentas activas de esa organización con ese rol
     */
    @Query("SELECT COUNT(u) FROM Usuario u WHERE u.organizacion.id = :orgId AND u.rol = :rol"
            + " AND u.activo = true")
    long contarActivosPorOrganizacionYRol(
            @Param("orgId") UUID organizacionId, @Param("rol") RolUsuario rol);

    /**
     * Recupera una cuenta solo si pertenece a la organización indicada.
     *
     * <p>Es la consulta de las cuatro operaciones por id: el filtro por organización viaja en el {@code WHERE},
     * así que una cuenta de otra clínica no se carga nunca y la respuesta es el mismo {@code 404} que el de un
     * identificador inexistente (ADR-021). Comparar en memoria después de un {@code findById} también funcionaría,
     * pero cargaría datos de otra organización para descartarlos.</p>
     *
     * @param id             identificador de la cuenta solicitada
     * @param organizacionId organización dueña según el token de la petición
     * @return la cuenta si existe <em>y</em> pertenece a esa organización; vacío en cualquier otro
     *         caso
     */
    @Query("SELECT u FROM Usuario u WHERE u.id = :id AND u.organizacion.id = :orgId")
    Optional<Usuario> buscarPorIdYOrganizacion(
            @Param("id") UUID id, @Param("orgId") UUID organizacionId);

    /**
     * Recupera la cuenta autenticada de la petición por el sujeto del token, acotada a su organización.
     *
     * <p>El claim {@code sub} es el {@code auth_user_id} de la cuenta, no la clave primaria de la fila: buscarlo
     * por {@code id} devolvería vacío para cualquier cuenta real y confundiría un {@code sub} que no existe con
     * un recurso inexistente. Es la hermana de {@link #buscarMedicoIdDeLaCuentaAutenticada}, y la misma regla
     * que aplica {@link com.intoglobe.clinicas.security.MedicoDelActor}, para que el actor se resuelva con un
     * solo criterio en todo el backend.</p>
     *
     * @param authUserId     claim {@code sub} del token: identidad de autenticación de la cuenta
     * @param organizacionId organización dueña según el token de la petición
     * @return la cuenta si existe en esa organización; vacío en cualquier otro caso
     */
    @Query("SELECT u FROM Usuario u WHERE u.authUserId = :authUserId AND u.organizacion.id = :orgId")
    Optional<Usuario> buscarPorAuthUserIdYOrganizacion(
            @Param("authUserId") UUID authUserId, @Param("orgId") UUID organizacionId);

    /**
     * Resuelve el médico al que está vinculada la cuenta autenticada de la petición.
     *
     * <p>El claim {@code sub} del token es el {@code auth_user_id} de la cuenta, no su clave primaria, y
     * el vínculo con el médico vive en la columna {@code usuario.medico_id}: es un dato de la
     * organización, no una afirmación del emisor del token, así que se lee de la base y acotado por
     * organización. Una cuenta sin médico —o un {@code sub} que no corresponde a ninguna cuenta del
     * tenant— devuelve vacío y el servicio falla cerrado.</p>
     *
     * <p>La proyección es el identificador y no la entidad: quien decide qué agenda es propia solo
     * necesita comparar ids, y así no se inicializa el proxy del médico.</p>
     *
     * @param authUserId     claim {@code sub} del token: identidad de autenticación de la cuenta
     * @param organizacionId organización dueña según el token de la petición
     * @return el id del médico vinculado a esa cuenta, o vacío si la cuenta no existe en esa
     *         organización o no tiene médico asociado
     */
    @Query("SELECT m.id FROM Usuario u JOIN u.medico m WHERE u.authUserId = :authUserId "
            + "AND u.organizacion.id = :orgId")
    Optional<UUID> buscarMedicoIdDeLaCuentaAutenticada(
            @Param("authUserId") UUID authUserId, @Param("orgId") UUID organizacionId);
}
