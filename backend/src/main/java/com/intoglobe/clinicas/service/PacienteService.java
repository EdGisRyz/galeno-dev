package com.intoglobe.clinicas.service;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.intoglobe.clinicas.dto.request.PacienteRequest;
import com.intoglobe.clinicas.dto.response.PacienteResponse;
import com.intoglobe.clinicas.exception.CurpDuplicadaEnOrganizacionException;
import com.intoglobe.clinicas.exception.ResourceNotFoundException;
import com.intoglobe.clinicas.integracion.audit.AccionAuditada;
import com.intoglobe.clinicas.integracion.audit.ActorDeLaPeticion;
import com.intoglobe.clinicas.integracion.audit.EventoDeAuditoria;
import com.intoglobe.clinicas.integracion.audit.ObjetoAuditado;
import com.intoglobe.clinicas.integracion.audit.RecursoAuditado;
import com.intoglobe.clinicas.integracion.audit.RegistroDeAuditoria;
import com.intoglobe.clinicas.mapper.PacienteMapper;
import com.intoglobe.clinicas.model.Paciente;
import com.intoglobe.clinicas.paginacion.CatalogoDeOrden;
import com.intoglobe.clinicas.paginacion.Pagina;
import com.intoglobe.clinicas.paginacion.PeticionDePagina;
import com.intoglobe.clinicas.repository.OrganizacionRepository;
import com.intoglobe.clinicas.repository.PacienteRepository;
import com.intoglobe.clinicas.security.TenantAccessGuard;

/**
 * Lógica de negocio de pacientes.
 *
 * <p><strong>Aislamiento por tenant (ADR-013, ADR-021).</strong> El {@code tenantId} sale del token,
 * nunca de un dato del path sin validar. Un <em>path</em> ajeno responde
 * {@link AccessDeniedException} → {@code 403}: es una afirmación del cliente y desmentirla no cuesta
 * ninguna lectura. Un <em>paciente</em> de otra organización pedido por id responde
 * {@link ResourceNotFoundException} → {@code 404} igual que un id inexistente, porque un {@code 403}
 * ahí confirmaría que existe. La primera regla vive en
 * {@link TenantAccessGuard#exigirMismoTenant(UUID, UUID)}; la segunda, en el {@code WHERE} de
 * {@link PacienteRepository#buscarPorIdYOrganizacion(UUID, UUID)}. La organización del path se resuelve
 * contra {@link OrganizacionRepository}: sin eso, crear bajo una inexistente haría fallar la clave
 * foránea y listar devolvería un {@code 200 []} que oculta el error del cliente.</p>
 *
 * <p><strong>CURP.</strong> Es opcional —urgencia, menor, extranjero— y única dentro de la
 * organización: dos clínicas pueden tener al mismo paciente. El intento responde
 * {@link CurpDuplicadaEnOrganizacionException} → {@code 409}. Se comprueba aquí, por el mensaje
 * preciso, y en la base ({@code paciente_organizacion_id_curp_key}), que es la última palabra si dos
 * altas coinciden.</p>
 *
 * <p><strong>Baja lógica.</strong> {@code cita.paciente_id} y {@code adjunto.paciente_id} son
 * {@code NO ACTION} en V1 —la base bloquearía el borrado— y, si no lo hiciera, se perdería el historial
 * clínico.</p>
 *
 * <p><strong>Auditoría (ADR-014).</strong> Cada operación con éxito deja un {@link EventoDeAuditoria};
 * un {@code 403} o un {@code 404} no es un acceso concedido y no produce evento. El listado registra
 * <strong>cuántos</strong> registros devolvió, nunca cuáles. El registro es <em>fire-and-forget</em>:
 * si el puerto lanza, la operación ya hecha responde igual y queda un aviso en el log; se emite dentro
 * de la transacción y no espera al {@code commit}, porque esperar haría de la auditoría un punto de
 * fallo de la consulta clínica. Un evento de una transacción que luego no confirma se acepta en
 * ADR-014.</p>
 */
@Service
public class PacienteService {

    private static final Logger LOGGER = LoggerFactory.getLogger(PacienteService.class);

    /**
     * Campos y orden por omisión del listado (ADR-019): columnas de la propia tabla, porque ordenar por
     * una asociación perezosa obligaría a un {@code JOIN} por fila. El {@code id} cierra el desempate
     * para que dos pacientes homónimos no se dupliquen ni se pierdan entre páginas.
     */
    public static final CatalogoDeOrden ORDEN_DE_PACIENTES = CatalogoDeOrden.de(
            Sort.Direction.ASC, "nombre", "nombre", "curp", "id", "createdAt");

    private final PacienteRepository pacienteRepository;
    private final OrganizacionRepository organizacionRepository;
    private final RegistroDeAuditoria registroDeAuditoria;

    public PacienteService(PacienteRepository pacienteRepository,
            OrganizacionRepository organizacionRepository,
            RegistroDeAuditoria registroDeAuditoria) {
        this.pacienteRepository = pacienteRepository;
        this.organizacionRepository = organizacionRepository;
        this.registroDeAuditoria = registroDeAuditoria;
    }

    /**
     * El orden es contractual: primero el path contra el claim, después la existencia de la organización
     * y al final la CURP, que no se puede comprobar sin haberla resuelto.
     *
     * @param organizacionId organización dueña tomada del path
     * @param actor          usuario y organización del token, atribución del evento
     * @param request        datos de entrada validados
     * @return representación del paciente persistido
     * @throws AccessDeniedException     si la organización del path no es la del token ({@code 403})
     * @throws ResourceNotFoundException si no existe una organización con ese id
     * @throws CurpDuplicadaEnOrganizacionException si la CURP ya existe en la organización ({@code 409})
     */
    @Transactional
    public PacienteResponse crear(UUID organizacionId, ActorDeLaPeticion actor, PacienteRequest request) {
        TenantAccessGuard.exigirMismoTenant(organizacionId, actor.organizacionId());
        var organizacion = organizacionRepository.findById(organizacionId)
                .orElseThrow(() -> new ResourceNotFoundException("Organizacion", organizacionId));
        exigirCurpDisponible(organizacionId, request.curp(), null);
        var guardado = pacienteRepository.save(PacienteMapper.aEntidad(organizacion, request));
        auditar(actor, AccionAuditada.ALTA_DE_PACIENTE, new ObjetoAuditado.RegistroUnico(guardado.getId()));
        return PacienteMapper.aResponse(guardado);
    }

    /**
     * Busca un paciente por su identificador dentro del tenant indicado.
     *
     * @param id    identificador del paciente
     * @param actor usuario y organización del token
     * @return representación del paciente encontrado
     * @throws ResourceNotFoundException si no existe en ese tenant; un paciente de otra organización
     *                                   cae aquí a propósito, para no revelar que existe
     */
    @Transactional(readOnly = true)
    public PacienteResponse buscarPorId(UUID id, ActorDeLaPeticion actor) {
        var paciente = buscarDelTenant(id, actor.organizacionId());
        var respuesta = PacienteMapper.aResponse(paciente);
        auditar(actor, AccionAuditada.CONSULTA_DE_PACIENTE, new ObjetoAuditado.RegistroUnico(paciente.getId()));
        return respuesta;
    }

    /**
     * Un id de otra organización responde 403 sin consultar el listado y uno inexistente 404 en vez de
     * una lista vacía; el orden —nombre ascendente— lo fija la consulta y es parte del contrato.
     *
     * @param organizacionId organización dueña de los pacientes
     * @param actor          usuario y organización del token
     * @return pacientes activos en su representación de salida
     */
    @Transactional(readOnly = true)
    public List<PacienteResponse> listarPorOrganizacion(UUID organizacionId, ActorDeLaPeticion actor) {
        return listarPorOrganizacion(organizacionId, actor, false);
    }

    /**
     * Con {@code incluirInactivos} devuelve también los dados de baja, para que la pantalla ofrezca la
     * reactivación en vez de obligar a un alta nueva: la baja es lógica y volver a registrar duplicaría a
     * la persona. El evento lleva el conteo y no los identificadores, porque es una consulta masiva y lo
     * que la auditoría debe responder es cuánto se expuso.
     */
    @Transactional(readOnly = true)
    public List<PacienteResponse> listarPorOrganizacion(UUID organizacionId, ActorDeLaPeticion actor,
            boolean incluirInactivos) {
        exigirOrganizacionAccesible(organizacionId, actor.organizacionId());
        var pacientes = incluirInactivos
                ? pacienteRepository.listarPorOrganizacion(organizacionId)
                : pacienteRepository.listarActivosPorOrganizacion(organizacionId);
        var respuestas = pacientes.stream()
                .map(PacienteMapper::aResponse)
                .toList();
        auditar(actor, AccionAuditada.LISTADO_DE_PACIENTES,
                new ObjetoAuditado.ConjuntoDeRegistros(respuestas.size()));
        return respuestas;
    }

    /**
     * Sin {@code page}, {@code size} ni {@code sort} delega en el listado histórico y el cuerpo no cambia
     * (ADR-019). Con ventana, la base resuelve límite, desplazamiento y orden dentro del {@code SQL} y el
     * total viaja en las cabeceras. Las comprobaciones de acceso son las mismas en los dos caminos y
     * ocurren antes de consultar; la auditoría cuenta la ventana servida, porque el total del filtro no es
     * lo que se expuso.
     *
     * @param organizacionId   organización dueña de los pacientes
     * @param actor            usuario y organización del token
     * @param incluirInactivos {@code true} para incluir a los pacientes dados de baja
     * @param peticion         ventana y orden ya validados
     * @return la ventana de pacientes y el total que cumple el filtro
     */
    @Transactional(readOnly = true)
    public Pagina<PacienteResponse> listarPorOrganizacion(UUID organizacionId, ActorDeLaPeticion actor,
            boolean incluirInactivos, PeticionDePagina peticion) {
        if (peticion.sinPaginar()) {
            return Pagina.completa(listarPorOrganizacion(organizacionId, actor, incluirInactivos));
        }
        // La ventana y el orden se validan antes de tocar la base: un sort no permitido responde 400.
        Pageable pageable = peticion.aPageable(ORDEN_DE_PACIENTES);
        exigirOrganizacionAccesible(organizacionId, actor.organizacionId());
        Page<Paciente> pagina = incluirInactivos
                ? pacienteRepository.paginarPorOrganizacion(organizacionId, pageable)
                : pacienteRepository.paginarActivosPorOrganizacion(organizacionId, pageable);
        var respuestas = pagina.getContent().stream()
                .map(PacienteMapper::aResponse)
                .toList();
        auditar(actor, AccionAuditada.LISTADO_DE_PACIENTES,
                new ObjetoAuditado.ConjuntoDeRegistros(respuestas.size()));
        return Pagina.desde(pagina, respuestas);
    }

    /**
     * La organización nunca cambia: el request no la contiene y mover al paciente dejaría su historial en
     * otra clínica. {@code id}, {@code activo} y {@code createdAt} tampoco, y la CURP se comprueba contra
     * los <em>otros</em> pacientes de la organización.
     *
     * @param id      identificador del paciente a actualizar
     * @param actor   usuario y organización del token
     * @param request datos de entrada validados
     * @return representación del paciente actualizado
     * @throws ResourceNotFoundException si no existe en ese tenant
     * @throws CurpDuplicadaEnOrganizacionException si la CURP ya la usa otro paciente ({@code 409})
     */
    @Transactional
    public PacienteResponse actualizar(UUID id, ActorDeLaPeticion actor, PacienteRequest request) {
        var paciente = buscarDelTenant(id, actor.organizacionId());
        exigirCurpDisponible(paciente.getOrganizacion().getId(), request.curp(), paciente);
        PacienteMapper.actualizarEntidad(paciente, request);
        var guardado = pacienteRepository.save(paciente);
        auditar(actor, AccionAuditada.EDICION_DE_PACIENTE, new ObjetoAuditado.RegistroUnico(guardado.getId()));
        return PacienteMapper.aResponse(guardado);
    }

    /**
     * La baja es idempotente y solo cambia {@code activo}; el borrado físico lo bloquean las claves
     * foráneas de {@code cita} y {@code adjunto} y, aunque no lo hicieran, se perdería el historial.
     *
     * @param id    identificador del paciente
     * @param actor usuario y organización del token
     */
    @Transactional
    public void desactivar(UUID id, ActorDeLaPeticion actor) {
        var paciente = buscarDelTenant(id, actor.organizacionId());
        paciente.desactivar();
        pacienteRepository.save(paciente);
        auditar(actor, AccionAuditada.BAJA_DE_PACIENTE, new ObjetoAuditado.RegistroUnico(paciente.getId()));
    }

    /**
     * La reactivación existe porque un paciente que vuelve debe seguir siendo el mismo registro: crearlo
     * otra vez partiría su historial entre dos identificadores y dejaría colgadas sus citas y adjuntos.
     * Emite evento con la misma atribución que la baja, para no dejar un hueco en la bitácora justo en la
     * operación que vuelve a exponer los datos.
     *
     * @param id    identificador del paciente
     * @param actor usuario y organización del token
     */
    @Transactional
    public void activar(UUID id, ActorDeLaPeticion actor) {
        var paciente = buscarDelTenant(id, actor.organizacionId());
        paciente.activar();
        pacienteRepository.save(paciente);
        auditar(actor, AccionAuditada.REACTIVACION_DE_PACIENTE,
                new ObjetoAuditado.RegistroUnico(paciente.getId()));
    }

    /**
     * <strong>Fire-and-forget.</strong> Toda excepción de ejecución del registrador —destino caído,
     * timeout, evento no serializable— se queda aquí: la operación ya se hizo y responde igual, y queda un
     * {@code WARN} con la acción y el recurso, datos del catálogo, más el tipo y el mensaje. Un
     * {@link Error} de la JVM sí se propaga: enmascararlo mentiría sobre el estado del proceso.
     *
     * <p><strong>Por qué no la traza.</strong> El mensaje puede venir de un cliente HTTP el día que exista
     * el adaptador de plataforma y arrastra parte del cuerpo de la petición. Basta el tipo y el mensaje: al
     * logger se le pasan cuatro textos y nunca el {@link Throwable}, que es lo que hace que logback
     * imprima la traza.</p>
     */
    private void auditar(ActorDeLaPeticion actor, AccionAuditada accion, ObjetoAuditado objeto) {
        try {
            registroDeAuditoria.registrar(new EventoDeAuditoria(actor, accion,
                    RecursoAuditado.PACIENTE, objeto, Instant.now()));
        } catch (RuntimeException excepcion) {
            LOGGER.warn("No se pudo registrar el evento de auditoría {} sobre {} ({}): {} — la operación "
                    + "ya se realizó y se responde igual", accion, RecursoAuditado.PACIENTE,
                    excepcion.getClass().getSimpleName(), excepcion.getMessage());
        }
    }

    /**
     * La CURP se busca canónica —recortada y en mayúsculas, la misma definición de la entidad— para que
     * {@code sasc850101mdfrrn01} y {@code SASC850101MDFRRN01} compitan por el mismo lugar, y acotada a la
     * organización, porque la misma CURP en otra clínica es otro registro. La restricción de la base sigue
     * siendo la última palabra si dos peticiones llegan a la vez.
     */
    private void exigirCurpDisponible(UUID organizacionId, String curp, Paciente pacienteActual) {
        var canonica = Paciente.normalizarCurp(curp);
        if (canonica == null) {
            return;
        }
        var ocupada = pacienteRepository.buscarPorOrganizacionYCurp(organizacionId, canonica)
                .filter(otro -> pacienteActual == null
                        || !Objects.equals(otro.getId(), pacienteActual.getId()))
                .isPresent();
        if (ocupada) {
            throw new CurpDuplicadaEnOrganizacionException(canonica);
        }
    }

    /**
     * El orden importa: primero la comparación pura —un id ajeno responde {@code 403} sin leer la base— y
     * después la existencia, para responder {@code 404} en vez de una lista vacía. La comparación se
     * delega en {@link TenantAccessGuard#exigirMismoTenant(UUID, UUID)}.
     */
    private void exigirOrganizacionAccesible(UUID organizacionId, UUID tenantId) {
        TenantAccessGuard.exigirMismoTenant(organizacionId, tenantId);
        if (organizacionRepository.findById(organizacionId).isEmpty()) {
            throw new ResourceNotFoundException("Organizacion", organizacionId);
        }
    }

    /**
     * <strong>Por qué 404 y no 403.</strong> Se pide un recurso concreto por identificador, y un
     * {@code 403} confirmaría que existe en otra clínica: un id inexistente y uno ajeno producen el mismo
     * {@link ResourceNotFoundException}. El acotamiento viaja en el {@code WHERE} de
     * {@link PacienteRepository#buscarPorIdYOrganizacion(UUID, UUID)}, así que la fila ajena no se carga.
     */
    private Paciente buscarDelTenant(UUID id, UUID tenantId) {
        return pacienteRepository.buscarPorIdYOrganizacion(id, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Paciente", id));
    }
}
