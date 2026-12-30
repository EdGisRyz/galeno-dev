package com.intoglobe.clinicas.integracion.audit;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;

import com.intoglobe.clinicas.exception.ResourceNotFoundException;
import com.intoglobe.clinicas.exception.TransicionDeEstadoNoPermitidaException;
import com.intoglobe.clinicas.model.CanceladaPor;
import com.intoglobe.clinicas.model.Cita;
import com.intoglobe.clinicas.model.Consultorio;
import com.intoglobe.clinicas.model.EstadoCita;
import com.intoglobe.clinicas.model.HorarioMedico;
import com.intoglobe.clinicas.model.Medico;
import com.intoglobe.clinicas.model.Organizacion;
import com.intoglobe.clinicas.model.Paciente;
import com.intoglobe.clinicas.model.PlanTipo;
import com.intoglobe.clinicas.repository.CitaRepository;
import com.intoglobe.clinicas.repository.ConsultorioRepository;
import com.intoglobe.clinicas.repository.HorarioMedicoRepository;
import com.intoglobe.clinicas.repository.MedicoRepository;
import com.intoglobe.clinicas.repository.OrganizacionRepository;
import com.intoglobe.clinicas.repository.PacienteRepository;
import com.intoglobe.clinicas.repository.UsuarioRepository;
import com.intoglobe.clinicas.security.AuthenticatedUser;
import com.intoglobe.clinicas.security.MedicoDelActor;
import com.intoglobe.clinicas.service.CitaService;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

/**
 * Auditoría de las seis operaciones del ciclo de la cita (ADR-014).
 *
 * <p>Es lo que hace verdadera la decisión de que la fila de {@code cita} guarde solo la categoría de quien
 * cancela: el usuario concreto, el tenant y el instante quedan aquí. Por eso las pruebas afirman sobre el
 * evento y, en el caso de contenido, sobre la línea que el logger escribió de verdad.</p>
 */
@ExtendWith(MockitoExtension.class)
class AuditoriaDeCitasTest {

    private static final UUID USUARIO_ID = UUID.fromString("9f0d2c4a-1b2e-4c7d-9a11-5b7f3e2d1a01");
    private static final UUID ORGANIZACION_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID OTRA_ORGANIZACION_ID =
            UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID CITA_ID = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final UUID CITA_NUEVA_ID = UUID.fromString("4a4a4a4a-4a4a-4a4a-8a4a-4a4a4a4a4a4a");
    private static final UUID PACIENTE_ID = UUID.fromString("55555555-5555-4555-8555-555555555555");
    private static final UUID MEDICO_ID = UUID.fromString("66666666-6666-4666-8666-666666666666");
    private static final UUID CONSULTORIO_ID = UUID.fromString("77777777-7777-4777-8777-777777777777");
    private static final UUID CONSULTORIO_NUEVO_ID =
            UUID.fromString("88888888-8888-4888-8888-888888888888");

    /** Lo que el evento no puede llevar nunca: se afirma ausente sobre la línea registrada. */
    private static final String NOMBRE_DEL_PACIENTE = "María López Ramírez";
    private static final String MOTIVO_CLINICO = "Dolor lumbar de tres semanas";
    private static final String MOTIVO_CANCELACION = "La paciente reprogramó por viaje";

    private static final String ZONA_DE_LA_CLINICA = "America/Mexico_City";

    /** La misma zona, ya resuelta: es la que ancla las fechas de estas pruebas. */
    private static final ZoneId ZONA_DE_LA_CLINICA_ID = ZoneId.of(ZONA_DE_LA_CLINICA);

    private static final LocalTime APERTURA = LocalTime.of(9, 0);
    private static final LocalTime CIERRE = LocalTime.of(13, 0);
    private static final short DURACION_DEL_BLOQUE = 45;

    /**
     * Instante futuro derivado del reloj —una fecha fija caducaría con el tiempo— pero anclado a la zona de
     * la clínica, que es la misma que se declara en el entorno simulado: son las 10:00 <em>de la clínica</em>,
     * dentro del bloque 09:00–13:00. Expresado como 10:00Z, en un runner en UTC el instante sería 04:00 en
     * la clínica y no caería en ningún bloque: el caso dejaba de ser significativo según la máquina.
     */
    private static final OffsetDateTime FUTURA = LocalDate.now(ZONA_DE_LA_CLINICA_ID).plusDays(7)
            .atTime(10, 0).atZone(ZONA_DE_LA_CLINICA_ID).toOffsetDateTime();

    /** Día de la convención del esquema, {@code 0=Domingo … 6=Sábado}, del día local de la clínica. */
    private static final short DIA = (short) (FUTURA.toLocalDate().getDayOfWeek().getValue() % 7);

    @Mock
    private CitaRepository citaRepository;

    @Mock
    private OrganizacionRepository organizacionRepository;

    @Mock
    private PacienteRepository pacienteRepository;

    @Mock
    private MedicoRepository medicoRepository;

    @Mock
    private ConsultorioRepository consultorioRepository;

    @Mock
    private HorarioMedicoRepository horarioMedicoRepository;

    @Mock
    private UsuarioRepository usuarioRepository;

    /** El mismo reloj que el contenedor arma con la zona de la clínica: aquí no se congela. */
    private final Clock relojDeLaClinica = Clock.system(ZONA_DE_LA_CLINICA_ID);

    private RegistroDeAuditoriaDePrueba auditoria;

    private CitaService citaService;

    @BeforeEach
    void prepararServicio() {
        auditoria = new RegistroDeAuditoriaDePrueba();
        citaService = servicioCon(auditoria);
    }

    // ------------------------------------------------------------------
    // Un evento por operación concedida, con su acción, su actor y su cita
    // ------------------------------------------------------------------

    @Test
    @DisplayName("el alta emite un único evento con la acción, el actor del token y el id de la cita creada")
    void elAltaEmiteUnEventoConLaAccionElActorYLaCita() {
        var escenario = escenario(EstadoCita.SIN_CONFIRMAR);
        alojarElAlta(escenario);

        citaService.crear(ORGANIZACION_ID, actor("ADMIN"), PACIENTE_ID, MEDICO_ID, CONSULTORIO_ID,
                FUTURA, MOTIVO_CLINICO);

        assertThat(auditoria.eventos()).hasSize(1);
        var evento = auditoria.eventos().getFirst();
        assertThat(evento.accion()).isEqualTo(AccionAuditada.ALTA_DE_CITA);
        assertThat(evento.recurso()).isEqualTo(RecursoAuditado.CITA);
        assertThat(evento.actor())
                .as("el actor es el usuario del token, no el paciente ni el médico")
                .isEqualTo(new ActorDeLaPeticion(USUARIO_ID, ORGANIZACION_ID));
        assertThat(evento.objeto()).isEqualTo(new ObjetoAuditado.RegistroUnico(CITA_NUEVA_ID));
        assertThat(evento.momento()).isNotNull();
    }

    @Test
    @DisplayName("el cambio de estado emite un único evento con su acción y la cita actualizada")
    void elCambioDeEstadoEmiteUnEventoConSuAccion() {
        var escenario = escenario(EstadoCita.SIN_CONFIRMAR);
        alojarLaCita(escenario);
        alojarElGuardadoDeLaOriginal();

        citaService.cambiarEstado(CITA_ID, actor("ADMIN"), EstadoCita.CONFIRMADA);

        assertThat(auditoria.eventos()).hasSize(1);
        var evento = auditoria.eventos().getFirst();
        assertThat(evento.accion()).isEqualTo(AccionAuditada.CAMBIO_DE_ESTADO_DE_CITA);
        assertThat(evento.recurso()).isEqualTo(RecursoAuditado.CITA);
        assertThat(evento.actor().usuarioId()).isEqualTo(USUARIO_ID);
        assertThat(evento.actor().organizacionId()).isEqualTo(ORGANIZACION_ID);
        assertThat(evento.objeto()).isEqualTo(new ObjetoAuditado.RegistroUnico(CITA_ID));
    }

    @Test
    @DisplayName("la cancelación emite un único evento con su acción: el quién queda aquí y no en la fila")
    void laCancelacionEmiteUnEventoConSuAccion() {
        var escenario = escenario(EstadoCita.CONFIRMADA);
        alojarLaCita(escenario);
        alojarElGuardadoDeLaOriginal();

        citaService.cancelar(CITA_ID, actor("RECEPCIONISTA"), MOTIVO_CANCELACION);

        assertThat(auditoria.eventos()).hasSize(1);
        var evento = auditoria.eventos().getFirst();
        assertThat(evento.accion()).isEqualTo(AccionAuditada.CANCELACION_DE_CITA);
        assertThat(evento.recurso()).isEqualTo(RecursoAuditado.CITA);
        assertThat(evento.actor())
                .as("la fila guarda la categoría; el usuario concreto solo existe en la bitácora")
                .isEqualTo(new ActorDeLaPeticion(USUARIO_ID, ORGANIZACION_ID));
        assertThat(evento.objeto()).isEqualTo(new ObjetoAuditado.RegistroUnico(CITA_ID));
    }

    @Test
    @DisplayName("la reprogramación emite un único evento, por la cita nueva, y no otro por la reemplazada")
    void laReprogramacionEmiteUnEventoPorLaCitaNueva() {
        var escenario = escenario(EstadoCita.CONFIRMADA);
        alojarLaCita(escenario);
        var nuevoConsultorio = consultorio(escenario.organizacion(), CONSULTORIO_NUEVO_ID);
        when(consultorioRepository.buscarPorIdYOrganizacion(CONSULTORIO_NUEVO_ID, ORGANIZACION_ID))
                .thenReturn(Optional.of(nuevoConsultorio));
        alojarElHorario(escenario);
        alojarAgendaLibre();
        alojarElGuardadoDeLaOriginal();
        when(citaRepository.saveAndFlush(any(Cita.class)))
                .thenAnswer(invocacion -> persistidaCon(invocacion.getArgument(0), CITA_NUEVA_ID));

        var nueva = citaService.reprogramar(CITA_ID, actor("ADMIN"), FUTURA.plusHours(2),
                CONSULTORIO_NUEVO_ID);

        assertThat(auditoria.eventos()).hasSize(1);
        var evento = auditoria.eventos().getFirst();
        assertThat(evento.accion()).isEqualTo(AccionAuditada.REPROGRAMACION_DE_CITA);
        assertThat(evento.recurso()).isEqualTo(RecursoAuditado.CITA);
        assertThat(evento.actor()).isEqualTo(new ActorDeLaPeticion(USUARIO_ID, ORGANIZACION_ID));
        assertThat(evento.objeto())
                .as("la bitácora dice qué cita sustituyó a cuál sin tener que abrir la tabla")
                .isEqualTo(new ObjetoAuditado.Reemplazo(CITA_NUEVA_ID, CITA_ID))
                .isNotInstanceOf(ObjetoAuditado.RegistroUnico.class);
        assertThat(nueva.citaOrigenId()).isEqualTo(CITA_ID);
    }

    @Test
    @DisplayName("la consulta por id emite un único evento con la cita leída")
    void laConsultaPorIdEmiteUnEventoConLaCita() {
        var escenario = escenario(EstadoCita.CONFIRMADA);
        alojarLaCita(escenario);

        citaService.buscarPorId(CITA_ID, actor("ADMIN"));

        assertThat(auditoria.eventos()).hasSize(1);
        var evento = auditoria.eventos().getFirst();
        assertThat(evento.accion()).isEqualTo(AccionAuditada.CONSULTA_DE_CITA);
        assertThat(evento.recurso()).isEqualTo(RecursoAuditado.CITA);
        assertThat(evento.actor()).isEqualTo(new ActorDeLaPeticion(USUARIO_ID, ORGANIZACION_ID));
        assertThat(evento.objeto()).isEqualTo(new ObjetoAuditado.RegistroUnico(CITA_ID));
    }

    @Test
    @DisplayName("el listado de la agenda se audita por el número de citas expuestas, nunca por sus ids")
    void elListadoDeLaAgendaEmiteElConteo() {
        var escenario = escenario(EstadoCita.CONFIRMADA);
        when(medicoRepository.buscarPorIdYOrganizacion(MEDICO_ID, ORGANIZACION_ID))
                .thenReturn(Optional.of(escenario.medico()));
        when(citaRepository.listarPorMedicoYRango(MEDICO_ID, ORGANIZACION_ID, FUTURA,
                FUTURA.plusDays(1))).thenReturn(List.of(escenario.cita(), escenario.cita()));

        citaService.listarPorMedicoYRango(MEDICO_ID, actor("ADMIN"), FUTURA, FUTURA.plusDays(1));

        assertThat(auditoria.eventos()).hasSize(1);
        var evento = auditoria.eventos().getFirst();
        assertThat(evento.accion()).isEqualTo(AccionAuditada.LISTADO_DE_CITAS);
        assertThat(evento.recurso()).isEqualTo(RecursoAuditado.CITA);
        assertThat(evento.actor()).isEqualTo(new ActorDeLaPeticion(USUARIO_ID, ORGANIZACION_ID));
        assertThat(evento.objeto())
                .as("un listado se audita por su tamaño y no por los identificadores de todo un día de agenda")
                .isEqualTo(new ObjetoAuditado.ConjuntoDeRegistros(2))
                .isNotInstanceOf(ObjetoAuditado.RegistroUnico.class);
    }

    // ------------------------------------------------------------------
    // Un rechazo no es una operación concedida
    // ------------------------------------------------------------------

    @Test
    @DisplayName("una transición fuera de la matriz no emite evento")
    void laTransicionRechazadaNoEmiteEvento() {
        var escenario = escenario(EstadoCita.SIN_CONFIRMAR);
        alojarLaCita(escenario);

        assertThatThrownBy(() -> citaService.cambiarEstado(CITA_ID, actor("ADMIN"),
                EstadoCita.ATENDIDA))
                .isInstanceOf(TransicionDeEstadoNoPermitidaException.class);

        assertThat(auditoria.eventos())
                .as("la auditoría registra operaciones concedidas: un 409 no lo es")
                .isEmpty();
    }

    @Test
    @DisplayName("la cancelación de una cita terminal no emite evento")
    void laCancelacionRechazadaNoEmiteEvento() {
        var escenario = escenario(EstadoCita.REAGENDADA);
        alojarLaCita(escenario);

        assertThatThrownBy(() -> citaService.cancelar(CITA_ID, actor("ADMIN"), MOTIVO_CANCELACION))
                .isInstanceOf(TransicionDeEstadoNoPermitidaException.class);

        assertThat(auditoria.eventos()).isEmpty();
    }

    @Test
    @DisplayName("una consulta de una cita ajena responde 404 y no emite evento")
    void laConsultaDeUnaCitaAjenaNoEmiteEvento() {
        when(citaRepository.buscarPorIdYOrganizacion(CITA_ID, ORGANIZACION_ID))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> citaService.buscarPorId(CITA_ID, actor("ADMIN")))
                .isInstanceOf(ResourceNotFoundException.class);

        assertThat(auditoria.eventos()).isEmpty();
    }

    @Test
    @DisplayName("una cita de otra organización responde 404 y no emite evento")
    void laCitaDeOtraOrganizacionNoEmiteEvento() {
        when(citaRepository.buscarPorIdYOrganizacion(CITA_ID, ORGANIZACION_ID))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> citaService.cancelar(CITA_ID, actor("ADMIN"), MOTIVO_CANCELACION))
                .isInstanceOf(ResourceNotFoundException.class);

        assertThat(auditoria.eventos())
                .as("un 404 puede ser un id inexistente: no afirma haber operado sobre nada")
                .isEmpty();
    }

    @Test
    @DisplayName("una organización del path ajena responde 403 y no emite evento")
    void laOrganizacionDelPathAjenaNoEmiteEvento() {
        assertThatThrownBy(() -> citaService.crear(OTRA_ORGANIZACION_ID, actor("ADMIN"), PACIENTE_ID,
                MEDICO_ID, CONSULTORIO_ID, FUTURA, MOTIVO_CLINICO))
                .isInstanceOf(AccessDeniedException.class);

        assertThat(auditoria.eventos()).isEmpty();
    }

    // ------------------------------------------------------------------
    // Fire-and-forget
    // ------------------------------------------------------------------

    @Test
    @DisplayName("si el registrador lanza, la cancelación responde igual y deja un aviso en el log")
    void elRegistradorQueFallaNoImpideLaCancelacionYDejaUnAviso() {
        var escenario = escenario(EstadoCita.CONFIRMADA);
        alojarLaCita(escenario);
        alojarElGuardadoDeLaOriginal();
        var servicioConAuditoriaCaida = servicioCon(evento -> {
            throw new IllegalStateException("el servicio de auditoría no responde");
        });
        var appender = capturarLogger(EmisorDeAuditoria.class.getName());

        try {
            var cancelada = servicioConAuditoriaCaida.cancelar(CITA_ID, actor("ADMIN"),
                    MOTIVO_CANCELACION);

            assertThat(cancelada.estado())
                    .as("la cita ya está cancelada: la auditoría no puede deshacerlo ni ocultarlo")
                    .isEqualTo(EstadoCita.CANCELADA);
            assertThat(escenario.cita().getEstado()).isEqualTo(EstadoCita.CANCELADA);

            var avisos = appender.list.stream()
                    .filter(evento -> evento.getLevel() == Level.WARN)
                    .toList();
            assertThat(avisos).hasSize(1);
            assertThat(avisos.getFirst().getFormattedMessage())
                    .contains("auditoría")
                    .contains(AccionAuditada.CANCELACION_DE_CITA.name())
                    .contains(RecursoAuditado.CITA.name())
                    .contains("IllegalStateException")
                    .contains("el servicio de auditoría no responde");
            assertThat(avisos.getFirst().getThrowableProxy())
                    .as("sin traza: el mensaje de un cliente HTTP futuro podría arrastrar parte del cuerpo")
                    .isNull();
        } finally {
            liberarLogger(EmisorDeAuditoria.class.getName(), appender);
        }
    }

    // ------------------------------------------------------------------
    // Ni un dato del paciente ni del cuerpo en lo registrado
    // ------------------------------------------------------------------

    @Test
    @DisplayName("la línea registrada lleva acción, actor, tenant e id de la cita, y ningún dato del paciente")
    void elEventoRegistradoNoContieneDatosDelPacienteNiMotivos() {
        var escenario = escenario(EstadoCita.CONFIRMADA);
        alojarLaCita(escenario);
        alojarElGuardadoDeLaOriginal();
        var servicioConRegistroReal = servicioCon(new AuditoriaLocal());
        var appender = capturarLogger(AuditoriaLocal.NOMBRE_DEL_LOGGER);

        try {
            servicioConRegistroReal.cancelar(CITA_ID, actor("RECEPCIONISTA"), MOTIVO_CANCELACION);

            assertThat(appender.list).hasSize(1);
            var registrado = appender.list.getFirst().getFormattedMessage();
            assertThat(registrado)
                    .contains(AccionAuditada.CANCELACION_DE_CITA.name())
                    .contains(RecursoAuditado.CITA.name())
                    .contains(USUARIO_ID.toString())
                    .contains(ORGANIZACION_ID.toString())
                    .contains(CITA_ID.toString())
                    .doesNotContain(NOMBRE_DEL_PACIENTE)
                    .doesNotContain(MOTIVO_CLINICO)
                    .doesNotContain(MOTIVO_CANCELACION);
        } finally {
            liberarLogger(AuditoriaLocal.NOMBRE_DEL_LOGGER, appender);
        }
    }

    @Test
    @DisplayName("la línea de la reprogramación lleva la cita nueva y la reemplazada, y ningún dato del paciente")
    void elTextoDeLaReprogramacionLlevaLaCitaNuevaYLaReemplazada() {
        var escenario = escenario(EstadoCita.CONFIRMADA);
        alojarLaCita(escenario);
        var nuevoConsultorio = consultorio(escenario.organizacion(), CONSULTORIO_NUEVO_ID);
        when(consultorioRepository.buscarPorIdYOrganizacion(CONSULTORIO_NUEVO_ID, ORGANIZACION_ID))
                .thenReturn(Optional.of(nuevoConsultorio));
        alojarElHorario(escenario);
        alojarAgendaLibre();
        alojarElGuardadoDeLaOriginal();
        when(citaRepository.saveAndFlush(any(Cita.class)))
                .thenAnswer(invocacion -> persistidaCon(invocacion.getArgument(0), CITA_NUEVA_ID));
        var servicioConRegistroReal = servicioCon(new AuditoriaLocal());
        var appender = capturarLogger(AuditoriaLocal.NOMBRE_DEL_LOGGER);

        try {
            servicioConRegistroReal.reprogramar(CITA_ID, actor("ADMIN"), FUTURA.plusHours(2),
                    CONSULTORIO_NUEVO_ID);

            assertThat(appender.list).hasSize(1);
            var registrado = appender.list.getFirst().getFormattedMessage();
            assertThat(registrado)
                    .contains(AccionAuditada.REPROGRAMACION_DE_CITA.name())
                    .contains(RecursoAuditado.CITA.name())
                    .contains("registro=" + CITA_NUEVA_ID + " reemplaza=" + CITA_ID)
                    .doesNotContain(NOMBRE_DEL_PACIENTE)
                    .doesNotContain(MOTIVO_CLINICO)
                    .doesNotContain(MOTIVO_CANCELACION);
        } finally {
            liberarLogger(AuditoriaLocal.NOMBRE_DEL_LOGGER, appender);
        }
    }

    // ------------------------------------------------------------------
    // Ayudas
    // ------------------------------------------------------------------

    private record Escenario(Organizacion organizacion, Paciente paciente, Medico medico,
            Consultorio consultorio, Cita cita) {
    }

    /**
     * Construye el servicio con el emisor de verdad sobre el registro indicado: la prueba sustituye el
     * destino, no el emisor, que es lo que la aplicación cablea como bean.
     */
    private CitaService servicioCon(RegistroDeAuditoria registro) {
        return new CitaService(citaRepository, organizacionRepository, pacienteRepository,
                medicoRepository, consultorioRepository, horarioMedicoRepository,
                new MedicoDelActor(usuarioRepository), new EmisorDeAuditoria(registro),
                relojDeLaClinica);
    }

    private static AuthenticatedUser actor(String rol) {
        return new AuthenticatedUser(USUARIO_ID, "operador@dev-auth.local", rol, ORGANIZACION_ID, null);
    }

    private Escenario escenario(EstadoCita estado) {
        var organizacion = organizacion();
        var paciente = paciente(organizacion);
        var consultorio = consultorio(organizacion, CONSULTORIO_ID);
        var medico = medico(organizacion, consultorio);
        return new Escenario(organizacion, paciente, medico, consultorio,
                citaEn(estado, organizacion, paciente, medico, consultorio));
    }

    private void alojarElAlta(Escenario escenario) {
        when(organizacionRepository.findById(ORGANIZACION_ID))
                .thenReturn(Optional.of(escenario.organizacion()));
        when(pacienteRepository.buscarPorIdYOrganizacion(PACIENTE_ID, ORGANIZACION_ID))
                .thenReturn(Optional.of(escenario.paciente()));
        when(medicoRepository.buscarPorIdYOrganizacion(MEDICO_ID, ORGANIZACION_ID))
                .thenReturn(Optional.of(escenario.medico()));
        when(consultorioRepository.buscarPorIdYOrganizacion(CONSULTORIO_ID, ORGANIZACION_ID))
                .thenReturn(Optional.of(escenario.consultorio()));
        alojarElHorario(escenario);
        alojarAgendaLibre();
        when(citaRepository.saveAndFlush(any(Cita.class)))
                .thenAnswer(invocacion -> persistidaCon(invocacion.getArgument(0), CITA_NUEVA_ID));
    }

    private void alojarLaCita(Escenario escenario) {
        when(citaRepository.buscarPorIdYOrganizacion(CITA_ID, ORGANIZACION_ID))
                .thenReturn(Optional.of(escenario.cita()));
    }

    private void alojarElHorario(Escenario escenario) {
        var medicoId = escenario.medico().getId();
        var bloque = new HorarioMedico(escenario.medico(), DIA, APERTURA, CIERRE, DURACION_DEL_BLOQUE);
        when(horarioMedicoRepository.listarPorMedico(medicoId, ORGANIZACION_ID))
                .thenReturn(List.of(bloque));
    }

    private void alojarAgendaLibre() {
        when(citaRepository.contarCitasVivasSolapadas(any(), any(), any(), any(), any()))
                .thenReturn(0L);
    }

    private void alojarElGuardadoDeLaOriginal() {
        when(citaRepository.save(any(Cita.class))).thenAnswer(invocacion -> invocacion.getArgument(0));
    }

    /**
     * Simula la identidad que asigna Hibernate al persistir: las entidades no exponen setters y poblar por
     * reflexión está prohibido en este módulo.
     */
    private static Cita persistidaCon(Cita cita, UUID id) {
        var espia = spy(cita);
        doReturn(id).when(espia).getId();
        return espia;
    }

    private static Organizacion organizacion() {
        var espia = spy(new Organizacion("Clínica de pruebas", PlanTipo.SOLO, null));
        lenient().doReturn(ORGANIZACION_ID).when(espia).getId();
        return espia;
    }

    private static Paciente paciente(Organizacion organizacion) {
        var espia = spy(new Paciente(organizacion, NOMBRE_DEL_PACIENTE, "+52 55 5555 4321", null, null,
                "maria.lopez@example.com", "Alergia a la penicilina"));
        lenient().doReturn(PACIENTE_ID).when(espia).getId();
        return espia;
    }

    private static Consultorio consultorio(Organizacion organizacion, UUID id) {
        var espia = spy(new Consultorio(organizacion, "Consultorio de pruebas", null, null));
        lenient().doReturn(id).when(espia).getId();
        return espia;
    }

    private static Medico medico(Organizacion organizacion, Consultorio consultorio) {
        var espia = spy(new Medico(organizacion, consultorio, "Dra. de pruebas", null, null, null,
                new BigDecimal("600.00")));
        lenient().doReturn(MEDICO_ID).when(espia).getId();
        return espia;
    }

    private static Cita citaEn(EstadoCita estado, Organizacion organizacion, Paciente paciente,
            Medico medico, Consultorio consultorio) {
        var cita = new Cita(organizacion, paciente, medico, consultorio, FUTURA, DURACION_DEL_BLOQUE,
                MOTIVO_CLINICO);
        switch (estado) {
            case SIN_CONFIRMAR -> {
                // La columna ya nace en este estado: no hay operación que aplicar.
            }
            case CONFIRMADA -> cita.confirmar();
            case ATENDIDA -> cita.marcarAtendida();
            case NO_ASISTIO -> cita.marcarNoAsistio();
            case CANCELADA -> cita.cancelar(MOTIVO_CANCELACION, FUTURA.minusDays(1), CanceladaPor.ADMIN);
            case REAGENDADA -> cita.marcarReagendada();
        }
        var espia = spy(cita);
        lenient().doReturn(CITA_ID).when(espia).getId();
        return espia;
    }

    private static final class RegistroDeAuditoriaDePrueba implements RegistroDeAuditoria {

        private final List<EventoDeAuditoria> eventos = new ArrayList<>();

        @Override
        public void registrar(EventoDeAuditoria evento) {
            eventos.add(evento);
        }

        List<EventoDeAuditoria> eventos() {
            return List.copyOf(eventos);
        }
    }

    private static ListAppender<ILoggingEvent> capturarLogger(String nombreDelLogger) {
        var logger = (ch.qos.logback.classic.Logger) LoggerFactory.getLogger(nombreDelLogger);
        var appender = new ListAppender<ILoggingEvent>();
        appender.start();
        logger.addAppender(appender);
        return appender;
    }

    private static void liberarLogger(String nombreDelLogger, ListAppender<ILoggingEvent> appender) {
        ((ch.qos.logback.classic.Logger) LoggerFactory.getLogger(nombreDelLogger))
                .detachAppender(appender);
        appender.stop();
    }
}
