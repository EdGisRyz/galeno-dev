package com.intoglobe.clinicas.service;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.intoglobe.clinicas.dto.request.ActualizacionDeNotaRequest;
import com.intoglobe.clinicas.dto.request.CorreccionDeNotaRequest;
import com.intoglobe.clinicas.dto.request.NotaConsultaRequest;
import com.intoglobe.clinicas.dto.response.NotaConsultaResponse;
import com.intoglobe.clinicas.exception.AgendaDeOtroMedicoException;
import com.intoglobe.clinicas.exception.CitaNoAtendidaException;
import com.intoglobe.clinicas.exception.NotaCerradaException;
import com.intoglobe.clinicas.exception.NotaNoCerradaException;
import com.intoglobe.clinicas.exception.RangoDeAgendaInvalidoException;
import com.intoglobe.clinicas.exception.ResourceNotFoundException;
import com.intoglobe.clinicas.mapper.NotaConsultaMapper;
import com.intoglobe.clinicas.model.Cita;
import com.intoglobe.clinicas.model.EstadoCita;
import com.intoglobe.clinicas.model.NotaConsulta;
import com.intoglobe.clinicas.model.Usuario;
import com.intoglobe.clinicas.repository.CitaRepository;
import com.intoglobe.clinicas.repository.NotaConsultaRepository;
import com.intoglobe.clinicas.repository.PacienteRepository;
import com.intoglobe.clinicas.repository.UsuarioRepository;
import com.intoglobe.clinicas.security.AuthenticatedUser;
import com.intoglobe.clinicas.security.MedicoDelActor;

/**
 * Lectura y escritura del expediente: consulta de notas, alta de la nota de una cita, edición del borrador,
 * cierre y corrección.
 *
 * <p><strong>El orden de las comprobaciones es contractual</strong>: el rol del token —403 sin leer la
 * base—, la pertenencia del recurso a la organización del actor —404, nunca 403, para no confirmar que
 * existe en otra clínica—, la propiedad de la cita —403, y por eso un recurso ajeno responde 404 antes que
 * 403— y las reglas de la nota. El estado de la cita se comprueba al final porque un rol sin permiso no
 * necesita saber en qué estado está un recurso que no puede documentar.</p>
 *
 * <p><strong>La lectura no se limita por autor.</strong> El expediente pertenece al paciente: quien puede
 * leer su organización lee cualquier nota de ella —también las correcciones— y lo único que se acota es el
 * tenant, con 404 para el recurso de otra clínica. El listado resuelve primero a su dueño —la cita o el
 * paciente— porque una lista vacía por un id ajeno ocultaría el error del cliente.</p>
 *
 * <p><strong>El registro clínico no se reescribe.</strong> El borrador se edita; al cerrarlo la nota pasa a
 * ser historia y la enmienda es una fila nueva que apunta a la original por {@code correccion_de}. La
 * corrección la firma el médico de la cita aunque no sea el autor del original: el expediente pertenece al
 * paciente y no al profesional, y quien firma queda en la fila nueva y en la auditoría, nunca reescribiendo
 * la anterior.</p>
 *
 * <p><strong>La propiedad se lee de la cita.</strong> La nota no guarda organización, paciente ni médico: los
 * hereda de su cita y, en una corrección —que nace sin {@code cita_id}—, de la cita de su original. El
 * médico del actor lo resuelve {@link MedicoDelActor}, que es la única fuente de precedencia entre el claim
 * del token y el vínculo de la cuenta.</p>
 *
 * <p><strong>El servicio devuelve el DTO</strong> y no la entidad: la traducción vive en
 * {@link NotaConsultaMapper}, que solo lee identificadores de las asociaciones y nunca las inicializa.</p>
 */
@Service
public class NotaConsultaService {

    /** Único rol que escribe contenido clínico: administración y recepción operan la agenda, no el expediente. */
    private static final String ROL_MEDICO = "MEDICO";

    /** El rechazo por rol publica el 403 genérico de la plataforma; el motivo queda para el registro. */
    private static final String MENSAJE_SOLO_EL_MEDICO_ESCRIBE =
            "Solo el médico de la cita escribe el contenido clínico del expediente";

    /**
     * Una cuenta sin provisionar en la organización no escribe el expediente, y el motivo queda para el
     * registro: el {@code sub} del token no es el id de ninguna fila de {@code usuario}, así que publicarlo
     * como recurso inexistente nombraría algo que nadie pidió.
     */
    private static final String MENSAJE_CUENTA_SIN_PROVISIONAR =
            "La cuenta del token no está provisionada en esta organización";

    private final NotaConsultaRepository notaConsultaRepository;
    private final CitaRepository citaRepository;
    private final PacienteRepository pacienteRepository;
    private final UsuarioRepository usuarioRepository;
    private final MedicoDelActor medicoDelActor;

    public NotaConsultaService(NotaConsultaRepository notaConsultaRepository,
            CitaRepository citaRepository, PacienteRepository pacienteRepository,
            UsuarioRepository usuarioRepository, MedicoDelActor medicoDelActor) {
        this.notaConsultaRepository = notaConsultaRepository;
        this.citaRepository = citaRepository;
        this.pacienteRepository = pacienteRepository;
        this.usuarioRepository = usuarioRepository;
        this.medicoDelActor = medicoDelActor;
    }

    /**
     * Una nota de otra organización y una inexistente producen el mismo 404: el acotamiento viaja en el
     * {@code WHERE}. La corrección entra por la cita de su original.
     */
    @Transactional(readOnly = true)
    public NotaConsultaResponse buscarPorId(UUID id, AuthenticatedUser actor) {
        return NotaConsultaMapper.aResponse(notaDelTenant(id, actor.tenantId()));
    }

    /**
     * La cita se resuelve antes de listar: un id de otra organización responde 404 aunque la lista fuera a
     * quedar vacía, que es lo mismo que decir que esa cita no existe en esta clínica.
     */
    @Transactional(readOnly = true)
    public List<NotaConsultaResponse> listarPorCita(UUID citaId, AuthenticatedUser actor) {
        var cita = citaDelTenant(citaId, actor.tenantId());
        return notaConsultaRepository.listarPorCita(cita.getId(), actor.tenantId()).stream()
                .map(NotaConsultaMapper::aResponse)
                .toList();
    }

    /**
     * Es la lectura del expediente y también resuelve primero a su dueño. El rango es semiabierto y se
     * valida antes de leer: uno invertido no puede devolver nada y el cliente no sabría si el expediente
     * está vacío o si pidió mal las fechas.
     */
    @Transactional(readOnly = true)
    public List<NotaConsultaResponse> listarPorPaciente(UUID pacienteId, AuthenticatedUser actor,
            OffsetDateTime desde, OffsetDateTime hasta) {
        exigirRangoDelExpediente(desde, hasta);
        var paciente = pacienteRepository.buscarPorIdYOrganizacion(pacienteId, actor.tenantId())
                .orElseThrow(() -> new ResourceNotFoundException("Paciente", pacienteId));
        return notaConsultaRepository
                .listarPorPaciente(paciente.getId(), actor.tenantId(), desde, hasta).stream()
                .map(NotaConsultaMapper::aResponse)
                .toList();
    }

    /**
     * El alta documenta una atención que ocurrió: exige la cita atendida y al médico de esa cita, y el autor
     * sale del token. Una sola original por cita la garantiza la restricción única de la tabla, que es la
     * última palabra y el traductor publica como conflicto.
     */
    @Transactional
    public NotaConsultaResponse crear(UUID citaId, AuthenticatedUser actor,
            NotaConsultaRequest request) {
        exigirQueElRolEscriba(actor);
        var cita = citaDelTenant(citaId, actor.tenantId());
        exigirPropiedadDeLaCita(actor, cita);
        exigirCitaAtendida(cita);
        var guardada = notaConsultaRepository.saveAndFlush(
                NotaConsultaMapper.aEntidad(cita, cuentaDelActor(actor), request));
        return NotaConsultaMapper.aResponse(guardada);
    }

    /**
     * El borrador se edita y la cerrada no: lo escrito al cerrar es registro clínico y su enmienda es otra
     * fila. La edición no toca cita, autor, corrección ni cierre.
     */
    @Transactional
    public NotaConsultaResponse actualizar(UUID id, AuthenticatedUser actor,
            ActualizacionDeNotaRequest request) {
        exigirQueElRolEscriba(actor);
        var nota = notaDelTenant(id, actor.tenantId());
        exigirPropiedadDeLaNota(actor, nota);
        if (nota.getCerradaEn() != null) {
            throw NotaCerradaException.alEditar();
        }
        NotaConsultaMapper.actualizarContenido(nota, request);
        return NotaConsultaMapper.aResponse(notaConsultaRepository.save(nota));
    }

    /**
     * Cerrar dos veces devuelve el mismo estado: la marca se escribe una sola vez porque sobre esa fecha se
     * cuenta la retención del expediente y moverla correría el plazo.
     */
    @Transactional
    public NotaConsultaResponse cerrar(UUID id, AuthenticatedUser actor) {
        exigirQueElRolEscriba(actor);
        var nota = notaDelTenant(id, actor.tenantId());
        exigirPropiedadDeLaNota(actor, nota);
        nota.cerrar(OffsetDateTime.now());
        return NotaConsultaMapper.aResponse(notaConsultaRepository.save(nota));
    }

    /**
     * La corrección es un registro nuevo: no reescribe el original, nace en borrador con su propio cierre y
     * lo firma el médico de la cita aunque no sea el autor. Su cita se lee de la original, porque la fila
     * nueva no lleva {@code cita_id}.
     */
    @Transactional
    public NotaConsultaResponse corregir(UUID id, AuthenticatedUser actor,
            CorreccionDeNotaRequest request) {
        exigirQueElRolEscriba(actor);
        var original = notaDelTenant(id, actor.tenantId());
        exigirPropiedadDeLaNota(actor, original);
        exigirQueSeCorrijaUnOriginalCerrado(original);
        var guardada = notaConsultaRepository.saveAndFlush(
                NotaConsultaMapper.aCorreccion(cuentaDelActor(actor), original, request));
        return NotaConsultaMapper.aResponse(guardada);
    }

    /** El expediente es dato clínico: la matriz de seguridad repite la celda y esta guarda es la que sobrevive. */
    private static void exigirQueElRolEscriba(AuthenticatedUser actor) {
        if (!ROL_MEDICO.equals(actor.role())) {
            throw new AccessDeniedException(MENSAJE_SOLO_EL_MEDICO_ESCRIBE);
        }
    }

    /** En una corrección no hay cita propia: la propiedad se comprueba contra la cita de su original. */
    private void exigirPropiedadDeLaNota(AuthenticatedUser actor, NotaConsulta nota) {
        exigirPropiedadDeLaCita(actor, citaDeLaNota(nota));
    }

    /** La nota del expediente de otro médico de la misma organización es un 403, no un 404. */
    private void exigirPropiedadDeLaCita(AuthenticatedUser actor, Cita cita) {
        if (!medicoDelActor.de(actor).equals(cita.getMedico().getId())) {
            throw AgendaDeOtroMedicoException.porAgendaAjena();
        }
    }

    /** El estado de la cita es una regla propia del alta y no un efecto de otra: cualquier otro estado la niega. */
    private static void exigirCitaAtendida(Cita cita) {
        if (cita.getEstado() != EstadoCita.ATENDIDA) {
            throw CitaNoAtendidaException.porEstado(cita.getEstado());
        }
    }

    /** Lo que se corrige es la original cerrada: el borrador se edita y la corrección se agrega al original. */
    private static void exigirQueSeCorrijaUnOriginalCerrado(NotaConsulta nota) {
        if (nota.getCorreccionDe() != null) {
            throw NotaNoCerradaException.porSerCorreccion();
        }
        if (nota.getCerradaEn() == null) {
            throw NotaNoCerradaException.porBorrador();
        }
    }

    /**
     * Mismo 400 y mismo traductor que el rango de la agenda: es la misma regla de intervalo semiabierto y un
     * tipo propio solo duplicaría el contrato de error.
     */
    private static void exigirRangoDelExpediente(OffsetDateTime desde, OffsetDateTime hasta) {
        if (!desde.isBefore(hasta)) {
            throw RangoDeAgendaInvalidoException.porRangoInvertido(desde, hasta);
        }
    }

    /**
     * Quien firma es la cuenta del token: el autor de una nota no llega nunca en el cuerpo. El {@code sub} se
     * resuelve por {@code auth_user_id} y no por clave primaria —la misma regla que aplica {@link MedicoDelActor}—,
     * y una cuenta sin provisionar es un rechazo de permiso: un 404 nombraría como recurso un identificador que
     * nadie pidió y que no es el id de ninguna fila de {@code usuario}.
     */
    private Usuario cuentaDelActor(AuthenticatedUser actor) {
        return usuarioRepository.buscarPorAuthUserIdYOrganizacion(actor.id(), actor.tenantId())
                .orElseThrow(() -> new AccessDeniedException(MENSAJE_CUENTA_SIN_PROVISIONAR));
    }

    /** Un id de otra organización y uno inexistente producen el mismo 404; el acotamiento viaja en el WHERE. */
    private Cita citaDelTenant(UUID citaId, UUID tenantId) {
        return citaRepository.buscarPorIdYOrganizacion(citaId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Cita", citaId));
    }

    private NotaConsulta notaDelTenant(UUID id, UUID tenantId) {
        return notaConsultaRepository.buscarPorIdYOrganizacion(id, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("NotaConsulta", id));
    }

    /** Es la única vía de una corrección a su cita, a su organización y a su paciente. */
    private static Cita citaDeLaNota(NotaConsulta nota) {
        return nota.getCita() != null ? nota.getCita() : nota.getCorreccionDe().getCita();
    }
}
