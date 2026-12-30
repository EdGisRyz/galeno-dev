package com.intoglobe.clinicas.integracion.audit;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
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

import com.intoglobe.clinicas.dto.request.CorreccionNotaRequest;
import com.intoglobe.clinicas.dto.request.NotaConsultaRequest;
import com.intoglobe.clinicas.exception.CitaNoAtendidaException;
import com.intoglobe.clinicas.exception.NotaCerradaException;
import com.intoglobe.clinicas.exception.RangoDeHistorialInvalidoException;
import com.intoglobe.clinicas.exception.ResourceNotFoundException;
import com.intoglobe.clinicas.model.Cita;
import com.intoglobe.clinicas.model.Consultorio;
import com.intoglobe.clinicas.model.Medico;
import com.intoglobe.clinicas.model.NotaConsulta;
import com.intoglobe.clinicas.model.Organizacion;
import com.intoglobe.clinicas.model.Paciente;
import com.intoglobe.clinicas.model.PlanTipo;
import com.intoglobe.clinicas.model.RolUsuario;
import com.intoglobe.clinicas.model.Usuario;
import com.intoglobe.clinicas.repository.Cie10CodigoRepository;
import com.intoglobe.clinicas.repository.CitaRepository;
import com.intoglobe.clinicas.repository.NotaConsultaRepository;
import com.intoglobe.clinicas.repository.PacienteRepository;
import com.intoglobe.clinicas.repository.UsuarioRepository;
import com.intoglobe.clinicas.security.AuthenticatedUser;
import com.intoglobe.clinicas.security.MedicoDelActor;
import com.intoglobe.clinicas.service.NotaConsultaService;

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
 * Auditoría de las siete operaciones del expediente (ADR-014).
 *
 * <p>Las reglas del expediente se prueban en {@code NotaConsultaServiceTest}; aquí el objeto de la prueba
 * es el evento: qué acción lleva, a quién atribuye el acceso, sobre qué registro y —en el listado por
 * paciente— con qué tamaño. Los repositorios siguen simulados y el puerto se sustituye por un registrador
 * que guarda los eventos, salvo en la prueba que necesita el registrador real para afirmar sobre el texto
 * escrito, que es la única forma de demostrar que el contenido de la nota no viaja en el evento.</p>
 */
@ExtendWith(MockitoExtension.class)
class AuditoriaDeExpedienteTest {

    private static final UUID USUARIO_ID = UUID.fromString("9f0d2c4a-1b2e-4c7d-9a11-5b7f3e2d1a01");
    private static final UUID ORGANIZACION_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID PACIENTE_ID = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID CITA_ID = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final UUID MEDICO_ID = UUID.fromString("66666666-6666-4666-8666-666666666666");
    private static final UUID NOTA_ID = UUID.fromString("88888888-8888-4888-8888-888888888888");
    private static final UUID CORRECCION_ID =
            UUID.fromString("99999999-9999-4999-8999-999999999999");

    /** Clave de la fila de la cuenta que firma: el {@code sub} del token no es su id. */
    private static final UUID CUENTA_ID = UUID.fromString("55555555-5555-4555-8555-555555555555");

    /** Lo que el evento no puede llevar nunca: se afirma ausente sobre la línea registrada. */
    private static final String NOMBRE_DEL_PACIENTE = "María López Ramírez";
    private static final String CONTENIDO = "Paciente con dolor lumbar de dos semanas";
    private static final String CONTENIDO_NUEVO = "Paciente con dolor lumbar de un mes";
    private static final String CORRECCION = "Se corrige la evolución: el dolor inició hace un mes";
    private static final String DIAGNOSTICO = "Lumbalgia mecánica";
    private static final String TRATAMIENTO = "Naproxeno 250 mg vía oral cada 12 horas por 5 días";

    private static final OffsetDateTime FECHA_DE_LA_CITA =
            OffsetDateTime.of(2027, 3, 1, 9, 0, 0, 0, ZoneOffset.UTC);
    private static final OffsetDateTime CIERRE =
            OffsetDateTime.of(2027, 3, 1, 18, 0, 0, 0, ZoneOffset.UTC);

    private static final short DURACION_MIN = 30;
    private static final String MOTIVO = "Cita de control";
    private static final String ROL_MEDICO = "MEDICO";

    @Mock
    private NotaConsultaRepository notaConsultaRepository;

    @Mock
    private CitaRepository citaRepository;

    @Mock
    private PacienteRepository pacienteRepository;

    @Mock
    private UsuarioRepository usuarioRepository;

    @Mock
    private Cie10CodigoRepository cie10CodigoRepository;

    private RegistroDeAuditoriaDePrueba auditoria;

    private NotaConsultaService notaConsultaService;

    @BeforeEach
    void prepararServicio() {
        auditoria = new RegistroDeAuditoriaDePrueba();
        notaConsultaService = servicioCon(auditoria);
    }

    // ------------------------------------------------------------------
    // Un evento por operación concedida, con su acción, su actor y su objeto
    // ------------------------------------------------------------------

    @Test
    @DisplayName("el alta emite un único evento con la acción, el actor del token y el id de la nota creada")
    void elAltaEmiteUnEventoConLaAccionElActorYLaNota() {
        var escenario = escenario();
        alojarLaCita(escenario, true);
        alojarElVinculoDelMedico();
        alojarLaCuentaDelToken(escenario.cuentaDelToken());
        alojarElAlta(NOTA_ID);

        notaConsultaService.crear(CITA_ID, actor(), request(CONTENIDO));

        assertThat(auditoria.eventos()).hasSize(1);
        var evento = auditoria.eventos().getFirst();
        assertThat(evento.accion()).isEqualTo(AccionAuditada.ALTA_DE_NOTA_DE_CONSULTA);
        assertThat(evento.recurso()).isEqualTo(RecursoAuditado.NOTA_DE_CONSULTA);
        assertThat(evento.actor())
                .as("el actor es el usuario del token, no el paciente ni la cuenta que firma")
                .isEqualTo(new ActorDeLaPeticion(USUARIO_ID, ORGANIZACION_ID));
        assertThat(evento.objeto()).isEqualTo(new ObjetoAuditado.RegistroUnico(NOTA_ID));
        assertThat(evento.momento()).isNotNull();
    }

    @Test
    @DisplayName("la edición del borrador emite un único evento con la nota editada")
    void laEdicionEmiteUnEventoConLaNota() {
        var escenario = escenario();
        var borrador = nota(NOTA_ID, escenario, CONTENIDO);
        alojarLaNota(borrador);
        alojarElVinculoDelMedico();
        alojarLaEdicion();

        notaConsultaService.actualizar(NOTA_ID, actor(),
                request(CONTENIDO_NUEVO));

        assertThat(auditoria.eventos()).hasSize(1);
        var evento = auditoria.eventos().getFirst();
        assertThat(evento.accion()).isEqualTo(AccionAuditada.EDICION_DE_NOTA_DE_CONSULTA);
        assertThat(evento.recurso()).isEqualTo(RecursoAuditado.NOTA_DE_CONSULTA);
        assertThat(evento.actor()).isEqualTo(new ActorDeLaPeticion(USUARIO_ID, ORGANIZACION_ID));
        assertThat(evento.objeto()).isEqualTo(new ObjetoAuditado.RegistroUnico(NOTA_ID));
    }

    @Test
    @DisplayName("el cierre emite un evento con la nota que se selló")
    void elCierreEmiteUnEventoConLaNota() {
        var escenario = escenario();
        var borrador = nota(NOTA_ID, escenario, CONTENIDO);
        alojarLaNota(borrador);
        alojarElVinculoDelMedico();
        alojarLaEdicion();

        notaConsultaService.cerrar(NOTA_ID, actor());

        assertThat(auditoria.eventos()).hasSize(1);
        var evento = auditoria.eventos().getFirst();
        assertThat(evento.accion()).isEqualTo(AccionAuditada.CIERRE_DE_NOTA_DE_CONSULTA);
        assertThat(evento.recurso()).isEqualTo(RecursoAuditado.NOTA_DE_CONSULTA);
        assertThat(evento.actor()).isEqualTo(new ActorDeLaPeticion(USUARIO_ID, ORGANIZACION_ID));
        assertThat(evento.objeto()).isEqualTo(new ObjetoAuditado.RegistroUnico(NOTA_ID));
    }

    @Test
    @DisplayName("cerrar dos veces deja un solo evento: la segunda llamada no cambia nada")
    void elCierreIdempotenteEmiteUnaSolaVez() {
        var escenario = escenario();
        var borrador = nota(NOTA_ID, escenario, CONTENIDO);
        alojarLaNota(borrador);
        alojarElVinculoDelMedico();
        alojarLaEdicion();

        var primeraVez = notaConsultaService.cerrar(NOTA_ID, actor());
        var segundaVez = notaConsultaService.cerrar(NOTA_ID, actor());

        assertThat(segundaVez.cerradaEn()).isEqualTo(primeraVez.cerradaEn());
        assertThat(auditoria.eventos())
                .as("un evento por cierre efectivo: el reintento idempotente no accedió de nuevo")
                .hasSize(1)
                .first()
                .extracting(EventoDeAuditoria::accion)
                .isEqualTo(AccionAuditada.CIERRE_DE_NOTA_DE_CONSULTA);
    }

    @Test
    @DisplayName("la corrección emite un evento por la nota nueva, no por la original")
    void laCorreccionEmiteUnEventoPorLaNotaNueva() {
        var escenario = escenario();
        var original = notaCerrada(NOTA_ID, escenario, CONTENIDO);
        alojarLaNota(original);
        alojarElVinculoDelMedico();
        alojarLaCuentaDelToken(escenario.cuentaDelToken());
        alojarElAlta(CORRECCION_ID);

        notaConsultaService.corregir(NOTA_ID, actor(), new CorreccionNotaRequest(CORRECCION));

        assertThat(auditoria.eventos()).hasSize(1);
        var evento = auditoria.eventos().getFirst();
        assertThat(evento.accion()).isEqualTo(AccionAuditada.CORRECCION_DE_NOTA_DE_CONSULTA);
        assertThat(evento.recurso()).isEqualTo(RecursoAuditado.NOTA_DE_CONSULTA);
        assertThat(evento.actor()).isEqualTo(new ActorDeLaPeticion(USUARIO_ID, ORGANIZACION_ID));
        assertThat(evento.objeto())
                .as("lo que se auditó es la fila que quedó viva, no la que se corrigió")
                .isEqualTo(new ObjetoAuditado.RegistroUnico(CORRECCION_ID))
                .isNotEqualTo(new ObjetoAuditado.RegistroUnico(NOTA_ID));
    }

    @Test
    @DisplayName("la consulta por id emite un evento sobre la nota leída")
    void laConsultaPorIdEmiteUnEventoConLaNota() {
        var escenario = escenario();
        alojarLaNota(nota(NOTA_ID, escenario, CONTENIDO));

        notaConsultaService.buscarPorId(NOTA_ID, actor());

        assertThat(auditoria.eventos()).hasSize(1);
        var evento = auditoria.eventos().getFirst();
        assertThat(evento.accion()).isEqualTo(AccionAuditada.CONSULTA_DE_NOTA_DE_CONSULTA);
        assertThat(evento.recurso()).isEqualTo(RecursoAuditado.NOTA_DE_CONSULTA);
        assertThat(evento.actor()).isEqualTo(new ActorDeLaPeticion(USUARIO_ID, ORGANIZACION_ID));
        assertThat(evento.objeto()).isEqualTo(new ObjetoAuditado.RegistroUnico(NOTA_ID));
    }

    @Test
    @DisplayName("el listado por cita se audita por la cita, no por las notas que devolvió")
    void elListadoPorCitaEmiteElIdDeLaCita() {
        var escenario = escenario();
        var original = notaCerrada(NOTA_ID, escenario, CONTENIDO);
        var correccion = correccion(CORRECCION_ID, escenario, CORRECCION, original);
        alojarLaCita(escenario, true);
        when(notaConsultaRepository.listarPorCita(CITA_ID, ORGANIZACION_ID))
                .thenReturn(List.of(original, correccion));

        notaConsultaService.listarPorCita(CITA_ID, actor());

        assertThat(auditoria.eventos()).hasSize(1);
        var evento = auditoria.eventos().getFirst();
        assertThat(evento.accion()).isEqualTo(AccionAuditada.LISTADO_DE_NOTAS_DE_CITA);
        assertThat(evento.recurso()).isEqualTo(RecursoAuditado.NOTA_DE_CONSULTA);
        assertThat(evento.actor()).isEqualTo(new ActorDeLaPeticion(USUARIO_ID, ORGANIZACION_ID));
        assertThat(evento.objeto())
                .as("lo expuesto es el conjunto de esa atención, y los id de las notas no se registran")
                .isEqualTo(new ObjetoAuditado.RegistroUnico(CITA_ID))
                .isNotInstanceOf(ObjetoAuditado.ConjuntoDeRegistros.class);
    }

    @Test
    @DisplayName("el listado del expediente de un paciente se audita por el número de notas expuestas")
    void elListadoPorPacienteEmiteElConteo() {
        var escenario = escenario();
        var original = notaCerrada(NOTA_ID, escenario, CONTENIDO);
        var correccion = correccion(CORRECCION_ID, escenario, CORRECCION, original);
        alojarElPaciente(escenario.paciente());
        when(notaConsultaRepository.listarPorPaciente(PACIENTE_ID, ORGANIZACION_ID,
                FECHA_DE_LA_CITA, FECHA_DE_LA_CITA.plusDays(30)))
                .thenReturn(List.of(original, correccion));

        notaConsultaService.listarPorPaciente(PACIENTE_ID, actor(), FECHA_DE_LA_CITA,
                FECHA_DE_LA_CITA.plusDays(30));

        assertThat(auditoria.eventos()).hasSize(1);
        var evento = auditoria.eventos().getFirst();
        assertThat(evento.accion()).isEqualTo(AccionAuditada.LISTADO_DE_NOTAS_DE_PACIENTE);
        assertThat(evento.recurso()).isEqualTo(RecursoAuditado.NOTA_DE_CONSULTA);
        assertThat(evento.actor()).isEqualTo(new ActorDeLaPeticion(USUARIO_ID, ORGANIZACION_ID));
        assertThat(evento.objeto())
                .as("una consulta masiva se audita por su tamaño, nunca por los identificadores")
                .isEqualTo(new ObjetoAuditado.ConjuntoDeRegistros(2))
                .isNotInstanceOf(ObjetoAuditado.RegistroUnico.class);
    }

    // ------------------------------------------------------------------
    // Un rechazo no es una operación concedida
    // ------------------------------------------------------------------

    @Test
    @DisplayName("un rol que no escribe el expediente no emite evento")
    void elRolQueNoEscribeNoEmiteEvento() {
        assertThatThrownBy(() -> notaConsultaService.crear(CITA_ID,
                actor("ADMIN"), request(CONTENIDO)))
                .isInstanceOf(AccessDeniedException.class);

        assertThat(auditoria.eventos())
                .as("la auditoría registra accesos concedidos: un 403 no lo es")
                .isEmpty();
    }

    @Test
    @DisplayName("la nota de otra organización responde 404 y no emite evento")
    void laNotaDeOtraOrganizacionNoEmiteEvento() {
        when(notaConsultaRepository.buscarPorIdYOrganizacion(NOTA_ID, ORGANIZACION_ID))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> notaConsultaService.buscarPorId(NOTA_ID, actor()))
                .isInstanceOf(ResourceNotFoundException.class);

        assertThat(auditoria.eventos())
                .as("un 404 no afirma haber accedido a nada")
                .isEmpty();
    }

    @Test
    @DisplayName("editar una nota cerrada responde 409 y no emite evento")
    void laEdicionRechazadaNoEmiteEvento() {
        var escenario = escenario();
        alojarLaNota(notaCerrada(NOTA_ID, escenario, CONTENIDO));
        alojarElVinculoDelMedico();

        assertThatThrownBy(() -> notaConsultaService.actualizar(NOTA_ID, actor(),
                request(CONTENIDO_NUEVO)))
                .isInstanceOf(NotaCerradaException.class);

        assertThat(auditoria.eventos()).isEmpty();
    }

    @Test
    @DisplayName("el alta sobre una cita no atendida responde 409 y no emite evento")
    void elAltaRechazadaNoEmiteEvento() {
        var escenario = escenario();
        alojarLaCita(escenario, false);
        alojarElVinculoDelMedico();

        assertThatThrownBy(() -> notaConsultaService.crear(CITA_ID, actor(),
                request(CONTENIDO)))
                .isInstanceOf(CitaNoAtendidaException.class);

        assertThat(auditoria.eventos()).isEmpty();
    }

    @Test
    @DisplayName("un rango de expediente invertido responde 400 y no emite evento")
    void elRangoInvertidoNoEmiteEvento() {
        assertThatThrownBy(() -> notaConsultaService.listarPorPaciente(PACIENTE_ID, actor(),
                FECHA_DE_LA_CITA.plusDays(30), FECHA_DE_LA_CITA))
                .isInstanceOf(RangoDeHistorialInvalidoException.class);

        assertThat(auditoria.eventos()).isEmpty();
    }

    // ------------------------------------------------------------------
    // Ni el contenido de la nota en lo registrado
    // ------------------------------------------------------------------

    @Test
    @DisplayName("la línea registrada lleva acción, actor, tenant e id, y ningún contenido de la nota")
    void laLineaRegistradaNoContieneElContenidoDeLaNota() {
        var escenario = escenario();
        var servicioConRegistroReal = servicioCon(new AuditoriaLocal());
        alojarLaCita(escenario, true);
        alojarElVinculoDelMedico();
        alojarLaCuentaDelToken(escenario.cuentaDelToken());
        alojarElAlta(NOTA_ID);
        var appender = capturarLogger(AuditoriaLocal.NOMBRE_DEL_LOGGER);

        try {
            servicioConRegistroReal.crear(CITA_ID, actor(), request(CONTENIDO));

            assertThat(appender.list).hasSize(1);
            var registrado = appender.list.getFirst().getFormattedMessage();
            assertThat(registrado)
                    .contains(AccionAuditada.ALTA_DE_NOTA_DE_CONSULTA.name())
                    .contains(RecursoAuditado.NOTA_DE_CONSULTA.name())
                    .contains(USUARIO_ID.toString())
                    .contains(ORGANIZACION_ID.toString())
                    .contains(NOTA_ID.toString())
                    .doesNotContain(NOMBRE_DEL_PACIENTE)
                    .doesNotContain(CONTENIDO);
        } finally {
            liberarLogger(AuditoriaLocal.NOMBRE_DEL_LOGGER, appender);
        }
    }

    // ------------------------------------------------------------------
    // Ayudas
    // ------------------------------------------------------------------

    /** Cita atendida, paciente y cuentas: la nota no repite ninguno de esos datos en su fila. */
    private record Escenario(Organizacion organizacion, Paciente paciente, Cita cita,
            Usuario cuentaDelToken, Usuario otroAutor) {
    }

    /**
     * Construye el servicio con el emisor de verdad sobre el registro indicado: la prueba sustituye el
     * destino, no el emisor, que es lo que la aplicación cablea como bean.
     */
    private NotaConsultaService servicioCon(RegistroDeAuditoria registro) {
        return new NotaConsultaService(notaConsultaRepository, citaRepository, pacienteRepository,
                usuarioRepository, cie10CodigoRepository, new MedicoDelActor(usuarioRepository),
                new EmisorDeAuditoria(registro), Clock.systemUTC());
    }

    /** Contenido libre con los campos clínicos obligatorios ya completos y sin signos vitales ni CIE-10. */
    private static NotaConsultaRequest request(String contenido) {
        return new NotaConsultaRequest(contenido, null, null, null, null, null, null, null,
                null, DIAGNOSTICO, TRATAMIENTO);
    }

    private static AuthenticatedUser actor() {
        return actor(ROL_MEDICO);
    }

    private static AuthenticatedUser actor(String rol) {
        return new AuthenticatedUser(USUARIO_ID, "medica@prueba.test", rol, ORGANIZACION_ID, null);
    }

    /**
     * Monta la cita en el estado pedido. Las entidades con aspecto de fila persistida son espías porque la
     * identidad la asigna Hibernate y el módulo prohíbe poblar por reflexión.
     */
    private static Escenario escenario() {
        var organizacion = new Organizacion("Clínica de pruebas", PlanTipo.SOLO, null);
        var paciente = spy(new Paciente(organizacion, NOMBRE_DEL_PACIENTE, null, null, null, null,
                null));
        lenient().doReturn(PACIENTE_ID).when(paciente).getId();
        var consultorio = new Consultorio(organizacion, "Consultorio de pruebas", null, null);
        var medico = spy(new Medico(organizacion, consultorio, "Dra. de pruebas", null, null, null,
                new BigDecimal("600.00")));
        lenient().doReturn(MEDICO_ID).when(medico).getId();
        var cita = spy(new Cita(organizacion, paciente, medico, consultorio, FECHA_DE_LA_CITA,
                DURACION_MIN, MOTIVO));
        lenient().doReturn(CITA_ID).when(cita).getId();
        return new Escenario(organizacion, paciente, cita,
                usuario(organizacion, medico, CUENTA_ID, USUARIO_ID, "medica@prueba.test"),
                usuario(organizacion, medico, UUID.randomUUID(), UUID.randomUUID(),
                        "autora@prueba.test"));
    }

    private static Usuario usuario(Organizacion organizacion, Medico medico, UUID id, UUID authUserId,
            String email) {
        var cuenta = spy(new Usuario(organizacion, medico, "Dra. de pruebas", null, email,
                RolUsuario.MEDICO, authUserId));
        lenient().doReturn(id).when(cuenta).getId();
        return cuenta;
    }

    /** La original la firma otra cuenta médica: la corrección no exige ser el autor. */
    private static NotaConsulta nota(UUID id, Escenario escenario, String contenido) {
        var nota = spy(new NotaConsulta(escenario.cita(), escenario.otroAutor(), contenido,
                null, null, null, null, null, null, null, null, DIAGNOSTICO, TRATAMIENTO));
        lenient().doReturn(id).when(nota).getId();
        return nota;
    }

    private static NotaConsulta notaCerrada(UUID id, Escenario escenario, String contenido) {
        var nota = nota(id, escenario, contenido);
        nota.cerrar(CIERRE);
        return nota;
    }

    /** La corrección nace con la cita nula y llega a ella por su original. */
    private static NotaConsulta correccion(UUID id, Escenario escenario, String contenido,
            NotaConsulta original) {
        var correccion = spy(new NotaConsulta(escenario.cuentaDelToken(), contenido, original));
        lenient().doReturn(id).when(correccion).getId();
        return correccion;
    }

    private void alojarLaCita(Escenario escenario, boolean atendida) {
        if (atendida) {
            escenario.cita().marcarAtendida();
        }
        when(citaRepository.buscarPorIdYOrganizacion(CITA_ID, ORGANIZACION_ID))
                .thenReturn(Optional.of(escenario.cita()));
    }

    private void alojarElPaciente(Paciente paciente) {
        when(pacienteRepository.buscarPorIdYOrganizacion(PACIENTE_ID, ORGANIZACION_ID))
                .thenReturn(Optional.of(paciente));
    }

    private void alojarLaNota(NotaConsulta nota) {
        when(notaConsultaRepository.buscarPorIdYOrganizacion(nota.getId(), ORGANIZACION_ID))
                .thenReturn(Optional.of(nota));
    }

    /** La cuenta no trae el claim del médico: la propiedad cae al vínculo de la cuenta, como en producción. */
    private void alojarElVinculoDelMedico() {
        when(usuarioRepository.buscarMedicoIdDeLaCuentaAutenticada(USUARIO_ID, ORGANIZACION_ID))
                .thenReturn(Optional.of(MEDICO_ID));
    }

    /** El servicio resuelve la cuenta por el {@code sub} del token contra {@code auth_user_id}. */
    private void alojarLaCuentaDelToken(Usuario cuenta) {
        when(usuarioRepository.buscarPorAuthUserIdYOrganizacion(USUARIO_ID, ORGANIZACION_ID))
                .thenReturn(Optional.of(cuenta));
    }

    private void alojarElAlta(UUID id) {
        when(notaConsultaRepository.saveAndFlush(any(NotaConsulta.class)))
                .thenAnswer(invocacion -> persistidaCon(invocacion.getArgument(0), id));
    }

    private void alojarLaEdicion() {
        when(notaConsultaRepository.save(any(NotaConsulta.class)))
                .thenAnswer(invocacion -> invocacion.getArgument(0));
    }

    /** Simula la identidad que asigna Hibernate al persistir. */
    private static NotaConsulta persistidaCon(NotaConsulta nota, UUID id) {
        var espia = spy(nota);
        doReturn(id).when(espia).getId();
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
