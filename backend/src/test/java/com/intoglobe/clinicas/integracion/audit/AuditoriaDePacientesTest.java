package com.intoglobe.clinicas.integracion.audit;

import java.time.LocalDate;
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

import com.intoglobe.clinicas.dto.request.PacienteRequest;
import com.intoglobe.clinicas.exception.ResourceNotFoundException;
import com.intoglobe.clinicas.model.Organizacion;
import com.intoglobe.clinicas.model.Paciente;
import com.intoglobe.clinicas.model.PlanTipo;
import com.intoglobe.clinicas.repository.OrganizacionRepository;
import com.intoglobe.clinicas.repository.PacienteRepository;
import com.intoglobe.clinicas.service.PacienteService;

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
 * Reglas de auditoría de accesos a pacientes (ADR-014, H2 y H3).
 *
 * <p>A diferencia de {@code PacienteServiceTest}, aquí el objeto de la prueba <em>es</em> el
 * evento: qué acción lleva, a quién atribuye el acceso, sobre qué registro, y qué ocurre cuando el
 * registrador falla. Los dos repositorios siguen simulados —lo que se audita no depende de
 * PostgreSQL— y el puerto se sustituye por un registrador que guarda los eventos, salvo en las dos
 * pruebas que necesitan el registrador real: la que afirma sobre el texto registrado y la que
 * comprueba que un fallo del registro no tumba la operación.</p>
 *
 * <p><strong>Por qué el evento se afirma sobre el texto en la prueba de contenido.</strong> Decir
 * «el record no tiene un campo para la CURP» demuestra la forma del tipo, no lo que se registra:
 * un adaptador podría concatenar el paciente entero en el mensaje. Por eso esa prueba usa
 * {@link AuditoriaLocal} y afirma sobre la línea que quedó en el logger: la CURP, el nombre, el
 * domicilio y el teléfono <em>no están</em> en lo escrito.</p>
 */
@ExtendWith(MockitoExtension.class)
class AuditoriaDePacientesTest {

    /** Claim {@code sub} de la petición simulada. */
    private static final UUID USUARIO_ID = UUID.fromString("9f0d2c4a-1b2e-4c7d-9a11-5b7f3e2d1a01");

    private static final UUID OTRA_ORGANIZACION_ID =
            UUID.fromString("7d2b1a9c-3e4f-4b6a-8c0d-1f2e3a4b5c6d");

    private static final String NOMBRE = "María López Ramírez";
    private static final String TELEFONO = "+52 55 5555 4321";
    private static final String CURP = "SASC850101MDFRRN01";
    private static final String DOMICILIO = "Av. Reforma 123, Col. Centro";
    private static final String NOMBRE_RESPONSABLE = "Rosa Ramírez Silva";

    @Mock
    private PacienteRepository pacienteRepository;

    @Mock
    private OrganizacionRepository organizacionRepository;

    private RegistroDeAuditoriaDePrueba auditoria;

    private PacienteService pacienteService;

    @BeforeEach
    void prepararServicio() {
        auditoria = new RegistroDeAuditoriaDePrueba();
        pacienteService = new PacienteService(pacienteRepository, organizacionRepository,
                new EmisorDeAuditoria(auditoria));
    }

    // ------------------------------------------------------------------
    // Un evento por acceso concedido, con su acción
    // ------------------------------------------------------------------

    @Test
    @DisplayName("el alta emite un único evento con la acción, el usuario del token, el tenant y el id del paciente")
    void elAltaEmiteUnEventoConLaAccionElActorElTenantYElPaciente() {
        var organizacion = organizacionConId();
        var guardado = pacientePersistido(organizacion, NOMBRE);
        when(organizacionRepository.findById(organizacion.getId())).thenReturn(Optional.of(organizacion));
        when(pacienteRepository.save(any(Paciente.class))).thenReturn(guardado);

        pacienteService.crear(organizacion.getId(), actorDe(organizacion.getId()), requestConFicha());

        var eventos = auditoria.eventos();
        assertThat(eventos).hasSize(1);
        var evento = eventos.getFirst();
        assertThat(evento.accion()).isEqualTo(AccionAuditada.ALTA_DE_PACIENTE);
        assertThat(evento.recurso()).isEqualTo(RecursoAuditado.PACIENTE);
        assertThat(evento.actor().usuarioId())
                .as("el actor es el usuario autenticado, no el tenant ni el paciente")
                .isEqualTo(USUARIO_ID);
        assertThat(evento.actor().organizacionId()).isEqualTo(organizacion.getId());
        assertThat(evento.objeto()).isEqualTo(new ObjetoAuditado.RegistroUnico(guardado.getId()));
        assertThat(evento.momento()).isNotNull();
    }

    @Test
    @DisplayName("la consulta por id emite un único evento de consulta sobre ese paciente")
    void laConsultaEmiteUnEventoDeConsulta() {
        var organizacion = organizacionConId();
        var paciente = pacientePersistido(organizacion, NOMBRE);
        when(pacienteRepository.buscarPorIdYOrganizacion(paciente.getId(), organizacion.getId()))
                .thenReturn(Optional.of(paciente));

        pacienteService.buscarPorId(paciente.getId(), actorDe(organizacion.getId()));

        var eventos = auditoria.eventos();
        assertThat(eventos).hasSize(1);
        assertThat(eventos.getFirst().accion()).isEqualTo(AccionAuditada.CONSULTA_DE_PACIENTE);
        assertThat(eventos.getFirst().actor().usuarioId()).isEqualTo(USUARIO_ID);
        assertThat(eventos.getFirst().actor().organizacionId()).isEqualTo(organizacion.getId());
        assertThat(eventos.getFirst().objeto()).isEqualTo(new ObjetoAuditado.RegistroUnico(paciente.getId()));
    }

    @Test
    @DisplayName("la edición emite un único evento de edición sobre el paciente actualizado")
    void laEdicionEmiteUnEventoDeEdicion() {
        var organizacion = organizacionConId();
        var paciente = pacientePersistido(organizacion, NOMBRE);
        when(pacienteRepository.buscarPorIdYOrganizacion(paciente.getId(), organizacion.getId()))
                .thenReturn(Optional.of(paciente));
        when(pacienteRepository.save(any(Paciente.class))).thenReturn(paciente);

        pacienteService.actualizar(paciente.getId(), actorDe(organizacion.getId()), requestConFicha());

        var eventos = auditoria.eventos();
        assertThat(eventos).hasSize(1);
        assertThat(eventos.getFirst().accion()).isEqualTo(AccionAuditada.EDICION_DE_PACIENTE);
        assertThat(eventos.getFirst().actor().usuarioId()).isEqualTo(USUARIO_ID);
        assertThat(eventos.getFirst().actor().organizacionId()).isEqualTo(organizacion.getId());
        assertThat(eventos.getFirst().objeto()).isEqualTo(new ObjetoAuditado.RegistroUnico(paciente.getId()));
    }

    @Test
    @DisplayName("la baja emite un único evento de baja sobre el paciente desactivado")
    void laBajaEmiteUnEventoDeBaja() {
        var organizacion = organizacionConId();
        var paciente = pacientePersistido(organizacion, NOMBRE);
        when(pacienteRepository.buscarPorIdYOrganizacion(paciente.getId(), organizacion.getId()))
                .thenReturn(Optional.of(paciente));
        when(pacienteRepository.save(any(Paciente.class))).thenReturn(paciente);

        pacienteService.desactivar(paciente.getId(), actorDe(organizacion.getId()));

        var eventos = auditoria.eventos();
        assertThat(eventos).hasSize(1);
        assertThat(eventos.getFirst().accion()).isEqualTo(AccionAuditada.BAJA_DE_PACIENTE);
        assertThat(eventos.getFirst().actor().usuarioId()).isEqualTo(USUARIO_ID);
        assertThat(eventos.getFirst().actor().organizacionId()).isEqualTo(organizacion.getId());
        assertThat(eventos.getFirst().objeto()).isEqualTo(new ObjetoAuditado.RegistroUnico(paciente.getId()));
    }

    @Test
    @DisplayName("la reactivación emite un único evento de reactivación sobre el paciente")
    void laReactivacionEmiteUnEventoDeReactivacion() {
        var organizacion = organizacionConId();
        var paciente = pacientePersistido(organizacion, NOMBRE);
        paciente.desactivar();
        when(pacienteRepository.buscarPorIdYOrganizacion(paciente.getId(), organizacion.getId()))
                .thenReturn(Optional.of(paciente));
        when(pacienteRepository.save(any(Paciente.class))).thenReturn(paciente);

        pacienteService.activar(paciente.getId(), actorDe(organizacion.getId()));

        var eventos = auditoria.eventos();
        assertThat(eventos).hasSize(1);
        assertThat(eventos.getFirst().accion()).isEqualTo(AccionAuditada.REACTIVACION_DE_PACIENTE);
        assertThat(eventos.getFirst().actor().usuarioId()).isEqualTo(USUARIO_ID);
        assertThat(eventos.getFirst().actor().organizacionId()).isEqualTo(organizacion.getId());
        assertThat(eventos.getFirst().objeto()).isEqualTo(new ObjetoAuditado.RegistroUnico(paciente.getId()));
    }

    @Test
    @DisplayName("el listado emite un evento con el conteo de registros y no con sus identificadores")
    void elListadoEmiteUnEventoConElConteo() {
        var organizacion = organizacionConId();
        var primero = pacientePersistido(organizacion, "Ana Alfa");
        var segundo = pacientePersistido(organizacion, "Beto Beta");
        when(organizacionRepository.findById(organizacion.getId())).thenReturn(Optional.of(organizacion));
        when(pacienteRepository.listarActivosPorOrganizacion(organizacion.getId()))
                .thenReturn(List.of(primero, segundo));

        pacienteService.listarPorOrganizacion(organizacion.getId(), actorDe(organizacion.getId()));

        var eventos = auditoria.eventos();
        assertThat(eventos).hasSize(1);
        var evento = eventos.getFirst();
        assertThat(evento.accion()).isEqualTo(AccionAuditada.LISTADO_DE_PACIENTES);
        assertThat(evento.actor().usuarioId()).isEqualTo(USUARIO_ID);
        assertThat(evento.actor().organizacionId()).isEqualTo(organizacion.getId());
        assertThat(evento.objeto())
                .as("una consulta masiva se audita por su tamaño; los ids de la clínica no viajan")
                .isEqualTo(new ObjetoAuditado.ConjuntoDeRegistros(2))
                .isNotInstanceOf(ObjetoAuditado.RegistroUnico.class);
    }

    // ------------------------------------------------------------------
    // Un rechazo no es un acceso concedido
    // ------------------------------------------------------------------

    @Test
    @DisplayName("un alta rechazada por organización del path ajena no emite evento de acceso concedido")
    void elRechazoDeLaOrganizacionAjenaNoEmiteEvento() {
        assertThatThrownBy(() -> pacienteService.crear(OTRA_ORGANIZACION_ID,
                actorDe(UUID.randomUUID()), requestConFicha()))
                .isInstanceOf(AccessDeniedException.class);

        assertThat(auditoria.eventos())
                .as("la auditoría registra accesos concedidos: un 403 no lo es")
                .isEmpty();
    }

    @Test
    @DisplayName("una consulta de un paciente de otra organización no emite evento de acceso concedido")
    void elPacienteDeOtraOrganizacionNoEmiteEvento() {
        var organizacionAjena = organizacionConId();
        var paciente = pacientePersistido(organizacionAjena, NOMBRE);
        var tenantDelToken = UUID.randomUUID();
        when(pacienteRepository.buscarPorIdYOrganizacion(paciente.getId(), tenantDelToken))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> pacienteService.buscarPorId(paciente.getId(), actorDe(tenantDelToken)))
                .isInstanceOf(ResourceNotFoundException.class);

        assertThat(auditoria.eventos())
                .as("un 404 puede ser un id inexistente: no afirma que se accedió a nada")
                .isEmpty();
    }

    // ------------------------------------------------------------------
    // Fire-and-forget (S5)
    // ------------------------------------------------------------------

    @Test
    @DisplayName("si el registrador lanza una excepción, el alta responde igual y deja un aviso en el log")
    void elRegistradorQueFallaNoImpideElAltaYDejaUnAviso() {
        var organizacion = organizacionConId();
        var guardado = pacientePersistido(organizacion, NOMBRE);
        when(organizacionRepository.findById(organizacion.getId())).thenReturn(Optional.of(organizacion));
        when(pacienteRepository.save(any(Paciente.class))).thenReturn(guardado);
        var servicioConAuditoriaCaida = new PacienteService(pacienteRepository, organizacionRepository,
                new EmisorDeAuditoria(evento -> {
                    throw new IllegalStateException("el servicio de auditoría no responde");
                }));
        var appender = capturarLogger(EmisorDeAuditoria.class.getName());

        try {
            var respuesta = servicioConAuditoriaCaida.crear(organizacion.getId(),
                    actorDe(organizacion.getId()), requestConFicha());

            assertThat(respuesta.id())
                    .as("la operación clínica ya se hizo: la auditoría no puede deshacerla ni ocultarla")
                    .isEqualTo(guardado.getId());
            assertThat(guardado.isActivo()).isTrue();

            var avisos = appender.list.stream()
                    .filter(evento -> evento.getLevel() == Level.WARN)
                    .toList();
            assertThat(avisos).hasSize(1);
            assertThat(avisos.getFirst().getFormattedMessage())
                    .contains("auditoría")
                    .contains("ALTA_DE_PACIENTE")
                    .as("el tipo y el mensaje de la excepción viajan en línea, no en una traza")
                    .contains("IllegalStateException")
                    .contains("el servicio de auditoría no responde");
            assertThat(avisos.getFirst().getThrowableProxy())
                    .as("sin traza completa: el mensaje de un cliente HTTP futuro podría arrastrar parte del payload")
                    .isNull();
        } finally {
            liberarLogger(EmisorDeAuditoria.class.getName(), appender);
        }
    }

    // ------------------------------------------------------------------
    // Ni un dato clínico en lo registrado
    // ------------------------------------------------------------------

    @Test
    @DisplayName("el evento registrado no contiene nombre, CURP, domicilio ni teléfono: solo identificadores y acción")
    void elEventoRegistradoNoContieneDatosDelPaciente() {
        var organizacion = organizacionConId();
        var guardado = pacientePersistido(organizacion, NOMBRE);
        when(organizacionRepository.findById(organizacion.getId())).thenReturn(Optional.of(organizacion));
        when(pacienteRepository.save(any(Paciente.class))).thenReturn(guardado);
        var servicioConRegistroReal = new PacienteService(pacienteRepository, organizacionRepository,
                new EmisorDeAuditoria(new AuditoriaLocal()));
        var appender = capturarLogger(AuditoriaLocal.NOMBRE_DEL_LOGGER);

        try {
            servicioConRegistroReal.crear(organizacion.getId(), actorDe(organizacion.getId()), requestConFicha());

            assertThat(appender.list).hasSize(1);
            var registrado = appender.list.getFirst().getFormattedMessage();
            assertThat(registrado)
                    .as("lo registrado identifica el acceso, no a la persona")
                    .contains(AccionAuditada.ALTA_DE_PACIENTE.name())
                    .contains(RecursoAuditado.PACIENTE.name())
                    .contains(USUARIO_ID.toString())
                    .contains(organizacion.getId().toString())
                    .contains(guardado.getId().toString())
                    .doesNotContain(NOMBRE)
                    .doesNotContain(CURP)
                    .doesNotContain(DOMICILIO)
                    .doesNotContain(TELEFONO)
                    .doesNotContain(NOMBRE_RESPONSABLE);
        } finally {
            liberarLogger(AuditoriaLocal.NOMBRE_DEL_LOGGER, appender);
        }
    }

    // ------------------------------------------------------------------
    // Ayudas: registrador de prueba, logger capturado y fixtures
    // ------------------------------------------------------------------

    /**
     * Registrador que guarda los eventos para poder afirmarlos.
     */
    private static final class RegistroDeAuditoriaDePrueba implements RegistroDeAuditoria {

        private final List<EventoDeAuditoria> eventos = new ArrayList<>();

        @Override
        public void registrar(EventoDeAuditoria evento) {
            eventos.add(evento);
        }

        /**
         * @return los eventos recibidos, en orden y sin exponer la lista interna
         */
        List<EventoDeAuditoria> eventos() {
            return List.copyOf(eventos);
        }
    }

    /**
     * Engancha un appender al logger indicado sin tocar su nivel: lo que se prueba es lo que el
     * logger emite con la configuración de la suite, no una configuración de prueba.
     *
     * @param nombreDelLogger nombre del logger que se quiere observar
     * @return el appender enganchado; hay que liberarlo al terminar
     */
    private static ListAppender<ILoggingEvent> capturarLogger(String nombreDelLogger) {
        var logger = (ch.qos.logback.classic.Logger) LoggerFactory.getLogger(nombreDelLogger);
        var appender = new ListAppender<ILoggingEvent>();
        appender.start();
        logger.addAppender(appender);
        return appender;
    }

    /**
     * Desengancha el appender de {@link #capturarLogger(String)}.
     *
     * @param nombreDelLogger nombre del logger observado
     * @param appender        appender a liberar
     */
    private static void liberarLogger(String nombreDelLogger, ListAppender<ILoggingEvent> appender) {
        ((ch.qos.logback.classic.Logger) LoggerFactory.getLogger(nombreDelLogger))
                .detachAppender(appender);
        appender.stop();
    }

    /**
     * Actor de una petición simulada: un usuario fijo y el tenant indicado.
     *
     * @param organizacionId organización del token, es decir el tenant de la petición
     * @return el actor de la petición
     */
    private static ActorDeLaPeticion actorDe(UUID organizacionId) {
        return new ActorDeLaPeticion(USUARIO_ID, organizacionId);
    }

    /**
     * Organización con identidad simulada, sin reflexión.
     *
     * <p>La simulación de {@code getId()} es {@code lenient} a propósito: el acotamiento por
     * organización viaja en el {@code WHERE} de la consulta, así que las pruebas cuyo desenlace no
     * depende de ese identificador no lo leen. Fallar por una simulación sin uso sería fallar por un
     * motivo que la prueba no está midiendo.</p>
     *
     * @return la organización con un id nuevo
     */
    private static Organizacion organizacionConId() {
        var organizacion = spy(new Organizacion("Clínica Demo", PlanTipo.CLINICA, null));
        lenient().doReturn(UUID.randomUUID()).when(organizacion).getId();
        return organizacion;
    }

    /**
     * Paciente con aspecto de fila persistida: id simulado sobre el comportamiento real.
     *
     * @param organizacion organización dueña
     * @param nombre       nombre del paciente
     * @return el paciente con id
     */
    private static Paciente pacientePersistido(Organizacion organizacion, String nombre) {
        var paciente = spy(new Paciente(organizacion, nombre, TELEFONO, LocalDate.of(1985, 3, 14), "F",
                "maria.lopez@example.com", "Alergia a la penicilina"));
        doReturn(UUID.randomUUID()).when(paciente).getId();
        paciente.registrarFicha(CURP, "Comerciante", DOMICILIO, NOMBRE_RESPONSABLE,
                "+52 55 5555 8765", "Madre");
        return paciente;
    }

    /**
     * Request completo: todos los datos que <em>no</em> pueden aparecer en el evento.
     *
     * @return el request con la ficha llena
     */
    private static PacienteRequest requestConFicha() {
        return new PacienteRequest(NOMBRE, TELEFONO, LocalDate.of(1985, 3, 14), "F",
                "maria.lopez@example.com", "Alergia a la penicilina", CURP, "Comerciante", DOMICILIO,
                NOMBRE_RESPONSABLE, "+52 55 5555 8765", "Madre");
    }
}
