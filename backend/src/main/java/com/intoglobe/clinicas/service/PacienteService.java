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

/**
 * Lógica de negocio de pacientes.
 *
 * <p>Orquesta los dos repositorios y el {@link PacienteMapper}. Las lecturas son
 * transacciones de solo lectura; las escrituras usan una transacción de lectura y
 * escritura. Un recurso inexistente se traduce a
 * {@link ResourceNotFoundException}, que el handler convierte en 404.</p>
 *
 * <p>La organización que llega por el path se resuelve siempre contra
 * {@link OrganizacionRepository}. Sin esa comprobación, crear o listar
 * bajo una organización inexistente haría fallar la clave foránea —o devolvería un
 * {@code 200 []} que ocultaría el error del cliente—; en {@code crear} la resolución no
 * es una consulta extra, porque aporta la entidad que el mapper necesita.</p>
 *
 * <p><strong>Aislamiento por tenant (R-SEG-04, D5):</strong> todas las operaciones reciben
 * el {@code tenantId} del token —nunca un dato del path sin validar— y hay dos respuestas
 * distintas, a propósito. Un <em>path</em> cuya organización no es la del claim responde
 * {@link AccessDeniedException}, que el handler traduce a {@code 403}: el path es una
 * afirmación del cliente y desmentirla no cuesta ninguna lectura, así que nada se filtra
 * al negarla. Un <em>paciente pedido por id</em> que pertenece a otra organización responde
 * {@link ResourceNotFoundException}, es decir {@code 404} igual que un identificador
 * inexistente: aquí un {@code 403} confirmaría que el recurso existe en otra clínica.
 * Las operaciones por id obtienen la fila con {@code findById} y comparan
 * {@code paciente.getOrganizacion().getId()} en memoria, el mismo mecanismo que usa
 * {@code HorarioMedicoService}. Las consultas propias del repositorio son cinco: los dos listados
 * ({@code listarActivosPorOrganizacion} y {@code listarPorOrganizacion}, este último para que la
 * pantalla pueda ofrecer la reactivación), sus dos versiones paginadas
 * ({@code paginarActivosPorOrganizacion} y {@code paginarPorOrganizacion}, que reciben la ventana y el
 * orden ya validados) y la búsqueda por CURP
 * ({@code buscarPorOrganizacionYCurp}) que sostiene la unicidad; el acotamiento por organización de
 * las operaciones por id vive en este servicio.
 * En {@code crear} y {@code listarPorOrganizacion} el acotamiento se comprueba comparando
 * la organización del path con el tenant del token, antes de tocar la base.</p>
 *
 * <p><strong>Unicidad de la CURP (S2 y S5).</strong> La CURP es opcional: un paciente sin CURP
 * —urgencia, menor, extranjero— se registra sin problema. Cuando viene, no puede repetirse dentro
 * de la organización y el intento responde
 * {@link CurpDuplicadaEnOrganizacionException}, que el handler traduce a 409. Se comprueba en dos
 * capas a propósito: aquí, antes de guardar, para que el mensaje sea preciso y determinista; y en la
 * base ({@code paciente_organizacion_id_curp_key}), para que dos altas simultáneas no puedan colar
 * el duplicado. La comparación es dentro de la organización y nunca entre organizaciones: dos
 * clínicas distintas pueden tener al mismo paciente.</p>
 *
 * <p>La baja es lógica mediante {@link Paciente#desactivar()}. El borrado físico está
 * descartado porque {@code cita.paciente_id} y {@code adjunto.paciente_id} son
 * {@code NO ACTION} en V1 —la base lo bloquearía— y, si no lo hiciera, se perdería el
 * historial clínico.</p>
 *
 * <p><strong>Auditoría de accesos (ADR-014, H2 y H3).</strong> Alta, consulta por id, edición,
 * baja y listado dejan un {@link EventoDeAuditoria} con quién, sobre qué tenant, qué acción,
 * sobre qué registro y a qué hora. El evento se emite <em>después</em> de que la operación tuvo
 * éxito y solo entonces: un rechazo por organización del path ajena ({@code 403}) o por paciente
 * de otra organización ({@code 404}) no es un acceso concedido y no produce evento, porque
 * registrar un acceso que no ocurrió corrompe la única pregunta que la auditoría responde. El
 * listado registra <strong>cuántos</strong> registros devolvió —nunca cuáles—: el conteo dice
 * cuánto se expuso y no crece con el tamaño de la clínica.
 * Ninguna operación audita el contenido del paciente; el evento no tiene un campo donde quepa
 * (ver {@link EventoDeAuditoria}).</p>
 *
 * <p>El registro es <em>fire-and-forget</em> (S5): si el
 * {@link RegistroDeAuditoria} lanza una excepción, la operación ya hecha responde igual y queda
 * un aviso en el log de esta clase. Por eso el evento se emite dentro de la transacción, después
 * de que la operación devolvió, y no espera al {@code commit}: esperar convertiría al servicio de
 * auditoría en un punto de fallo de la consulta clínica. La contrapartida —un evento registrado
 * para una transacción que luego no confirma— se acepta y se documenta en ADR-014.</p>
 */
@Service
public class PacienteService {

    private static final Logger LOGGER = LoggerFactory.getLogger(PacienteService.class);

    /**
     * Campos por los que el listado de pacientes se puede ordenar (H12, ADR-019).
     *
     * <p>Son columnas de la propia tabla y de coste constante: ordenar por una asociación perezosa
     * obligaría a un {@code JOIN} por fila de la página. El orden por omisión es el que el listado ya
     * tenía —{@code nombre} ascendente— y el {@code id} cierra el desempate para que dos pacientes con
     * el mismo nombre no se dupliquen ni se pierdan entre páginas.</p>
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
     * Crea un paciente dentro de la organización indicada.
     *
     * <p>El orden de las comprobaciones es contractual: primero se exige que la
     * organización del path sea la del token —un id de otra clínica responde 403 sin
     * consultar nada—, después que la organización exista, para responder 404 en vez
     * de dejar que la clave foránea produzca un 500, y recién entonces que la CURP
     * —si viene— esté libre dentro de la organización, porque la unicidad es del
     * espacio de la organización y no se puede comprobar sin resolverla antes.</p>
     *
     * @param organizacionId organización dueña tomada del path; se contrasta con el tenant del
     *                       actor antes de tocar la base
     * @param actor          usuario autenticado y su organización —el tenant del token—, que es
     *                       la atribución del evento de auditoría
     * @param request        datos de entrada validados
     * @return representación del paciente persistido
     * @throws AccessDeniedException     si la organización del path no es la del token; el
     *                                   handler lo traduce a 403 sin consultar la base
     * @throws ResourceNotFoundException si no existe una organización con ese id
     * @throws CurpDuplicadaEnOrganizacionException si la CURP indicada ya existe en la
     *                                   organización; el handler lo traduce a 409
     */
    @Transactional
    public PacienteResponse crear(UUID organizacionId, ActorDeLaPeticion actor, PacienteRequest request) {
        exigirOrganizacionDelTenant(organizacionId, actor.organizacionId());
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
     * @param actor usuario autenticado y su organización —el tenant del token—
     * @return representación del paciente encontrado
     * @throws ResourceNotFoundException si no existe un paciente con ese id <em>en ese
     *                                   tenant</em>; un paciente de otra organización cae
     *                                   aquí a propósito, para no revelar que existe
     */
    @Transactional(readOnly = true)
    public PacienteResponse buscarPorId(UUID id, ActorDeLaPeticion actor) {
        var paciente = buscarDelTenant(id, actor.organizacionId());
        var respuesta = PacienteMapper.aResponse(paciente);
        auditar(actor, AccionAuditada.CONSULTA_DE_PACIENTE, new ObjetoAuditado.RegistroUnico(paciente.getId()));
        return respuesta;
    }

    /**
     * Lista los pacientes activos de una organización, ordenados por nombre.
     *
     * <p>Antes de listar se comprueba que la organización del path sea la del token y que
     * exista. Un id de otra organización responde 403 sin llegar a consultar el listado, y
     * un id inexistente responde 404 en vez de una lista vacía que ocultaría el error del
     * cliente. El orden lo fija la consulta del repositorio y es parte del contrato.</p>
     *
     * @param organizacionId organización dueña de los pacientes
     * @param actor          usuario autenticado y su organización —el tenant del token—
     * @return pacientes activos de esa organización en su representación de salida
     * @throws AccessDeniedException     si la organización del path no es la del token; el
     *                                   handler lo traduce a 403 sin consultar la base
     * @throws ResourceNotFoundException si no existe una organización con ese id
     */
    @Transactional(readOnly = true)
    public List<PacienteResponse> listarPorOrganizacion(UUID organizacionId, ActorDeLaPeticion actor) {
        return listarPorOrganizacion(organizacionId, actor, false);
    }

    /**
     * Lista los pacientes de una organización.
     *
     * <p>Por omisión devuelve solo los activos, que es el contrato declarado del listado. Con
     * {@code incluirInactivos} devuelve también los dados de baja, para que la pantalla pueda
     * ofrecer la reactivación en lugar de obligar a un alta nueva: la baja es lógica y el historial
     * se conserva, así que volver a registrar duplicaría a la persona.</p>
     *
     * <p>Las comprobaciones de acceso son las mismas en los dos casos y no dependen del parámetro:
     * primero la organización del path contra el claim, después la existencia.</p>
     *
     * <p><strong>El evento del listado lleva el conteo, no los identificadores.</strong> Es una
     * consulta masiva: lo que la auditoría tiene que poder responder es cuántos expedientes se
     * expusieron en esa pantalla, y ese número no depende de cuántos pacientes tenga la clínica.</p>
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
     * Lista los pacientes de una organización con la ventana y el orden que pida el cliente, o la
     * colección completa cuando no pide ninguna (H12, ADR-019).
     *
     * <p><strong>Aditivo.</strong> Sin {@code page}, {@code size} ni {@code sort} delega en
     * {@link #listarPorOrganizacion(UUID, ActorDeLaPeticion, boolean)}, que es la consulta de siempre:
     * el cuerpo de la respuesta no cambia y el frontend que lo consume tampoco. Con ventana, la
     * consulta la resuelve la base a través del {@link Pageable} —límite, desplazamiento y orden
     * dentro del {@code SQL}— y el total del filtro viaja al cliente en las cabeceras de
     * {@link Pagina#cabeceras()}, no en el cuerpo.</p>
     *
     * <p><strong>Las comprobaciones de acceso son las mismas en los dos caminos</strong> y ocurren
     * antes de cualquier consulta: primero la organización del path contra el claim, después su
     * existencia. Una petición paginada a una organización ajena sigue respondiendo {@code 403} sin
     * leer la base, y a una inexistente {@code 404} en vez de una página vacía.</p>
     *
     * <p><strong>La auditoría cuenta la ventana servida</strong>, igual que el listado completo cuenta
     * lo que devolvió: el evento responde cuántos expedientes se expusieron en esa respuesta. El total
     * del filtro no va al evento porque no es lo que se expuso.</p>
     *
     * @param organizacionId   organización dueña de los pacientes
     * @param actor            usuario autenticado y su organización —el tenant del token—
     * @param incluirInactivos {@code true} para incluir a los pacientes dados de baja
     * @param peticion         ventana y orden ya validados, o {@link PeticionDePagina#sinParametros()}
     * @return la ventana de pacientes y el total que cumple el filtro
     * @throws AccessDeniedException     si la organización del path no es la del token
     * @throws ResourceNotFoundException si no existe una organización con ese id
     */
    @Transactional(readOnly = true)
    public Pagina<PacienteResponse> listarPorOrganizacion(UUID organizacionId, ActorDeLaPeticion actor,
            boolean incluirInactivos, PeticionDePagina peticion) {
        if (peticion.sinPaginar()) {
            return Pagina.completa(listarPorOrganizacion(organizacionId, actor, incluirInactivos));
        }
        // La ventana y el orden se validan antes de tocar la base: un sort no permitido responde 400
        // sin consultar nada.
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
     * Reemplaza los seis campos editables de un paciente existente y su ficha administrativa.
     *
     * <p>La organización nunca cambia: el request no la contiene y el mapper no toca la
     * asociación, porque mover a un paciente de organización dejaría su historial clínico
     * en otra clínica. {@code id}, {@code activo} y {@code createdAt} tampoco se tocan:
     * actualizar un paciente inactivo no lo reactiva y la fecha de alta no se reescribe.</p>
     *
     * <p>Si el request trae una CURP, se comprueba que no la use <em>otro</em> paciente de la
     * organización: reenviar la propia CURP al editar el resto de los datos no es un duplicado.
     * La comprobación va antes de escribir y el esquema sigue siendo la última palabra.</p>
     *
     * @param id      identificador del paciente a actualizar
     * @param actor   usuario autenticado y su organización —el tenant del token—
     * @param request datos de entrada validados
     * @return representación del paciente actualizado
     * @throws ResourceNotFoundException si no existe un paciente con ese id en ese tenant
     * @throws CurpDuplicadaEnOrganizacionException si la CURP indicada ya la usa otro paciente de
     *                                   la organización; el handler lo traduce a 409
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
     * Aplica la baja lógica de un paciente. Es idempotente: desactivar un paciente ya
     * inactivo no produce error. Solo cambia {@code activo}.
     *
     * <p>El borrado físico está descartado: las claves foráneas de {@code cita} y
     * {@code adjunto} lo bloquean y, aunque no lo hicieran, se perdería el historial
     * clínico.</p>
     *
     * @param id    identificador del paciente a desactivar
     * @param actor usuario autenticado y su organización —el tenant del token—
     * @throws ResourceNotFoundException si no existe un paciente con ese id en ese tenant
     */
    @Transactional
    public void desactivar(UUID id, ActorDeLaPeticion actor) {
        var paciente = buscarDelTenant(id, actor.organizacionId());
        paciente.desactivar();
        pacienteRepository.save(paciente);
        auditar(actor, AccionAuditada.BAJA_DE_PACIENTE, new ObjetoAuditado.RegistroUnico(paciente.getId()));
    }

    /**
     * Reactiva un paciente dado de baja lógica. Es idempotente: activar uno que ya está
     * activo no produce error ni duplica la fila. Solo cambia {@code activo}.
     *
     * <p><strong>Por qué existe:</strong> un paciente que vuelve a la clínica después de
     * meses debe seguir siendo el mismo registro. Sin esta operación, la única forma de
     * recibirlo de nuevo sería crearlo otra vez, y eso partiría su historial clínico entre
     * dos identificadores: las citas y los adjuntos anteriores quedarían colgados del
     * viejo.</p>
     *
     * <p><strong>También emite evento, y con la misma atribución que la baja.</strong> Reactivar
     * devuelve un expediente a circulación: es una escritura con la misma forma que
     * {@link #desactivar} y el par baja/reactivación sin el segundo lado dejaría un hueco en la
     * bitácora justo en la operación que vuelve a exponer los datos. Por eso recibe el actor y no
     * el {@code tenantId} suelto.</p>
     *
     * @param id       identificador del paciente a reactivar
     * @param actor    usuario autenticado y su organización —el tenant del token—
     * @throws ResourceNotFoundException si no existe un paciente con ese id en ese tenant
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
     * Emite el evento de auditoría de un acceso concedido, sin poder romper la operación.
     *
     * <p><strong>Fire-and-forget (S5).</strong> El evento se arma y se entrega al puerto dentro de
     * este método, envuelto en un {@code try}. Cualquier excepción de ejecución del registrador
     * —un destino remoto caído, un timeout, un evento que no se pudo serializar— se queda aquí:
     * la operación ya se hizo y responde igual, y queda un {@code WARN} con la acción y el
     * recurso, que son datos del catálogo, más el tipo y el mensaje de la excepción en línea. El
     * aviso no lleva ningún dato del paciente ni del actor, y no registra la traza. Un
     * {@link Error} de la JVM sí se propaga: enmascararlo sería mentir sobre el estado del
     * proceso.</p>
     *
     * <p><strong>Por qué no se registra la traza.</strong> El mensaje de la excepción puede venir
     * de un cliente HTTP el día que exista el adaptador de plataforma, y esas excepciones suelen
     * arrastrar parte del cuerpo de la petición —la URL, un fragmento del evento serializado o el
     * payload del paciente que se intentaba auditar—. Para diagnosticar basta el tipo y el
     * mensaje; la traza no añade nada que no esté ahí y sí puede convertir el log de la
     * aplicación clínica en una copia de lo que la auditoría debía proteger. Por eso al logger se
     * le pasan cuatro argumentos de texto y nunca el {@link Throwable}: pasarlo como último
     * argumento es justamente lo que hace que logback imprima la traza completa.</p>
     *
     * <p>Se captura {@link RuntimeException} y no {@link Exception} porque
     * {@link RegistroDeAuditoria#registrar(EventoDeAuditoria)} no declara excepciones
     * comprobadas por contrato.</p>
     *
     * @param actor   usuario y organización de la petición
     * @param accion  acción que se concedió
     * @param objeto  registro auditado o conjunto contado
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
     * Exige que la CURP esté libre dentro de la organización (S2 y S5).
     *
     * <p>Sin CURP no hay nada que comprobar: el registro sin CURP es válido y no compite por ningún
     * hueco. La CURP se busca canónica —recortada y en mayúsculas, la misma definición que usa la
     * entidad al guardar—, de modo que {@code sasc850101mdfrrn01} y {@code SASC850101MDFRRN01}
     * compiten por el mismo lugar. La consulta está acotada a la organización: la misma CURP en otra
     * clínica es otro registro y no un duplicado.</p>
     *
     * <p>La comprobación previa da un 409 entendible; la restricción
     * {@code paciente_organizacion_id_curp_key} de la base sigue siendo la última palabra si dos
     * peticiones llegan a la vez.</p>
     *
     * @param organizacionId organización en cuyo espacio de CURP se comprueba
     * @param curp           CURP tal como llegó en el cuerpo, o {@code null}
     * @param pacienteActual paciente que se está actualizando —su propia CURP no es un duplicado— o
     *                       {@code null} al crear
     * @throws CurpDuplicadaEnOrganizacionException si la CURP ya la usa otro paciente de la
     *                                              organización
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
     * Exige que la organización del path sea la del token.
     *
     * <p><strong>Por qué esta comprobación responde 403 y no 404.</strong> El
     * {@code organizacionId} de la ruta es una afirmación del cliente, no un recurso: si no
     * coincide con el claim, negarla no confirma la existencia de nada, porque para saberlo
     * haría falta consultar la base y aquí no se consulta. Es la misma regla que aplica
     * {@code TenantAccessGuard} en los módulos anteriores y la que fija D5: {@code 403} para
     * el path que no es el del tenant, {@code 404} para el recurso pedido por id. La
     * comparación es pura —sin repositorio, sin base de datos— así que la denegación no
     * revela si la organización ajena existe.</p>
     *
     * @param organizacionId organización recibida por el path
     * @param tenantId       organización del token de la petición
     * @throws AccessDeniedException si {@code organizacionId} no es el del token; el
     *                               manejador global lo traduce a {@code 403} con
     *                               {@code ErrorResponse}
     */
    private static void exigirOrganizacionDelTenant(UUID organizacionId, UUID tenantId) {
        if (!Objects.equals(organizacionId, tenantId)) {
            throw new AccessDeniedException(
                    "El organizacionId de la ruta no corresponde al tenant del token");
        }
    }

    /**
     * Exige que la organización del path sea la del token y que exista.
     *
     * <p>El orden importa y es el mismo en los dos listados: primero la comparación pura —un id de
     * otra clínica responde {@code 403} sin leer la base— y después la existencia, para responder
     * {@code 404} en vez de una lista vacía que ocultaría el error del cliente.</p>
     *
     * @param organizacionId organización recibida por el path
     * @param tenantId       organización del token de la petición
     * @throws AccessDeniedException     si la organización del path no es la del token
     * @throws ResourceNotFoundException si no existe una organización con ese id
     */
    private void exigirOrganizacionAccesible(UUID organizacionId, UUID tenantId) {
        exigirOrganizacionDelTenant(organizacionId, tenantId);
        if (organizacionRepository.findById(organizacionId).isEmpty()) {
            throw new ResourceNotFoundException("Organizacion", organizacionId);
        }
    }

    /**
     * Recupera el paciente indicado solo si pertenece a la organización del token.
     *
     * <p><strong>Por qué esto responde 404 y no 403.</strong> Aquí se pide un recurso
     * concreto por identificador: un {@code 403} confirmaría que ese paciente existe en otra
     * clínica, así que un id inexistente y un id de otra organización producen el mismo
     * {@link ResourceNotFoundException}. Se resuelve con {@code findById} —no se agregan
     * consultas a {@link PacienteRepository}— y la comparación se hace en memoria, igual
     * que {@code HorarioMedicoService} acota sus recursos por tenant: una sola lectura por
     * petición y el repositorio conserva únicamente su listado propio.</p>
     *
     * @param id       identificador del paciente solicitado
     * @param tenantId organización del token de la petición
     * @return el paciente, si existe y pertenece a la organización del token
     * @throws ResourceNotFoundException si no existe o es de otra organización
     */
    private Paciente buscarDelTenant(UUID id, UUID tenantId) {
        return pacienteRepository.findById(id)
                .filter(paciente -> Objects.equals(paciente.getOrganizacion().getId(), tenantId))
                .orElseThrow(() -> new ResourceNotFoundException("Paciente", id));
    }
}
