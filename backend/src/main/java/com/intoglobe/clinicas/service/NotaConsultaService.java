package com.intoglobe.clinicas.service;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.intoglobe.clinicas.config.RelojDeLaClinica;
import com.intoglobe.clinicas.dto.request.CorreccionNotaRequest;
import com.intoglobe.clinicas.dto.request.NotaConsultaRequest;
import com.intoglobe.clinicas.dto.response.NotaConsultaResponse;
import com.intoglobe.clinicas.exception.Cie10InvalidoException;
import com.intoglobe.clinicas.exception.CitaNoAtendidaException;
import com.intoglobe.clinicas.exception.ConflictoDeNotaOriginalException;
import com.intoglobe.clinicas.exception.NotaCerradaException;
import com.intoglobe.clinicas.exception.NotaDeOtroMedicoException;
import com.intoglobe.clinicas.exception.NotaNoCerradaException;
import com.intoglobe.clinicas.exception.RangoDeHistorialInvalidoException;
import com.intoglobe.clinicas.exception.ResourceNotFoundException;
import com.intoglobe.clinicas.integracion.audit.AccionAuditada;
import com.intoglobe.clinicas.integracion.audit.ActorDeLaPeticion;
import com.intoglobe.clinicas.integracion.audit.EmisorDeAuditoria;
import com.intoglobe.clinicas.integracion.audit.ObjetoAuditado;
import com.intoglobe.clinicas.integracion.audit.RecursoAuditado;
import com.intoglobe.clinicas.mapper.NotaConsultaMapper;
import com.intoglobe.clinicas.model.Cie10Codigo;
import com.intoglobe.clinicas.model.Cita;
import com.intoglobe.clinicas.model.EstadoCita;
import com.intoglobe.clinicas.model.NotaConsulta;
import com.intoglobe.clinicas.model.Usuario;
import com.intoglobe.clinicas.repository.Cie10CodigoRepository;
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
 *
 * <p><strong>Auditoría (ADR-014).</strong> Las siete operaciones dejan un evento con el actor del token: las
 * cinco de escritura y la consulta por id, por el id de la nota; el listado por cita, por el de la cita; y el
 * listado por paciente, por su conteo. Ninguno lleva contenido clínico y un rechazo no emite.</p>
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

    /** La restricción que decide si la cita ya tiene su nota; se reconoce por su nombre, único en el esquema. */
    private static final String RESTRICCION_UNA_ORIGINAL_POR_CITA = "uq_nota_consulta_cita_original";

    private final NotaConsultaRepository notaConsultaRepository;
    private final CitaRepository citaRepository;
    private final PacienteRepository pacienteRepository;
    private final UsuarioRepository usuarioRepository;
    private final Cie10CodigoRepository cie10CodigoRepository;
    private final MedicoDelActor medicoDelActor;
    private final EmisorDeAuditoria emisor;
    private final Clock reloj;

    public NotaConsultaService(NotaConsultaRepository notaConsultaRepository,
            CitaRepository citaRepository, PacienteRepository pacienteRepository,
            UsuarioRepository usuarioRepository, Cie10CodigoRepository cie10CodigoRepository,
            MedicoDelActor medicoDelActor, EmisorDeAuditoria emisor,
            @Qualifier(RelojDeLaClinica.NOMBRE_DEL_RELOJ) Clock reloj) {
        this.notaConsultaRepository = notaConsultaRepository;
        this.citaRepository = citaRepository;
        this.pacienteRepository = pacienteRepository;
        this.usuarioRepository = usuarioRepository;
        this.cie10CodigoRepository = cie10CodigoRepository;
        this.medicoDelActor = medicoDelActor;
        this.emisor = emisor;
        this.reloj = reloj;
    }

    /**
     * Una nota de otra organización y una inexistente producen el mismo 404: el acotamiento viaja en el
     * {@code WHERE}. La corrección entra por la cita de su original.
     */
    @Transactional(readOnly = true)
    public NotaConsultaResponse buscarPorId(UUID id, AuthenticatedUser actor) {
        var nota = notaDelTenant(id, actor.tenantId());
        auditar(actor, AccionAuditada.CONSULTA_DE_NOTA_DE_CONSULTA,
                new ObjetoAuditado.RegistroUnico(nota.getId()));
        return NotaConsultaMapper.aResponse(nota);
    }

    /**
     * La cita se resuelve antes de listar: un id de otra organización responde 404 aunque la lista fuera a
     * quedar vacía, que es lo mismo que decir que esa cita no existe en esta clínica.
     */
    @Transactional(readOnly = true)
    public List<NotaConsultaResponse> listarPorCita(UUID citaId, AuthenticatedUser actor) {
        var cita = citaDelTenant(citaId, actor.tenantId());
        var notas = notaConsultaRepository.listarPorCita(cita.getId(), actor.tenantId()).stream()
                .map(NotaConsultaMapper::aResponse)
                .toList();
        auditar(actor, AccionAuditada.LISTADO_DE_NOTAS_DE_CITA,
                new ObjetoAuditado.RegistroUnico(cita.getId()));
        return notas;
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
        var expediente = notaConsultaRepository
                .listarPorPaciente(paciente.getId(), actor.tenantId(), desde, hasta).stream()
                .map(NotaConsultaMapper::aResponse)
                .toList();
        auditar(actor, AccionAuditada.LISTADO_DE_NOTAS_DE_PACIENTE,
                new ObjetoAuditado.ConjuntoDeRegistros(expediente.size()));
        return expediente;
    }

    /**
     * El alta documenta una atención que ocurrió: exige la cita atendida y al médico de esa cita, y el autor
     * sale del token. Una sola original por cita la garantiza la restricción única de la tabla, que es la
     * última palabra; el servicio solo le pone nombre al conflicto.
     */
    @Transactional
    public NotaConsultaResponse crear(UUID citaId, AuthenticatedUser actor,
            NotaConsultaRequest request) {
        exigirQueElRolEscriba(actor);
        var cita = citaDelTenant(citaId, actor.tenantId());
        exigirPropiedadDeLaCita(actor, cita);
        exigirCitaAtendida(cita);
        var diagnosticoCie10 = cie10DelRequest(request);
        var guardada = insertar(
                NotaConsultaMapper.aEntidad(cita, cuentaDelActor(actor), diagnosticoCie10, request));
        auditar(actor, AccionAuditada.ALTA_DE_NOTA_DE_CONSULTA,
                new ObjetoAuditado.RegistroUnico(guardada.getId()));
        return NotaConsultaMapper.aResponse(guardada);
    }

    /**
     * El borrador se edita y la cerrada no: lo escrito al cerrar es registro clínico y su enmienda es otra
     * fila. La edición no toca cita, autor, corrección ni cierre.
     */
    @Transactional
    public NotaConsultaResponse actualizar(UUID id, AuthenticatedUser actor,
            NotaConsultaRequest request) {
        exigirQueElRolEscriba(actor);
        var nota = notaDelTenant(id, actor.tenantId());
        exigirPropiedadDeLaNota(actor, nota);
        if (nota.getCerradaEn() != null) {
            throw NotaCerradaException.alEditar();
        }
        var diagnosticoCie10 = cie10DelRequest(request);
        NotaConsultaMapper.actualizarDatosClinicos(nota, diagnosticoCie10, request);
        var guardada = notaConsultaRepository.save(nota);
        auditar(actor, AccionAuditada.EDICION_DE_NOTA_DE_CONSULTA,
                new ObjetoAuditado.RegistroUnico(guardada.getId()));
        return NotaConsultaMapper.aResponse(guardada);
    }

    /**
     * Cerrar dos veces devuelve el mismo estado: la marca se escribe una sola vez porque sobre esa fecha se
     * cuenta la retención del expediente y moverla correría el plazo. Por la misma razón el evento se emite
     * solo cuando el cierre ocurrió, y no en el reintento idempotente.
     */
    @Transactional
    public NotaConsultaResponse cerrar(UUID id, AuthenticatedUser actor) {
        exigirQueElRolEscriba(actor);
        var nota = notaDelTenant(id, actor.tenantId());
        exigirPropiedadDeLaNota(actor, nota);
        var yaEstabaCerrada = nota.getCerradaEn() != null;
        nota.cerrar(OffsetDateTime.now(reloj));
        var guardada = notaConsultaRepository.save(nota);
        if (!yaEstabaCerrada) {
            auditar(actor, AccionAuditada.CIERRE_DE_NOTA_DE_CONSULTA,
                    new ObjetoAuditado.RegistroUnico(guardada.getId()));
        }
        return NotaConsultaMapper.aResponse(guardada);
    }

    /**
     * La corrección es un registro nuevo: no reescribe el original, nace en borrador con su propio cierre y
     * lo firma el médico de la cita aunque no sea el autor. Su cita se lee de la original, porque la fila
     * nueva no lleva {@code cita_id}.
     *
     * <p>Se puede corregir tanto la original como una corrección previa, siempre que esté cerrada: la
     * cadena no tiene límite de profundidad. La fila nueva no apunta a la nota que el cliente pidió
     * corregir, sino siempre a la <strong>raíz</strong> de la cadena —la original—, para que
     * {@code correccion_de} siga siendo una sola unión sin importar cuántas correcciones tenga el
     * expediente, y para que el historial se siga leyendo como una lista plana bajo la original.</p>
     */
    @Transactional
    public NotaConsultaResponse corregir(UUID id, AuthenticatedUser actor,
            CorreccionNotaRequest request) {
        exigirQueElRolEscriba(actor);
        var objetivo = notaDelTenant(id, actor.tenantId());
        exigirPropiedadDeLaNota(actor, objetivo);
        exigirQueLaNotaEsteCerrada(objetivo);
        var raiz = objetivo.getCorreccionDe() != null ? objetivo.getCorreccionDe() : objetivo;
        var guardada = insertar(
                NotaConsultaMapper.aCorreccion(cuentaDelActor(actor), raiz, request));
        auditar(actor, AccionAuditada.CORRECCION_DE_NOTA_DE_CONSULTA,
                new ObjetoAuditado.RegistroUnico(guardada.getId()));
        return NotaConsultaMapper.aResponse(guardada);
    }

    /**
     * El alta no comprueba antes de insertar: la unicidad de la original la impone la tabla, así que aquí es
     * donde el conflicto se puede nombrar. Cualquier otra violación de integridad se relanza intacta.
     */
    private NotaConsulta insertar(NotaConsulta nota) {
        try {
            return notaConsultaRepository.saveAndFlush(nota);
        } catch (DataIntegrityViolationException excepcion) {
            if (violaLaUnicidadDeLaOriginal(excepcion)) {
                throw ConflictoDeNotaOriginalException.porSegundaOriginal();
            }
            throw excepcion;
        }
    }

    /** Recorre las causas porque el nombre de la restricción viene en el mensaje del proveedor, no arriba. */
    private static boolean violaLaUnicidadDeLaOriginal(Throwable excepcion) {
        for (var actual = excepcion; actual != null; actual = actual.getCause()) {
            var mensaje = actual.getMessage();
            if (mensaje != null && mensaje.contains(RESTRICCION_UNA_ORIGINAL_POR_CITA)) {
                return true;
            }
            if (actual.getCause() == actual) {
                break;
            }
        }
        return false;
    }

    /**
     * El principal HTTP se convierte aquí y no en {@code integracion.audit}: esa frontera de salida no conoce
     * la seguridad, y hacerla depender de ella cambiaría una decisión de arquitectura, no un detalle.
     */
    private void auditar(AuthenticatedUser actor, AccionAuditada accion, ObjetoAuditado objeto) {
        emisor.emitir(new ActorDeLaPeticion(actor.id(), actor.tenantId()), accion,
                RecursoAuditado.NOTA_DE_CONSULTA, objeto);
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
            throw NotaDeOtroMedicoException.porCitaDeOtroMedico();
        }
    }

    /** El estado de la cita es una regla propia del alta y no un efecto de otra: cualquier otro estado la niega. */
    private static void exigirCitaAtendida(Cita cita) {
        if (cita.getEstado() != EstadoCita.ATENDIDA) {
            throw CitaNoAtendidaException.porEstado(cita.getEstado());
        }
    }

    /** Lo que se corrige es una nota cerrada —original o corrección—: el borrador se edita directamente. */
    private static void exigirQueLaNotaEsteCerrada(NotaConsulta nota) {
        if (nota.getCerradaEn() == null) {
            throw NotaNoCerradaException.porBorrador();
        }
    }

    /**
     * El rango es obligatorio y semiabierto: sin las dos fechas no hay expediente que leer, y uno invertido
     * no puede devolver nada, así que una lista vacía ocultaría que el cliente pidió mal las fechas.
     */
    private static void exigirRangoDelExpediente(OffsetDateTime desde, OffsetDateTime hasta) {
        if (desde == null) {
            throw RangoDeHistorialInvalidoException.porParametroAusente("desde");
        }
        if (hasta == null) {
            throw RangoDeHistorialInvalidoException.porParametroAusente("hasta");
        }
        if (!desde.isBefore(hasta)) {
            throw RangoDeHistorialInvalidoException.porRangoInvertido(desde, hasta);
        }
    }

    /**
     * El diagnóstico codificado es opcional: {@code null} si la petición no trae código. Si trae uno, debe
     * existir en el catálogo —sembrado por la migración, no por esta ruta— o la petición es un 400, nunca
     * un 404: el recurso que no existe es un dato del cuerpo, no algo que el cliente pidió por su
     * identificador.
     */
    private Cie10Codigo cie10DelRequest(NotaConsultaRequest request) {
        if (request.diagnosticoCie10() == null) {
            return null;
        }
        return cie10CodigoRepository.findById(request.diagnosticoCie10())
                .orElseThrow(() -> Cie10InvalidoException.porCodigoInexistente(request.diagnosticoCie10()));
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
