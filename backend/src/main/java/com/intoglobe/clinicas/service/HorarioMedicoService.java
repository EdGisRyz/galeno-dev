package com.intoglobe.clinicas.service;

import java.time.LocalTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.intoglobe.clinicas.dto.request.HorarioMedicoRequest;
import com.intoglobe.clinicas.dto.response.HorarioMedicoResponse;
import com.intoglobe.clinicas.exception.AgendaDeMedicoInactivoException;
import com.intoglobe.clinicas.exception.AgendaDeOtroMedicoException;
import com.intoglobe.clinicas.exception.ConsultorioInactivoParaBloqueException;
import com.intoglobe.clinicas.exception.ConsultorioNoAsignadoAlMedicoException;
import com.intoglobe.clinicas.exception.DuracionConsultaInvalidaException;
import com.intoglobe.clinicas.exception.RangoHorarioInvalidoException;
import com.intoglobe.clinicas.exception.ResourceNotFoundException;
import com.intoglobe.clinicas.exception.SolapamientoDeHorarioException;
import com.intoglobe.clinicas.mapper.HorarioMedicoMapper;
import com.intoglobe.clinicas.model.Consultorio;
import com.intoglobe.clinicas.model.HorarioMedico;
import com.intoglobe.clinicas.model.Medico;
import com.intoglobe.clinicas.repository.ConsultorioRepository;
import com.intoglobe.clinicas.repository.HorarioMedicoRepository;
import com.intoglobe.clinicas.repository.MedicoConsultorioRepository;
import com.intoglobe.clinicas.repository.MedicoRepository;
import com.intoglobe.clinicas.security.AuthenticatedUser;
import com.intoglobe.clinicas.security.MedicoDelActor;

/**
 * Lógica de negocio de los bloques de disponibilidad de un médico.
 *
 * <p>Orquesta los repositorios y el {@link HorarioMedicoMapper}. Las lecturas son transacciones de solo
 * lectura; un recurso inexistente se traduce a {@link ResourceNotFoundException}, que el handler convierte en
 * 404.</p>
 *
 * <p>El esquema solo declara dos de las tres reglas de este servicio y una de ellas de forma parcial: el
 * índice de {@code medico_id} y el CHECK de rango llegaron en la V5, el de duración está en la V1 pero se
 * manifiesta como error de integridad, y no hay restricción de exclusión que impida solapamientos —la V5 la
 * deja pendiente porque H2 no soporta {@code EXCLUDE USING gist}—. Sin estas comprobaciones el cliente
 * recibiría un 500 o, peor, una agenda imposible. Por eso todas viven aquí, en este orden, que es
 * <strong>contractual</strong> porque decide qué error ve el cliente cuando dos reglas fallan a la vez:</p>
 * <ol>
 *   <li>acotamiento por organización —un médico o un bloque de otro tenant responde 404 antes que cualquier
 *       regla del cuerpo, para no revelar que existe—,</li>
 *   <li>propiedad de la agenda —un {@code MEDICO} que opera sobre la de otro médico recibe 403—,</li>
 *   <li>estado del médico —dado de baja, crear o actualizar responde 409; borrar se permite, porque hay que
 *       poder limpiar datos—,</li>
 *   <li>rango horario, duración y solapamiento con otro bloque del mismo médico y día,</li>
 *   <li>consultorio del bloque: inexistente en el tenant (404), dado de baja (409) o no asignado (409),</li>
 *   <li>persistir.</li>
 * </ol>
 *
 * <p>El consultorio se resuelve <em>después</em> de las tres reglas del bloque y no antes, a propósito: esas
 * tres describen el bloque mismo y no dependen de dónde se dicta, así que una petición con el cuerpo inválido
 * sigue recibiendo el mismo {@code 400} que recibía antes de que el bloque dijera dónde atiende.</p>
 *
 * <h2>El consultorio del bloque</h2>
 *
 * <p>{@code consultorioId} es opcional: si falta se usa el <strong>consultorio principal</strong> del médico
 * ({@code medico.consultorio_id}), que es lo que la agenda hacía antes de que el bloque dijera dónde atiende.
 * Si viene, tiene que estar <strong>asignado</strong> a ese médico ({@code medico_consultorio}); si no, la
 * respuesta es {@code 409}, porque la petición está bien formada y lo que falta es el vínculo. La comprobación
 * se hace también para el principal: el alta del médico deja esa asignación escrita, y un {@code 409} que
 * explica qué hacer es mejor que el error de integridad de {@code horario_medico_consultorio_asignado_fkey}
 * (V6). En la actualización, un request <strong>sin</strong> {@code consultorioId} conserva el que el bloque ya
 * tiene: moverlo al principal porque el cuerpo no lo menciona sería un cambio de datos silencioso.</p>
 *
 * <p>El solapamiento se comprueba con {@link HorarioMedicoRepository#contarSolapamientos} sobre intervalos
 * semiabiertos, así que dos bloques contiguos (09:00-10:00 y 10:00-11:00) siguen siendo válidos.</p>
 *
 * <h2>Tenant y propiedad: dos comprobaciones distintas, en este orden</h2>
 *
 * <p><strong>El rol no se decide aquí:</strong> lo aplica la cadena de filtros (ADR-013) —las escrituras son
 * de {@code ADMIN} y {@code MEDICO}, las lecturas las comparten los tres roles de personal— y este servicio
 * recibe el {@link AuthenticatedUser} de la petición, nunca un dato del path. Aplica entonces las dos
 * comprobaciones que el rol solo no puede expresar: la organización (404, el cierre del IDOR que este módulo
 * tenía abierto) y la propiedad de la agenda (403, resuelta con {@link MedicoDelActor}: el claim
 * {@code medicoId} del token manda y, si no viene, se usa el vínculo {@code usuario.medico_id} de la
 * organización, así que un médico sin claim opera su propia agenda en vez de recibir un 403 sobre ella). El
 * orden importa: un médico de otro tenant responde <strong>404</strong> y no 403, porque el 403 confirmaría
 * que su agenda existe.</p>
 *
 * <p>El borrado es <strong>físico</strong>: {@code horario_medico} no tiene columna {@code activo} y ninguna
 * otra tabla la referencia, así que no hay baja lógica que aplicar.</p>
 */
@Service
public class HorarioMedicoService {

    /**
     * Valor de {@code idExcluido} que se envía al crear. El {@code id} de la tabla nunca es nulo —lo rellena
     * {@code gen_random_uuid()}—, así que este UUID no excluye ninguna fila: un valor nulo excluiría todas y
     * la consulta devolvería siempre {@code 0}, ocultando cualquier solapamiento.
     */
    private static final UUID NINGUN_ID = new UUID(0L, 0L);

    /**
     * Duraciones de cita admitidas en minutos. Espeja el CHECK
     * {@code duracion_consulta IN (20, 30, 45, 60)} de V1; aquí se convierte en un 400 en
     * lugar de un error de integridad.
     */
    private static final Set<Short> DURACIONES_PERMITIDAS =
            Set.of((short) 20, (short) 30, (short) 45, (short) 60);

    /** Rol que solo puede operar sobre su propia agenda. */
    private static final String ROL_MEDICO = "MEDICO";

    private final HorarioMedicoRepository horarioMedicoRepository;
    private final MedicoRepository medicoRepository;
    private final ConsultorioRepository consultorioRepository;
    private final MedicoConsultorioRepository medicoConsultorioRepository;
    private final MedicoDelActor medicoDelActor;

    public HorarioMedicoService(HorarioMedicoRepository horarioMedicoRepository,
            MedicoRepository medicoRepository,
            ConsultorioRepository consultorioRepository,
            MedicoConsultorioRepository medicoConsultorioRepository,
            MedicoDelActor medicoDelActor) {
        this.horarioMedicoRepository = horarioMedicoRepository;
        this.medicoRepository = medicoRepository;
        this.consultorioRepository = consultorioRepository;
        this.medicoConsultorioRepository = medicoConsultorioRepository;
        this.medicoDelActor = medicoDelActor;
    }

    /**
     * Crea un bloque de disponibilidad para el médico indicado.
     *
     * <p>El médico se resuelve antes de mirar el cuerpo: si no existe, si es de otra organización o si un
     * {@code MEDICO} intenta escribir en la agenda de otro, se rechaza sin persistir nada, en vez de dejar que
     * la clave foránea produzca un 500. Después se validan rango, duración y solapamiento, en ese orden.</p>
     *
     * @param actor    usuario autenticado de la petición: tenant y rol del token
     * @param medicoId médico dueño de la agenda, tomado del path
     * @param request  datos de entrada validados
     * @return representación del bloque persistido
     * @throws ResourceNotFoundException        si no existe un médico con ese id en la
     *                                          organización del token
     * @throws AgendaDeOtroMedicoException            si el actor es {@code MEDICO} y la agenda no
     *                                          es la suya
     * @throws AgendaDeMedicoInactivoException  si el médico está dado de baja
     * @throws RangoHorarioInvalidoException    si {@code horaInicio} no es estrictamente
     *                                          anterior a {@code horaFin}
     * @throws DuracionConsultaInvalidaException si la duración no es una de
     *                                          {@code {20, 30, 45, 60}}
     * @throws SolapamientoDeHorarioException   si el bloque se solapa con otro del mismo
     *                                          médico y día
     * @throws ResourceNotFoundException        si el {@code consultorioId} del cuerpo no existe
     *                                          en la organización del token
     * @throws ConsultorioInactivoParaBloqueException si el consultorio —pedido o principal— está
     *                                          dado de baja
     * @throws ConsultorioNoAsignadoAlMedicoException si el consultorio —el pedido o el principal
     *                                          del médico— no está asignado a ese médico
     */
    @Transactional
    public HorarioMedicoResponse crear(AuthenticatedUser actor, UUID medicoId,
            HorarioMedicoRequest request) {
        var medico = medicoDelTenant(actor, medicoId);
        exigirPropiedadDeLaAgenda(actor, medicoId);
        exigirMedicoActivo(medico);
        validarRango(request.horaInicio(), request.horaFin());
        validarDuracion(request.duracionConsulta());
        comprobarSolapamiento(actor, medicoId, request.diaSemana(), request.horaInicio(),
                request.horaFin(), NINGUN_ID);
        var consultorio = consultorioAsignado(actor, medico, request.consultorioId());
        var guardado = horarioMedicoRepository.save(
                HorarioMedicoMapper.aEntidad(medico, consultorio, request));
        return HorarioMedicoMapper.aResponse(guardado);
    }

    /**
     * Busca un bloque de disponibilidad por su identificador.
     *
     * <p>Un bloque de otra organización responde 404 con el mismo mensaje que un id inexistente; uno de otro
     * médico de la misma organización responde 403 cuando el actor es {@code MEDICO}.</p>
     *
     * @param actor usuario autenticado de la petición: tenant y rol del token
     * @param id    identificador del bloque
     * @return representación del bloque encontrado
     * @throws ResourceNotFoundException si no existe un bloque con ese id en la organización
     *                                   del token
     * @throws AgendaDeOtroMedicoException     si el actor es {@code MEDICO} y el bloque no es de
     *                                   su agenda
     */
    @Transactional(readOnly = true)
    public HorarioMedicoResponse buscarPorId(AuthenticatedUser actor, UUID id) {
        var horario = buscarEnElTenant(actor, id);
        exigirPropiedadDeLaAgenda(actor, horario.getMedico().getId());
        return HorarioMedicoMapper.aResponse(horario);
    }

    /**
     * Lista los bloques de disponibilidad de un médico, ordenados por día y hora de inicio.
     *
     * <p>Antes de listar comprueba que el médico exista en la organización del token: un id mal escrito o de
     * otra clínica recibe 404 en vez de una lista vacía que ocultaría el error. El orden lo fija la consulta y
     * es parte del contrato: alimenta la rejilla semanal.</p>
     *
     * @param actor    usuario autenticado de la petición: tenant y rol del token
     * @param medicoId médico dueño de la agenda
     * @return bloques de ese médico en su representación de salida
     * @throws ResourceNotFoundException si no existe un médico con ese id en la organización
     *                                   del token
     * @throws AgendaDeOtroMedicoException     si el actor es {@code MEDICO} y la agenda no es la
     *                                   suya
     */
    @Transactional(readOnly = true)
    public List<HorarioMedicoResponse> listarPorMedico(AuthenticatedUser actor, UUID medicoId) {
        medicoDelTenant(actor, medicoId);
        exigirPropiedadDeLaAgenda(actor, medicoId);
        return horarioMedicoRepository.listarPorMedico(medicoId, actor.tenantId()).stream()
                .map(HorarioMedicoMapper::aResponse)
                .toList();
    }

    /**
     * Reemplaza los cuatro campos editables de un bloque existente.
     *
     * <p>El médico nunca cambia: el request no lo contiene y el mapper no toca la
     * asociación. Las validaciones repiten el orden de {@code crear} —rango, duración,
     * solapamiento— y esta vez el solapamiento se consulta excluyendo el identificador del
     * propio bloque, para que no cuente como solapado consigo mismo.</p>
     *
     * <p>El consultorio sí puede cambiar: un bloque de los cuatro días en un consultorio y uno
     * en otro es el caso que motivó el alcance A2. Sin {@code consultorioId} en el cuerpo el
     * bloque conserva el que ya tiene; con él, el destino se resuelve y se comprueba igual que en
     * el alta.</p>
     *
     * @param actor   usuario autenticado de la petición: tenant y rol del token
     * @param id      identificador del bloque a actualizar
     * @param request datos de entrada validados
     * @return representación del bloque actualizado
     * @throws ResourceNotFoundException        si no existe un bloque con ese id en la
     *                                          organización del token, o el consultorio pedido no
     *                                          existe en ella
     * @throws AgendaDeOtroMedicoException            si el actor es {@code MEDICO} y el bloque no
     *                                          es de su agenda
     * @throws AgendaDeMedicoInactivoException  si el médico dueño del bloque está dado de baja
     *                                          
     * @throws RangoHorarioInvalidoException    si el rango enviado es inválido
     * @throws DuracionConsultaInvalidaException si la duración no es una de
     *                                          {@code {20, 30, 45, 60}}
     * @throws SolapamientoDeHorarioException   si el bloque se solapa con otro del mismo
     *                                          médico y día
     * @throws ConsultorioInactivoParaBloqueException si el consultorio destino del movimiento
     *                                          está dado de baja
     * @throws ConsultorioNoAsignadoAlMedicoException si el consultorio pedido no está asignado
     *                                          al médico del bloque
     */
    @Transactional
    public HorarioMedicoResponse actualizar(AuthenticatedUser actor, UUID id,
            HorarioMedicoRequest request) {
        var horario = buscarEnElTenant(actor, id);
        var medicoId = horario.getMedico().getId();
        exigirPropiedadDeLaAgenda(actor, medicoId);
        exigirMedicoActivo(horario.getMedico());
        validarRango(request.horaInicio(), request.horaFin());
        validarDuracion(request.duracionConsulta());
        comprobarSolapamiento(actor, medicoId, request.diaSemana(), request.horaInicio(),
                request.horaFin(), id);
        var consultorio = request.consultorioId() == null
                ? horario.getConsultorio()
                : consultorioAsignado(actor, horario.getMedico(), request.consultorioId());
        HorarioMedicoMapper.actualizarEntidad(horario, consultorio, request);
        return HorarioMedicoMapper.aResponse(horarioMedicoRepository.save(horario));
    }

    /**
     * Elimina un bloque de disponibilidad.
     *
     * <p>Es un borrado físico, no una baja lógica: la tabla no tiene columna {@code activo}
     * y ninguna otra tabla la referencia, así que no queda estado que conservar.</p>
     *
     * @param actor usuario autenticado de la petición: tenant y rol del token
     * @param id    identificador del bloque a eliminar
     * @throws ResourceNotFoundException si no existe un bloque con ese id en la organización
     *                                   del token
     * @throws AgendaDeOtroMedicoException     si el actor es {@code MEDICO} y el bloque no es de
     *                                   su agenda
     */
    @Transactional
    public void eliminar(AuthenticatedUser actor, UUID id) {
        var horario = buscarEnElTenant(actor, id);
        exigirPropiedadDeLaAgenda(actor, horario.getMedico().getId());
        horarioMedicoRepository.delete(horario);
    }

    /**
     * Resuelve el consultorio donde se dictará el bloque y exige que esté asignado al médico.
     *
     * <p>Sin {@code consultorioId} devuelve el principal del médico, que es lo que la agenda hacía antes de
     * que el bloque dijera dónde atiende. Con {@code consultorioId}, lo resuelve contra el tenant del token:
     * un consultorio de otra clínica y un UUID al azar producen el mismo 404.</p>
     *
     * <p>La asignación se comprueba en los dos caminos: es la regla «primero asignar, después agendar» que la
     * base vuelve a exigir con {@code horario_medico_consultorio_asignado_fkey}, y comprobarla aquí convierte
     * un error de integridad en un {@code 409} que dice qué hacer. Además el consultorio tiene que estar
     * <strong>activo</strong>, porque agendar en una sala dada de baja vuelve a dejar la agenda apuntando a un
     * consultorio cerrado; esa comprobación va antes que la de asignación, porque es la que el administrador
     * tiene que resolver primero.</p>
     *
     * @param actor         usuario autenticado de la petición, del que sale la organización
     * @param medico        médico dueño del bloque, ya resuelto en el tenant
     * @param consultorioId consultorio pedido, o {@code null} para el principal del médico
     * @return el consultorio donde se dictará el bloque
     * @throws ResourceNotFoundException              si el consultorio pedido no existe en la
     *                                                organización del token
     * @throws ConsultorioInactivoParaBloqueException si el consultorio está dado de baja
     * @throws ConsultorioNoAsignadoAlMedicoException si el consultorio no está asignado al médico
     */
    private Consultorio consultorioAsignado(AuthenticatedUser actor, Medico medico, UUID consultorioId) {
        var consultorio = consultorioId == null
                ? medico.getConsultorio()
                : consultorioRepository.buscarPorIdYOrganizacion(consultorioId, actor.tenantId())
                        .orElseThrow(() -> new ResourceNotFoundException("Consultorio", consultorioId));
        exigirConsultorioActivo(consultorio);
        if (medicoConsultorioRepository
                .buscarAsignacion(medico.getId(), consultorio.getId(), actor.tenantId()).isEmpty()) {
            throw ConsultorioNoAsignadoAlMedicoException.porNoEstarAsignado(medico.getId(),
                    consultorio.getId());
        }
        return consultorio;
    }

    /**
     * Exige que el médico esté activo para poder crear o modificar su agenda.
     *
     * <p>El borrado no pasa por aquí a propósito: un médico que ya no atiende tiene que poder limpiar sus
     * bloques, y bloquearlo dejaría registros imposibles de corregir.</p>
     *
     * @param medico médico dueño de la agenda, ya resuelto en el tenant
     * @throws AgendaDeMedicoInactivoException si el médico está dado de baja
     */
    private static void exigirMedicoActivo(Medico medico) {
        if (!medico.isActivo()) {
            throw AgendaDeMedicoInactivoException.porSerDeUnMedicoDadoDeBaja();
        }
    }

    /**
     * Exige que el consultorio donde se dictará el bloque esté activo.
     *
     * @param consultorio consultorio destino del bloque
     * @throws ConsultorioInactivoParaBloqueException si el consultorio está dado de baja
     */
    private static void exigirConsultorioActivo(Consultorio consultorio) {
        if (!consultorio.isActivo()) {
            throw ConsultorioInactivoParaBloqueException.porEstarDadoDeBaja();
        }
    }

    /**
     * Recupera el médico indicado solo si pertenece a la organización del token.
     *
     * <p>Un id inexistente y un id de otra organización producen el mismo
     * {@link ResourceNotFoundException}: el mensaje no confirma que el recurso exista. El
     * acotamiento viaja en el {@code WHERE} de
     * {@link MedicoRepository#buscarPorIdYOrganizacion(UUID, UUID)}, así que el médico de otra
     * clínica no se carga para descartarlo después.</p>
     *
     * @param actor    usuario autenticado de la petición
     * @param medicoId identificador del médico solicitado
     * @return el médico, si existe y pertenece a la organización del token
     * @throws ResourceNotFoundException si no existe o es de otra organización
     */
    private Medico medicoDelTenant(AuthenticatedUser actor, UUID medicoId) {
        return medicoRepository.buscarPorIdYOrganizacion(medicoId, actor.tenantId())
                .orElseThrow(() -> new ResourceNotFoundException("Medico", medicoId));
    }

    /**
     * Recupera el bloque indicado solo si su médico pertenece a la organización del token.
     *
     * <p>Un id inexistente y un bloque de otra organización producen el mismo {@link ResourceNotFoundException}.
     * La tabla no tiene {@code organizacion_id} propia, así que la consulta navega
     * {@code h.medico.organizacion.id} en el {@code WHERE}: el bloque ajeno no se carga siquiera.</p>
     *
     * @param actor usuario autenticado de la petición
     * @param id    identificador del bloque solicitado
     * @return el bloque, si existe y su médico es de la organización del token
     * @throws ResourceNotFoundException si no existe o su médico es de otra organización
     */
    private HorarioMedico buscarEnElTenant(AuthenticatedUser actor, UUID id) {
        return horarioMedicoRepository.buscarPorIdYOrganizacion(id, actor.tenantId())
                .orElseThrow(() -> new ResourceNotFoundException("Horario", id));
    }

    /**
     * Exige que el actor, si es un médico, opere sobre su propia agenda.
     *
     * <p>Un token {@code MEDICO} sin el claim {@code medicoId} no se trata como ajeno: el médico del actor
     * sale de {@link MedicoDelActor}, que cae al vínculo {@code usuario.medico_id} de la organización. Solo
     * cuando no hay ni claim ni vínculo la cuenta no tiene agenda propia y el 403 lo dice con su motivo.</p>
     *
     * @param actor    usuario autenticado de la petición
     * @param medicoId médico dueño de la agenda que la operación tocaría
     * @throws AgendaDeOtroMedicoException si el actor es {@code MEDICO} y la agenda no es la suya
     */
    private void exigirPropiedadDeLaAgenda(AuthenticatedUser actor, UUID medicoId) {
        if (ROL_MEDICO.equals(actor.role()) && !medicoDelActor.de(actor).equals(medicoId)) {
            throw AgendaDeOtroMedicoException.porHorarioAjeno();
        }
    }

    /**
     * Exige que {@code horaInicio} sea estrictamente anterior a {@code horaFin}.
     *
     * @param horaInicio hora de inicio del bloque
     * @param horaFin    hora de fin del bloque
     * @throws RangoHorarioInvalidoException si {@code horaInicio} no es estrictamente
     *                                       anterior a {@code horaFin}
     */
    private static void validarRango(LocalTime horaInicio, LocalTime horaFin) {
        if (!horaInicio.isBefore(horaFin)) {
            throw new RangoHorarioInvalidoException(horaInicio, horaFin);
        }
    }

    /**
     * Exige que la duración pertenezca al conjunto cerrado admitido.
     *
     * @param duracionConsulta duración en minutos a validar
     * @throws DuracionConsultaInvalidaException si no es una de {@code {20, 30, 45, 60}}
     */
    private static void validarDuracion(short duracionConsulta) {
        if (!DURACIONES_PERMITIDAS.contains(duracionConsulta)) {
            throw new DuracionConsultaInvalidaException(duracionConsulta);
        }
    }

    /**
     * Rechaza el bloque si ya existe otro del mismo médico y día que se solape con él.
     *
     * <p>La consulta exige además la organización del token, así que el conteo nunca mira
     * la agenda de otra clínica.</p>
     *
     * @param actor      usuario autenticado de la petición, del que sale la organización
     * @param medicoId   médico dueño de la agenda
     * @param diaSemana  día de la semana del bloque
     * @param horaInicio hora de inicio del bloque
     * @param horaFin    hora de fin del bloque
     * @param idExcluido identificador del bloque que se está editando, o {@link #NINGUN_ID}
     *                   al crear
     * @throws SolapamientoDeHorarioException si hay al menos un bloque que se solapa
     */
    private void comprobarSolapamiento(AuthenticatedUser actor, UUID medicoId, short diaSemana,
            LocalTime horaInicio, LocalTime horaFin, UUID idExcluido) {
        if (horarioMedicoRepository.contarSolapamientos(medicoId, actor.tenantId(), diaSemana,
                horaInicio, horaFin, idExcluido) > 0) {
            throw new SolapamientoDeHorarioException(diaSemana, horaInicio, horaFin);
        }
    }
}
