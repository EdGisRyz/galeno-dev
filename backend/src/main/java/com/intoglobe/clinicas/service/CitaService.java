package com.intoglobe.clinicas.service;

import java.time.DateTimeException;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.core.env.Environment;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.intoglobe.clinicas.dto.response.CitaResponse;
import com.intoglobe.clinicas.exception.AgendaDeOtroMedicoException;
import com.intoglobe.clinicas.exception.CancelacionPorCambioDeEstadoException;
import com.intoglobe.clinicas.exception.CitaAtendidaEnElFuturoException;
import com.intoglobe.clinicas.exception.CitaEnElPasadoException;
import com.intoglobe.clinicas.exception.CitaFueraDeHorarioException;
import com.intoglobe.clinicas.exception.OperacionDeCitaNoPermitidaParaElRolException;
import com.intoglobe.clinicas.exception.RangoDeAgendaInvalidoException;
import com.intoglobe.clinicas.exception.RecursoInactivoParaCitaException;
import com.intoglobe.clinicas.exception.ResourceNotFoundException;
import com.intoglobe.clinicas.exception.SolapamientoDeCitasException;
import com.intoglobe.clinicas.exception.TransicionDeEstadoNoPermitidaException;
import com.intoglobe.clinicas.integracion.audit.AccionAuditada;
import com.intoglobe.clinicas.integracion.audit.ActorDeLaPeticion;
import com.intoglobe.clinicas.integracion.audit.EmisorDeAuditoria;
import com.intoglobe.clinicas.integracion.audit.ObjetoAuditado;
import com.intoglobe.clinicas.integracion.audit.RecursoAuditado;
import com.intoglobe.clinicas.mapper.CitaMapper;
import com.intoglobe.clinicas.model.CanceladaPor;
import com.intoglobe.clinicas.model.Cita;
import com.intoglobe.clinicas.model.Consultorio;
import com.intoglobe.clinicas.model.EstadoCita;
import com.intoglobe.clinicas.model.Medico;
import com.intoglobe.clinicas.model.Organizacion;
import com.intoglobe.clinicas.model.Paciente;
import com.intoglobe.clinicas.repository.CitaRepository;
import com.intoglobe.clinicas.repository.ConsultorioRepository;
import com.intoglobe.clinicas.repository.HorarioMedicoRepository;
import com.intoglobe.clinicas.repository.MedicoRepository;
import com.intoglobe.clinicas.repository.OrganizacionRepository;
import com.intoglobe.clinicas.repository.PacienteRepository;
import com.intoglobe.clinicas.security.AuthenticatedUser;
import com.intoglobe.clinicas.security.MedicoDelActor;
import com.intoglobe.clinicas.security.TenantAccessGuard;

/**
 * Ciclo de vida de la cita: alta, consulta, agenda, cambio de estado, cancelación y reprogramación.
 *
 * <p><strong>El orden de las comprobaciones es contractual</strong>: tenant del path —403 sin leer la
 * base—, pertenencia de cada recurso a la organización del token —404, nunca 403, para no confirmar que
 * existe en otra clínica—, propiedad de la agenda si el actor es médico —403, y por eso un recurso ajeno
 * responde 404 antes que 403— y las reglas del agendamiento. La agenda comprueba el rango antes de
 * resolver al médico porque un rango invertido es un defecto de la petición, no del recurso.</p>
 *
 * <p><strong>Tres rechazos que no se confunden.</strong> Un 409 dice que la arista no existe en la
 * matriz; un 403 con el motivo de la agenda dice que la cita es de otro médico o que la cuenta no tiene
 * agenda; y un 403 con el motivo del rol dice que ese rol no registra ese estado —el estado sería
 * válido y lo que falta es el permiso—. El {@code MEDICO} solo marca {@code ATENDIDA} y
 * {@code NO_ASISTIO} en las suyas; confirmar, cancelar y reprogramar son de administración y
 * recepción.</p>
 *
 * <p>La duración no se recibe: se copia del bloque de horario que contiene el inicio, que es el dueño de
 * la franja y del tamaño de cada consulta. La cita histórica no se reescribe: cancelar es un estado con
 * tres columnas propias y reprogramar crea una cita nueva enlazada por el origen.</p>
 *
 * <p><strong>De quién es la agenda.</strong> El rol {@code MEDICO} no dice a qué médico pertenece, así que
 * además del rol se comprueba la propiedad con el mismo criterio que los módulos de horarios y consultorios
 * asignados: lo resuelve {@link MedicoDelActor}, que da precedencia al claim {@code medicoId} del token —lo
 * que el emisor afirma y no cuesta una lectura— y, si no viene, cae al vínculo {@code usuario.medico_id}
 * acotado a la organización, porque el emisor de staging no confirma todavía que emita el claim. Sin ninguna
 * de las dos fuentes es 403, y como el vínculo es un dato de la clínica, corregirlo surte efecto sin esperar
 * a que caduque un token.</p>
 *
 * <p><strong>Auditoría (ADR-014).</strong> Cada operación con éxito deja un evento con el actor del token y
 * el id de la cita, salvo el listado, que deja el conteo de lo expuesto, y la reprogramación, que deja los
 * dos: la nueva y la que reemplaza. La fila guarda solo la categoría de quien cancela, así que el usuario
 * concreto vive aquí; un rechazo no emite y el fallo del destino lo absorbe {@link EmisorDeAuditoria}.</p>
 *
 * <p><strong>La franja se interpreta en la zona de la clínica.</strong> El instante se guarda tal cual,
 * pero los bloques están en hora local: compararlos en UTC rechazaría una cita de las 09:00 como de las
 * 15:00. La conversión vive aquí y no en el DTO porque un record de transporte no conoce la configuración
 * del despliegue y la regla es del agendamiento, no del contrato HTTP.</p>
 */
@Service
public class CitaService {

    /** Al agendar, este UUID no excluye ninguna fila —el {@code id} nunca es nulo—; uno nulo excluiría todas. */
    private static final UUID NINGUNA_CITA = new UUID(0L, 0L);

    /** El traductor publica el 403 genérico; el registro local y las pruebas necesitan distinguir este caso. */
    private static final String MENSAJE_ROL_SIN_CATEGORIA_DE_CANCELACION =
            "El rol del token no tiene categoría de cancelación";

    /** Único rol con agenda propia: los demás operan la agenda completa de su organización. */
    private static final String ROL_MEDICO = "MEDICO";

    /** Propiedad con la zona horaria de la clínica, con la que se interpretan los bloques de horario. */
    public static final String PROPIEDAD_ZONA_HORARIA = "app.citas.zona-horaria";

    /** Nombra la propiedad y la decisión: una errata no puede degradar en silencio a UTC. */
    private static final String MENSAJE_ZONA_HORARIA_INVALIDA =
            "Configuración de citas inválida: " + PROPIEDAD_ZONA_HORARIA
                    + " debe ser una zona horaria IANA —por ejemplo America/Mexico_City— y no puede quedar "
                    + "en blanco. Una zona inválida no cae a UTC: la agenda quedaría en otra hora";

    /**
     * El mapa es la matriz: los terminales no figuran como origen, y un estado ausente devuelve el conjunto
     * vacío en vez de admitir una arista por omisión.
     */
    private static final Map<EstadoCita, Set<EstadoCita>> ARISTAS_DEL_CAMBIO_DE_ESTADO = Map.of(
            EstadoCita.SIN_CONFIRMAR, Set.of(EstadoCita.CONFIRMADA, EstadoCita.NO_ASISTIO),
            EstadoCita.CONFIRMADA, Set.of(EstadoCita.ATENDIDA, EstadoCita.NO_ASISTIO));

    private final CitaRepository citaRepository;
    private final OrganizacionRepository organizacionRepository;
    private final PacienteRepository pacienteRepository;
    private final MedicoRepository medicoRepository;
    private final ConsultorioRepository consultorioRepository;
    private final HorarioMedicoRepository horarioMedicoRepository;
    private final MedicoDelActor medicoDelActor;
    private final EmisorDeAuditoria emisor;
    private final ZoneId zonaHoraria;

    public CitaService(CitaRepository citaRepository, OrganizacionRepository organizacionRepository,
            PacienteRepository pacienteRepository, MedicoRepository medicoRepository,
            ConsultorioRepository consultorioRepository,
            HorarioMedicoRepository horarioMedicoRepository, MedicoDelActor medicoDelActor,
            EmisorDeAuditoria emisor, Environment entorno) {
        this.citaRepository = citaRepository;
        this.organizacionRepository = organizacionRepository;
        this.pacienteRepository = pacienteRepository;
        this.medicoRepository = medicoRepository;
        this.consultorioRepository = consultorioRepository;
        this.horarioMedicoRepository = horarioMedicoRepository;
        this.medicoDelActor = medicoDelActor;
        this.emisor = emisor;
        this.zonaHoraria = zonaHorariaDeLaClinica(entorno);
    }

    /**
     * La organización del path se contrasta antes de cualquier lectura y los tres recursos se resuelven
     * acotados al tenant: un id ajeno y uno inexistente producen el mismo 404. El flush es lo que permite
     * devolver el {@code createdAt} que genera el insert.
     */
    @Transactional
    public CitaResponse crear(UUID organizacionId, AuthenticatedUser actor, UUID pacienteId,
            UUID medicoId, UUID consultorioId, OffsetDateTime fechaHora, String motivo) {
        TenantAccessGuard.exigirMismoTenant(organizacionId, actor.tenantId());
        var organizacion = organizacionRepository.findById(organizacionId)
                .orElseThrow(() -> new ResourceNotFoundException("Organizacion", organizacionId));
        var paciente = pacienteDelTenant(pacienteId, organizacionId);
        var medico = medicoDelTenant(medicoId, organizacionId);
        exigirAgendaPropia(actor, medico.getId());
        var consultorio = consultorioDelTenant(consultorioId, organizacionId);
        var duracionMin = exigirAgendamientoPosible(organizacion, medico, paciente, consultorio,
                fechaHora, NINGUNA_CITA);
        var creada = citaRepository.saveAndFlush(CitaMapper.aEntidad(organizacion, paciente, medico,
                consultorio, fechaHora, duracionMin, motivo));
        auditar(actor, AccionAuditada.ALTA_DE_CITA, new ObjetoAuditado.RegistroUnico(creada.getId()));
        return CitaMapper.aResponse(creada);
    }

    /** El 404 se decide antes que la propiedad: un {@code 403} por una cita ajena confirmaría que existe. */
    @Transactional(readOnly = true)
    public CitaResponse buscarPorId(UUID id, AuthenticatedUser actor) {
        var cita = buscarDelTenant(id, actor.tenantId());
        exigirAgendaPropia(actor, cita.getMedico().getId());
        auditar(actor, AccionAuditada.CONSULTA_DE_CITA, new ObjetoAuditado.RegistroUnico(cita.getId()));
        return CitaMapper.aResponse(cita);
    }

    /** El médico se resuelve antes de listar: una lista vacía por un id ajeno ocultaría el error del cliente. */
    @Transactional(readOnly = true)
    public List<CitaResponse> listarPorMedicoYRango(UUID medicoId, AuthenticatedUser actor,
            OffsetDateTime desde, OffsetDateTime hasta) {
        exigirRangoDeLaAgenda(desde, hasta);
        var medico = medicoDelTenant(medicoId, actor.tenantId());
        exigirAgendaPropia(actor, medico.getId());
        var agenda = citaRepository.listarPorMedicoYRango(medicoId, actor.tenantId(), desde, hasta)
                .stream()
                .map(CitaMapper::aResponse)
                .toList();
        auditar(actor, AccionAuditada.LISTADO_DE_CITAS,
                new ObjetoAuditado.ConjuntoDeRegistros(agenda.size()));
        return agenda;
    }

    /**
     * Cancelar por esta vía es 400 y no 409 porque es un defecto de protocolo: esa operación exige un motivo
     * que el cambio de estado no transporta. El rol se comprueba antes de la matriz: un {@code MEDICO} que
     * pide otro estado recibe el 403 del rol aunque la arista exista para otro papel.
     *
     * <p>Marcar {@code ATENDIDA} exige que el inicio ya haya pasado, porque el expediente documenta la
     * consulta por ese estado y declararlo por adelantado lo haría documentar una atención inexistente. No
     * reabre las reglas del agendamiento: una cita de ayer se cierra hoy sin revisar horario ni recursos.</p>
     *
     * <p><strong>Excepción puntual, solo para {@code MEDICO} (revisión de la decisión 9, 2026-12-15).</strong>
     * Si recepción nunca confirmó la cita y su hora ya pasó, el médico la marca {@code ATENDIDA} igual
     * aunque siga en {@code SIN_CONFIRMAR}: tenía al paciente enfrente y la agenda no puede dejarlo sin poder
     * documentar la consulta por un olvido ajeno. La decisión original apostaba a una fase donde el propio
     * paciente confirma su cita, que no está en curso; mientras tanto, esta es la única arista fuera de la
     * matriz que un rol puede forzar, y solo para su propio destino permitido. {@code RECEPCIONISTA} y
     * {@code ADMIN} no ganan nada aquí: para ellos sigue exigiéndose pasar por {@code CONFIRMADA}.</p>
     */
    @Transactional
    public CitaResponse cambiarEstado(UUID id, AuthenticatedUser actor, EstadoCita estado) {
        var cita = buscarDelTenant(id, actor.tenantId());
        exigirAgendaPropia(actor, cita.getMedico().getId());
        exigirEstadoQueElRolRegistra(actor, estado);
        if (estado == EstadoCita.CANCELADA) {
            throw CancelacionPorCambioDeEstadoException.noPermitida();
        }
        var aristaValida = ARISTAS_DEL_CAMBIO_DE_ESTADO.getOrDefault(cita.getEstado(), Set.of())
                .contains(estado)
                || (ROL_MEDICO.equals(actor.role()) && cita.getEstado() == EstadoCita.SIN_CONFIRMAR
                        && estado == EstadoCita.ATENDIDA);
        if (!aristaValida) {
            throw TransicionDeEstadoNoPermitidaException.entreEstados(cita.getEstado(), estado);
        }
        switch (estado) {
            case CONFIRMADA -> cita.confirmar();
            case ATENDIDA -> {
                exigirQueLaCitaYaHayaEmpezado(cita);
                cita.marcarAtendida();
            }
            case NO_ASISTIO -> cita.marcarNoAsistio();
            default -> throw TransicionDeEstadoNoPermitidaException.entreEstados(cita.getEstado(),
                    estado);
        }
        var actualizada = citaRepository.save(cita);
        auditar(actor, AccionAuditada.CAMBIO_DE_ESTADO_DE_CITA,
                new ObjetoAuditado.RegistroUnico(actualizada.getId()));
        return CitaMapper.aResponse(actualizada);
    }

    /**
     * La fecha la pone el servidor y la categoría sale del rol del token, nunca del cuerpo: la fila dice qué
     * papel canceló y el usuario concreto queda en la auditoría.
     */
    @Transactional
    public CitaResponse cancelar(UUID id, AuthenticatedUser actor, String motivo) {
        var cita = buscarDelTenant(id, actor.tenantId());
        exigirAgendaPropia(actor, cita.getMedico().getId());
        if (!esViva(cita.getEstado())) {
            throw TransicionDeEstadoNoPermitidaException.alCancelar(cita.getEstado());
        }
        cita.cancelar(motivo, OffsetDateTime.now(), categoriaDeCancelacion(actor.role()));
        var cancelada = citaRepository.save(cita);
        auditar(actor, AccionAuditada.CANCELACION_DE_CITA,
                new ObjetoAuditado.RegistroUnico(cancelada.getId()));
        return CitaMapper.aResponse(cancelada);
    }

    /**
     * La original pasa a {@code REAGENDADA} si estaba viva y se queda tal cual si ya era terminal —su fila
     * registra lo que ocurrió—, y una cita muerta no se reprograma porque no tiene continuación. El flush es
     * lo que permite devolver el {@code createdAt} de la cita nueva.
     */
    @Transactional
    public CitaResponse reprogramar(UUID id, AuthenticatedUser actor, OffsetDateTime fechaHora,
            UUID consultorioId) {
        var original = buscarDelTenant(id, actor.tenantId());
        exigirAgendaPropia(actor, original.getMedico().getId());
        if (original.getEstado() == EstadoCita.CANCELADA
                || original.getEstado() == EstadoCita.REAGENDADA) {
            throw TransicionDeEstadoNoPermitidaException.alReprogramar(original.getEstado());
        }
        var organizacion = original.getOrganizacion();
        var consultorio = consultorioDelTenant(consultorioId, organizacion.getId());
        var duracionMin = exigirAgendamientoPosible(organizacion, original.getMedico(),
                original.getPaciente(), consultorio, fechaHora, original.getId());
        var nueva = CitaMapper.aCopiaReprogramada(original, consultorio, fechaHora, duracionMin);
        if (esViva(original.getEstado())) {
            original.marcarReagendada();
            citaRepository.save(original);
        }
        var guardada = citaRepository.saveAndFlush(nueva);
        auditar(actor, AccionAuditada.REPROGRAMACION_DE_CITA,
                new ObjetoAuditado.Reemplazo(guardada.getId(), original.getId()));
        return CitaMapper.aResponse(guardada);
    }

    /**
     * La comparación es contra el instante de inicio y no contra el día, en el reloj de la clínica: una cita
     * de hoy cuya hora todavía no llegó tampoco se puede atender. Solo aplica a la atención; no presentarse o
     * cancelar siguen disponibles sobre una cita futura.
     */
    private void exigirQueLaCitaYaHayaEmpezado(Cita cita) {
        if (cita.getFechaHora().isAfter(OffsetDateTime.now(zonaHoraria))) {
            throw CitaAtendidaEnElFuturoException.porNoHaberEmpezado(cita.getFechaHora());
        }
    }

    /**
     * La conversión del principal HTTP al actor del evento se queda aquí: {@code integracion.audit} no
     * conoce la seguridad ni puede depender de ella.
     */
    private void auditar(AuthenticatedUser actor, AccionAuditada accion, ObjetoAuditado objeto) {
        emisor.emitir(new ActorDeLaPeticion(actor.id(), actor.tenantId()), accion, RecursoAuditado.CITA,
                objeto);
    }

    /** Sin ninguna fuente —ni claim ni vínculo— se rechaza con su propio mensaje, no con cualquier agenda. */
    private void exigirAgendaPropia(AuthenticatedUser actor, UUID medicoId) {
        if (!ROL_MEDICO.equals(actor.role())) {
            return;
        }
        if (!medicoDelActor.de(actor).equals(medicoId)) {
            throw AgendaDeOtroMedicoException.porAgendaAjena();
        }
    }

    /**
     * El {@code MEDICO} registra la atención y no decide el ciclo: cualquier otro destino es 403 aunque la
     * arista exista. Va antes del 400 de {@code CANCELADA} y del 409 de la matriz porque el permiso no
     * depende de lo que el cuerpo pida.
     */
    private static void exigirEstadoQueElRolRegistra(AuthenticatedUser actor, EstadoCita estado) {
        if (!ROL_MEDICO.equals(actor.role())) {
            return;
        }
        if (estado != EstadoCita.ATENDIDA && estado != EstadoCita.NO_ASISTIO) {
            throw OperacionDeCitaNoPermitidaParaElRolException.paraElRolMedico(estado);
        }
    }

    /**
     * Se valida al construir el bean: una zona inválida o en blanco aborta el arranque en vez de degradar a
     * UTC. La propiedad ausente toma la zona del despliegue.
     */
    private static ZoneId zonaHorariaDeLaClinica(Environment entorno) {
        String valor = entorno.getProperty(PROPIEDAD_ZONA_HORARIA);
        if (valor == null) {
            return ZoneId.systemDefault();
        }
        if (valor.isBlank()) {
            throw new IllegalStateException(MENSAJE_ZONA_HORARIA_INVALIDA);
        }
        try {
            return ZoneId.of(valor.trim());
        } catch (DateTimeException excepcion) {
            throw new IllegalStateException(
                    MENSAJE_ZONA_HORARIA_INVALIDA + " (valor recibido: " + valor + ")", excepcion);
        }
    }

    /**
     * Las cuatro reglas van en orden fijo, que es el que decide qué error ve el cliente cuando fallan varias:
     * la fecha primero porque no depende de nada, y el bloque antes del solapamiento porque de él sale la
     * duración que este necesita.
     */
    private short exigirAgendamientoPosible(Organizacion organizacion, Medico medico, Paciente paciente,
            Consultorio consultorio, OffsetDateTime fechaHora, UUID idExcluido) {
        exigirFechaFutura(fechaHora);
        var duracionMin = duracionDelBloqueQueContiene(medico.getId(), organizacion.getId(), fechaHora);
        exigirSinSolapamiento(medico.getId(), organizacion.getId(), fechaHora, duracionMin, idExcluido);
        exigirRecursosActivos(paciente, medico, consultorio);
        return duracionMin;
    }

    /** Semiabierto y obligatorio: un resultado vacío ocultaría que el cliente invirtió los extremos. */
    private static void exigirRangoDeLaAgenda(OffsetDateTime desde, OffsetDateTime hasta) {
        if (!desde.isBefore(hasta)) {
            throw RangoDeAgendaInvalidoException.porRangoInvertido(desde, hasta);
        }
    }

    /** El reloj del servidor es el árbitro y el borde también se rechaza: empezar ahora no da tiempo a atender. */
    private static void exigirFechaFutura(OffsetDateTime fechaHora) {
        if (!fechaHora.isAfter(OffsetDateTime.now())) {
            throw CitaEnElPasadoException.porNoSerFutura(fechaHora);
        }
    }

    /**
     * El instante se interpreta en la zona de la clínica —la de sus bloques— y el día se traduce a la
     * convención del esquema, {@code 0=Domingo … 6=Sábado}, sin duplicar la tabla de días.
     */
    private short duracionDelBloqueQueContiene(UUID medicoId, UUID organizacionId,
            OffsetDateTime fechaHora) {
        var enLaClinica = fechaHora.atZoneSameInstant(zonaHoraria);
        var diaDeLaSemana = (short) (enLaClinica.getDayOfWeek().getValue() % 7);
        var hora = enLaClinica.toLocalTime();
        var bloque = horarioMedicoRepository.listarPorMedico(medicoId, organizacionId).stream()
                .filter(candidato -> candidato.getDiaSemana() == diaDeLaSemana)
                .filter(candidato -> !hora.isBefore(candidato.getHoraInicio())
                        && hora.isBefore(candidato.getHoraFin()))
                .findFirst()
                .orElseThrow(() -> CitaFueraDeHorarioException.porNoCaerEnNingunBloque(fechaHora));
        return bloque.getDuracionConsulta();
    }

    /** Intervalo semiabierto —terminar justo al empezar la pedida no solapa— y las citas muertas no ocupan agenda. */
    private void exigirSinSolapamiento(UUID medicoId, UUID organizacionId, OffsetDateTime fechaHora,
            short duracionMin, UUID idExcluido) {
        var hasta = fechaHora.plusMinutes(duracionMin);
        if (citaRepository.contarCitasVivasSolapadas(medicoId, organizacionId, fechaHora, hasta,
                idExcluido) > 0) {
            throw SolapamientoDeCitasException.enElIntervalo(fechaHora, hasta);
        }
    }

    /** Es 409 y no 400: la petición está bien y choca la baja del recurso. Se nombran en el orden del alta. */
    private static void exigirRecursosActivos(Paciente paciente, Medico medico,
            Consultorio consultorio) {
        if (!paciente.isActivo()) {
            throw RecursoInactivoParaCitaException.porPacienteDadoDeBaja();
        }
        if (!medico.isActivo()) {
            throw RecursoInactivoParaCitaException.porMedicoDadoDeBaja();
        }
        if (!consultorio.isActivo()) {
            throw RecursoInactivoParaCitaException.porConsultorioDadoDeBaja();
        }
    }

    /** Una cita viva admite operaciones porque todavía puede ocurrir; las terminales y la reagendada, no. */
    private static boolean esViva(EstadoCita estado) {
        return estado == EstadoCita.SIN_CONFIRMAR || estado == EstadoCita.CONFIRMADA;
    }

    /**
     * Un rol sin categoría en el CHECK tiene que responder 403, no reventar como
     * {@code IllegalArgumentException} y llegar como 500. No hay categoría por omisión: la fila diría un
     * papel que nadie ejerció.
     */
    private static CanceladaPor categoriaDeCancelacion(String rol) {
        if (rol == null) {
            throw new AccessDeniedException(MENSAJE_ROL_SIN_CATEGORIA_DE_CANCELACION);
        }
        return switch (rol) {
            case "ADMIN" -> CanceladaPor.ADMIN;
            case "MEDICO" -> CanceladaPor.MEDICO;
            case "RECEPCIONISTA" -> CanceladaPor.RECEPCIONISTA;
            case "PACIENTE" -> CanceladaPor.PACIENTE;
            default -> throw new AccessDeniedException(MENSAJE_ROL_SIN_CATEGORIA_DE_CANCELACION);
        };
    }

    /** Un id de otra organización y uno inexistente dan el mismo 404; el acotamiento viaja en el {@code WHERE}. */
    private Cita buscarDelTenant(UUID id, UUID tenantId) {
        return citaRepository.buscarPorIdYOrganizacion(id, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Cita", id));
    }

    private Paciente pacienteDelTenant(UUID pacienteId, UUID tenantId) {
        return pacienteRepository.buscarPorIdYOrganizacion(pacienteId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Paciente", pacienteId));
    }

    private Medico medicoDelTenant(UUID medicoId, UUID tenantId) {
        return medicoRepository.buscarPorIdYOrganizacion(medicoId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Medico", medicoId));
    }

    private Consultorio consultorioDelTenant(UUID consultorioId, UUID tenantId) {
        return consultorioRepository.buscarPorIdYOrganizacion(consultorioId, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Consultorio", consultorioId));
    }
}
