package com.intoglobe.clinicas.service;

import java.util.List;
import java.util.UUID;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.intoglobe.clinicas.dto.request.OrganizacionRequest;
import com.intoglobe.clinicas.dto.response.OrganizacionResponse;
import com.intoglobe.clinicas.exception.ResourceNotFoundException;
import com.intoglobe.clinicas.mapper.OrganizacionMapper;
import com.intoglobe.clinicas.model.Organizacion;
import com.intoglobe.clinicas.model.PlanTipo;
import com.intoglobe.clinicas.repository.OrganizacionRepository;
import com.intoglobe.clinicas.security.TenantAccessGuard;

/**
 * Lógica de negocio de organizaciones.
 *
 * <p>Orquesta el repositorio y el {@link OrganizacionMapper}. Las lecturas son transacciones de solo
 * lectura y un recurso inexistente se traduce a {@link ResourceNotFoundException}, que el handler
 * convierte en 404.</p>
 *
 * <p><strong>Aislamiento por tenant (ADR-013, ADR-021):</strong> el listado recibe el {@code tenantId} del
 * token y devuelve solo esa organización; las operaciones por id reciben <em>dos</em> identificadores —el
 * del path y el del claim— y se comparan antes de consultar nada. La comparación es pura, sin base, así
 * que negar el path ajeno no revela si esa organización existe, y su única definición es
 * {@link TenantAccessGuard#exigirMismoTenant(UUID, UUID)}. Aplica también a {@code ADMIN}: no existe un rol
 * de plataforma que administre varias.</p>
 */
@Service
public class OrganizacionService {

    private final OrganizacionRepository organizacionRepository;

    public OrganizacionService(OrganizacionRepository organizacionRepository) {
        this.organizacionRepository = organizacionRepository;
    }

    /**
     * Crea una organización nueva a partir del request.
     *
     * @param request datos de entrada validados
     * @return representación de la organización persistida
     */
    @Transactional
    public OrganizacionResponse crear(OrganizacionRequest request) {
        var organizacion = OrganizacionMapper.aEntidad(request);
        var guardada = organizacionRepository.save(organizacion);
        return OrganizacionMapper.aResponse(guardada);
    }

    /**
     * Crea la organización del registro público: activa, con el plan elegido y con un slug derivado del
     * nombre y único en toda la plataforma.
     *
     * <p>Devuelve la <strong>entidad</strong> y no la representación de salida porque el alta de la clínica
     * sigue en el mismo caso de uso: hay que crear su primer administrador en la misma transacción y para
     * eso hace falta la fila ya persistida con su identificador.</p>
     *
     * <p><strong>El slug</strong> se compone con {@link GeneradorDeSlug} y, si ya está tomado, se le agrega
     * un sufijo: dos clínicas pueden llamarse igual y el registro no debe fallar por eso. La comprobación
     * consulta la tabla con el slug ya normalizado, así que {@code Clínica San Rafael} y
     * {@code clinica san rafael} compiten por el mismo hueco. La restricción única
     * {@code organizacion_slug_key} —que existe desde la V2— sigue siendo la última palabra ante dos
     * registros simultáneos: en esa carrera el segundo recibe un error de integridad, no un duplicado.</p>
     *
     * @param nombre nombre de la organización, ya validado por el DTO
     * @param plan   plan elegido, ya validado contra el enum
     * @return la organización persistida, activa y con slug
     */
    @Transactional
    public Organizacion crearParaRegistro(String nombre, PlanTipo plan) {
        var organizacion = OrganizacionMapper.aEntidad(
                new OrganizacionRequest(nombre, plan, null, null));
        organizacion.asignarSlug(slugDisponible(GeneradorDeSlug.aPartirDe(nombre)));
        return organizacionRepository.save(organizacion);
    }

    /**
     * Busca una organización por su identificador dentro del tenant indicado.
     *
     * @param id       identificador de la organización tomado del path
     * @param tenantId organización del token de la petición
     * @return representación de la organización encontrada
     * @throws AccessDeniedException si el id del path no es el del token; el handler lo
     *                               traduce a {@code 403} sin consultar el repositorio
     * @throws ResourceNotFoundException si no existe una organización con ese id
     */
    @Transactional(readOnly = true)
    public OrganizacionResponse buscarPorId(UUID id, UUID tenantId) {
        exigirOrganizacionDelTenant(id, tenantId);
        return OrganizacionMapper.aResponse(buscarOFallar(id));
    }

    /**
     * Lista las organizaciones activas del tenant indicado.
     *
     * <p>Devuelve <strong>solo la organización del token</strong>, en una lista de cero o un elemento para
     * no romper el contrato de respuesta (un arreglo). Cero elementos significa que la organización del
     * token no existe o está inactiva: el endpoint lista lo vigente.</p>
     *
     * @param tenantId organización del token de la petición, nunca un valor del path
     * @return la organización activa del tenant en su representación de salida, o lista vacía
     */
    @Transactional(readOnly = true)
    public List<OrganizacionResponse> listarActivas(UUID tenantId) {
        return organizacionRepository.buscarActivaPorId(tenantId).stream()
                .map(OrganizacionMapper::aResponse)
                .toList();
    }

    /**
     * Reemplaza los cuatro campos editables de una organización existente.
     *
     * @param id       identificador de la organización tomado del path
     * @param tenantId organización del token de la petición
     * @param request  datos de entrada validados
     * @return representación de la organización actualizada
     * @throws AccessDeniedException si el id del path no es el del token; el handler lo
     *                               traduce a {@code 403} sin consultar el repositorio
     * @throws ResourceNotFoundException si no existe una organización con ese id
     */
    @Transactional
    public OrganizacionResponse actualizar(UUID id, UUID tenantId, OrganizacionRequest request) {
        exigirOrganizacionDelTenant(id, tenantId);
        var organizacion = buscarOFallar(id);
        OrganizacionMapper.actualizarEntidad(organizacion, request);
        var guardada = organizacionRepository.save(organizacion);
        return OrganizacionMapper.aResponse(guardada);
    }

    /**
     * Aplica la baja lógica de una organización. Es idempotente: desactivar una
     * organización ya inactiva no produce error.
     *
     * @param id       identificador de la organización tomado del path
     * @param tenantId organización del token de la petición
     * @throws AccessDeniedException si el id del path no es el del token; el handler lo
     *                               traduce a {@code 403} sin consultar el repositorio
     * @throws ResourceNotFoundException si no existe una organización con ese id
     */
    @Transactional
    public void desactivar(UUID id, UUID tenantId) {
        exigirOrganizacionDelTenant(id, tenantId);
        var organizacion = buscarOFallar(id);
        organizacion.desactivar();
        organizacionRepository.save(organizacion);
    }

    /**
     * Exige que el identificador del path sea el del tenant del token antes de consultar nada.
     *
     * <p>La regla y su mensaje viven en {@link TenantAccessGuard#exigirMismoTenant(UUID, UUID)}, que es su
     * única definición desde que las tres copias de los servicios se unificaron. Se llama desde el
     * servicio porque esta capa es la que garantiza el aislamiento de las operaciones por id: quien llame
     * al service no puede saltarse la comprobación.</p>
     *
     * @param organizacionId organización recibida por el path
     * @param tenantId       organización del token de la petición
     * @throws AccessDeniedException si no coinciden; el manejador global lo traduce a
     *                               {@code 403} con {@code ErrorResponse}
     */
    private static void exigirOrganizacionDelTenant(UUID organizacionId, UUID tenantId) {
        TenantAccessGuard.exigirMismoTenant(organizacionId, tenantId);
    }

    /**
     * Devuelve un slug libre a partir de un slug base.
     *
     * <p>Si el base está ocupado se prueban {@code base-2}, {@code base-3}… hasta encontrar uno libre. La
     * consulta no filtra por {@code activo}: un slug sigue ocupado aunque su organización esté dada de
     * baja, porque el servicio de identidad podría seguir emitiendo tokens para ella.</p>
     *
     * @param base slug base, ya normalizado y con la longitud de la columna
     * @return el base si está libre, o su primera variante con sufijo libre
     */
    private String slugDisponible(String base) {
        if (organizacionRepository.buscarPorSlug(base).isEmpty()) {
            return base;
        }
        for (int numero = 2; ; numero++) {
            var candidato = GeneradorDeSlug.conSufijo(base, numero);
            if (organizacionRepository.buscarPorSlug(candidato).isEmpty()) {
                return candidato;
            }
        }
    }

    /**
     * Recupera la entidad o lanza la excepción de negocio correspondiente.
     *
     * @param id identificador buscado
     * @return la entidad encontrada
     * @throws ResourceNotFoundException si no existe una organización con ese id
     */
    private Organizacion buscarOFallar(UUID id) {
        return organizacionRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Organizacion", id));
    }
}
