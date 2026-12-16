package com.intoglobe.clinicas.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.TimeZone;
import java.util.UUID;
import java.util.function.Consumer;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.env.Environment;
import org.springframework.security.access.AccessDeniedException;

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
import com.intoglobe.clinicas.integracion.audit.EmisorDeAuditoria;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Pruebas unitarias de {@link CitaService}: las reglas del ciclo de la cita, sin contexto de Spring.
 *
 * <p>Los seis repositorios se simulan con Mockito. La identidad la asigna Hibernate al persistir y las
 * entidades no exponen setters, así que las fixtures con aspecto de registro persistido son espías de
 * Mockito; poblar por reflexión está prohibido en este módulo. La simulación de {@code getId()} es
 * {@code lenient} a propósito: no todas las operaciones leen el identificador de todos los recursos, y
 * una fixture que no se usa no es una prueba que sobra.</p>
 *
 * <p>Lo que se fija aquí es el comportamiento observable de cada regla: qué se guarda, qué se rechaza, con
 * qué excepción y —en todo rechazo— que no se llamó a {@code save}. Las validaciones de Jakarta y el mapeo
 * de status HTTP viven en los DTO y en el traductor de errores, y se ejercitan en sus propias capas.</p>
 */
@ExtendWith(MockitoExtension.class)
class CitaServiceTest {

    private static final UUID ORGANIZACION_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID OTRA_ORGANIZACION_ID =
            UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID USUARIO_ID = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final UUID CITA_ID = UUID.fromString("44444444-4444-4444-8444-444444444444");

    /** Identificador que la base asigna a la cita que insertan el alta y la reprogramación. */
    private static final UUID CITA_NUEVA_ID = UUID.fromString("4a4a4a4a-4a4a-4a4a-8a4a-4a4a4a4a4a4a");
    private static final UUID PACIENTE_ID = UUID.fromString("55555555-5555-4555-8555-555555555555");
    private static final UUID MEDICO_ID = UUID.fromString("66666666-6666-4666-8666-666666666666");
    private static final UUID CONSULTORIO_ID = UUID.fromString("77777777-7777-4777-8777-777777777777");
    private static final UUID CONSULTORIO_NUEVO_ID =
            UUID.fromString("88888888-8888-4888-8888-888888888888");

    /** Colega de la misma organización: su agenda es la que un {@code MEDICO} no puede tocar. */
    private static final UUID OTRO_MEDICO_ID = UUID.fromString("99999999-9999-4999-8999-999999999999");

    /** {@code idExcluido} que representa «no excluir ninguna cita»: la columna {@code id} nunca es nula. */
    private static final UUID NINGUNA_CITA = new UUID(0L, 0L);

    private static final String MOTIVO = "Revisión de control";
    private static final String MOTIVO_CANCELACION = "La paciente reprogramó por viaje";

    /** Rol que sí lleva segunda capa de propiedad: ningún otro la recibe. */
    private static final String ROL_MEDICO = "MEDICO";

    /** Zona de la clínica de las pruebas: la misma que declara la configuración versionada. */
    private static final String ZONA_DE_LA_CLINICA = "America/Mexico_City";

    /** La misma zona, ya resuelta: es la que ancla las fechas y los bloques de estas pruebas. */
    private static final ZoneId ZONA_DE_LA_CLINICA_ID = ZoneId.of(ZONA_DE_LA_CLINICA);

    /** Zona con horario de verano, para comprobar que la franja se interpreta de verdad en su zona. */
    private static final String ZONA_CON_HORARIO_DE_VERANO = "America/New_York";

    private static final LocalTime APERTURA = LocalTime.of(9, 0);
    private static final LocalTime CIERRE = LocalTime.of(13, 0);
    private static final short DURACION_DEL_BLOQUE = 45;

    /**
     * Instante futuro derivado del reloj —una fecha fija caducaría con el tiempo— pero anclado a la zona de
     * la clínica, no a la de la máquina: son las 10:00 <em>de la clínica</em>, dentro del bloque
     * 09:00–13:00. Ese anclaje es lo que fija el caso: expresado como 10:00Z, en un runner en UTC el
     * instante sería 04:00 en la clínica y caería fuera del bloque.
     */
    private static final OffsetDateTime FUTURA = LocalDate.now(ZONA_DE_LA_CLINICA_ID).plusDays(7)
            .atTime(10, 0).atZone(ZONA_DE_LA_CLINICA_ID).toOffsetDateTime();
    private static final OffsetDateTime PASADA = FUTURA.minusYears(1);

    /**
     * Instantes derivados del ahora para la regla que compara el inicio con el momento de marcar: fijarlos en
     * el calendario dejaría la prueba a merced de la fecha en que se ejecute. El margen es de minutos para
     * que la corrida no caiga del lado contrario.
     */
    private static OffsetDateTime yaEmpezo() {
        return OffsetDateTime.now(ZONA_DE_LA_CLINICA_ID).minusMinutes(30);
    }

    /** La otra cara del mismo margen: un inicio que todavía no llegó pero es de hoy. */
    private static OffsetDateTime porEmpezar() {
        return OffsetDateTime.now(ZONA_DE_LA_CLINICA_ID).plusMinutes(30);
    }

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

    @Mock
    private EmisorDeAuditoria emisorDeAuditoria;

    private CitaService citaService;

    /**
     * Construye el servicio con la zona de la clínica declarada, igual que el contenedor al crear el bean.
     * La zona se declara antes de construirlo: es lo que hace que las fechas de estas pruebas se
     * interpreten en la zona de la clínica y no en la de la máquina. Construirlo con la propiedad todavía
     * sin sembrar haría que el servicio cayera en {@code ZoneId.systemDefault()} y la suite pasaría o
     * fallaría según el reloj de quien la ejecute.
     */
    @BeforeEach
    void declararLaZonaHorariaDeLaClinica() {
        citaService = servicioEnLaZona(ZONA_DE_LA_CLINICA);
    }

    // ─────────────────────────────────────────
    // Alta
    // ─────────────────────────────────────────

    @Test
    @DisplayName("el alta hereda la duración del bloque del médico y nace en el estado inicial")
    void crear_guardaLaCitaConLaDuracionDelBloqueYElEstadoInicial() {
        var escenario = escenario(EstadoCita.SIN_CONFIRMAR);
        alojarRecursos(escenario);
        alojarElHorario(escenario);
        alojarAgendaLibre(NINGUNA_CITA);
        when(citaRepository.saveAndFlush(any(Cita.class)))
                .thenAnswer(invocacion -> citaNuevaPersistida(invocacion.getArgument(0)));

        var creada = citaService.crear(ORGANIZACION_ID, actor("RECEPCIONISTA"), PACIENTE_ID, MEDICO_ID,
                CONSULTORIO_ID, FUTURA, MOTIVO);

        assertThat(creada.duracionMin())
                .as("la duración no viaja en el cuerpo de la cita: la dicta el bloque del médico")
                .isEqualTo(DURACION_DEL_BLOQUE);
        assertThat(creada.estado())
                .as("el estado inicial lo pone la columna, no el cliente")
                .isEqualTo(EstadoCita.SIN_CONFIRMAR);
        assertThat(creada.fechaHora().toInstant()).isEqualTo(FUTURA.toInstant());
        assertThat(creada.motivo()).isEqualTo(MOTIVO);
        assertThat(creada.organizacionId()).isEqualTo(ORGANIZACION_ID);
        assertThat(creada.pacienteId()).isEqualTo(PACIENTE_ID);
        assertThat(creada.medicoId()).isEqualTo(MEDICO_ID);
        assertThat(creada.consultorioId()).isEqualTo(CONSULTORIO_ID);
        assertThat(creada.citaOrigenId())
                .as("una primera agendación no reemplaza a ninguna otra cita")
                .isNull();
        verify(citaRepository).saveAndFlush(any(Cita.class));
    }

    @Test
    @DisplayName("el alta rechaza una fecha que no es futura, sin guardar")
    void crear_rechazaUnaFechaQueNoEsFuturaSinGuardar() {
        var escenario = escenario(EstadoCita.SIN_CONFIRMAR);
        alojarRecursos(escenario);

        assertThatThrownBy(() -> citaService.crear(ORGANIZACION_ID, actor("ADMIN"), PACIENTE_ID,
                MEDICO_ID, CONSULTORIO_ID, PASADA, MOTIVO))
                .as("una agenda no puede escribirse hacia atrás")
                .isInstanceOf(CitaEnElPasadoException.class);
        afirmarQueNoGuardo();
    }

    @Test
    @DisplayName("el alta rechaza una fecha que no cae en ningún bloque del médico, sin guardar")
    void crear_rechazaUnaFechaFueraDeLosBloquesDelMedicoSinGuardar() {
        var escenario = escenario(EstadoCita.SIN_CONFIRMAR);
        alojarRecursos(escenario);
        when(horarioMedicoRepository.listarPorMedico(MEDICO_ID, ORGANIZACION_ID))
                .thenReturn(List.of());

        assertThatThrownBy(() -> citaService.crear(ORGANIZACION_ID, actor("ADMIN"), PACIENTE_ID,
                MEDICO_ID, CONSULTORIO_ID, FUTURA, MOTIVO))
                .as("sin bloque no hay franja donde atender ni duración que heredar")
                .isInstanceOf(CitaFueraDeHorarioException.class);
        afirmarQueNoGuardo();
    }

    @Test
    @DisplayName("el alta rechaza a un paciente dado de baja, sin guardar")
    void crear_rechazaUnPacienteDadoDeBajaSinGuardar() {
        var escenario = escenario(EstadoCita.SIN_CONFIRMAR, false, true, true);
        alojarRecursos(escenario);
        alojarElHorario(escenario);
        alojarAgendaLibre(NINGUNA_CITA);

        assertThatThrownBy(() -> citaService.crear(ORGANIZACION_ID, actor("ADMIN"), PACIENTE_ID,
                MEDICO_ID, CONSULTORIO_ID, FUTURA, MOTIVO))
                .as("la petición está bien y lo que choca es la baja del recurso")
                .isInstanceOf(RecursoInactivoParaCitaException.class)
                .hasMessageContaining("paciente");
        afirmarQueNoGuardo();
    }

    @Test
    @DisplayName("el alta rechaza a un médico dado de baja, sin guardar")
    void crear_rechazaUnMedicoDadoDeBajaSinGuardar() {
        var escenario = escenario(EstadoCita.SIN_CONFIRMAR, true, false, true);
        alojarRecursos(escenario);
        alojarElHorario(escenario);
        alojarAgendaLibre(NINGUNA_CITA);

        assertThatThrownBy(() -> citaService.crear(ORGANIZACION_ID, actor("ADMIN"), PACIENTE_ID,
                MEDICO_ID, CONSULTORIO_ID, FUTURA, MOTIVO))
                .isInstanceOf(RecursoInactivoParaCitaException.class)
                .hasMessageContaining("médico");
        afirmarQueNoGuardo();
    }

    @Test
    @DisplayName("el alta rechaza un consultorio dado de baja, sin guardar")
    void crear_rechazaUnConsultorioDadoDeBajaSinGuardar() {
        var escenario = escenario(EstadoCita.SIN_CONFIRMAR, true, true, false);
        alojarRecursos(escenario);
        alojarElHorario(escenario);
        alojarAgendaLibre(NINGUNA_CITA);

        assertThatThrownBy(() -> citaService.crear(ORGANIZACION_ID, actor("ADMIN"), PACIENTE_ID,
                MEDICO_ID, CONSULTORIO_ID, FUTURA, MOTIVO))
                .isInstanceOf(RecursoInactivoParaCitaException.class)
                .hasMessageContaining("consultorio");
        afirmarQueNoGuardo();
    }

    @Test
    @DisplayName("el alta rechaza el solapamiento con otra cita viva del médico, sin guardar")
    void crear_rechazaElSolapamientoConOtraCitaVivaSinGuardar() {
        var escenario = escenario(EstadoCita.SIN_CONFIRMAR);
        alojarRecursos(escenario);
        alojarElHorario(escenario);
        alojarAgendaLibre(null);

        assertThatThrownBy(() -> citaService.crear(ORGANIZACION_ID, actor("ADMIN"), PACIENTE_ID,
                MEDICO_ID, CONSULTORIO_ID, FUTURA, MOTIVO))
                .isInstanceOf(SolapamientoDeCitasException.class);
        afirmarQueNoGuardo();
    }

    @Test
    @DisplayName("el alta acepta la cita contigua: el intervalo termina justo cuando empieza la pedida")
    void crear_aceptaLaCitaContigua() {
        var escenario = escenario(EstadoCita.SIN_CONFIRMAR);
        alojarRecursos(escenario);
        alojarElHorario(escenario);
        alojarAgendaLibre(NINGUNA_CITA);
        when(citaRepository.saveAndFlush(any(Cita.class)))
                .thenAnswer(invocacion -> citaNuevaPersistida(invocacion.getArgument(0)));

        var creada = citaService.crear(ORGANIZACION_ID, actor("ADMIN"), PACIENTE_ID, MEDICO_ID,
                CONSULTORIO_ID, FUTURA, MOTIVO);

        assertThat(creada.id())
                .as("la respuesta describe la fila que el insert dejó, ya con su id")
                .isEqualTo(CITA_NUEVA_ID);
        verify(citaRepository).contarCitasVivasSolapadas(MEDICO_ID, ORGANIZACION_ID, FUTURA,
                FUTURA.plusMinutes(DURACION_DEL_BLOQUE), NINGUNA_CITA);
    }

    @Test
    @DisplayName("el alta responde como inexistente un paciente de otra organización y no lee la agenda")
    void crear_rechazaUnPacienteDeOtraOrganizacionSinConsultarElHorario() {
        var organizacion = organizacion(ORGANIZACION_ID);
        when(organizacionRepository.findById(ORGANIZACION_ID)).thenReturn(Optional.of(organizacion));
        when(pacienteRepository.buscarPorIdYOrganizacion(PACIENTE_ID, ORGANIZACION_ID))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> citaService.crear(ORGANIZACION_ID, actor("ADMIN"), PACIENTE_ID,
                MEDICO_ID, CONSULTORIO_ID, FUTURA, MOTIVO))
                .as("un 403 confirmaría que ese paciente existe en otra clínica")
                .isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(horarioMedicoRepository, citaRepository);
    }

    @Test
    @DisplayName("el alta rechaza la organización del path que no es la del token, sin leer la base")
    void crear_rechazaLaOrganizacionDelPathQueNoEsLaDelToken() {
        assertThatThrownBy(() -> citaService.crear(OTRA_ORGANIZACION_ID, actor("ADMIN"), PACIENTE_ID,
                MEDICO_ID, CONSULTORIO_ID, FUTURA, MOTIVO))
                .as("el path es una afirmación del cliente: desmentirla no cuesta ninguna lectura")
                .isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(organizacionRepository, pacienteRepository, medicoRepository,
                consultorioRepository, horarioMedicoRepository, citaRepository);
    }

    // ─────────────────────────────────────────
    // Cambio de estado
    // ─────────────────────────────────────────

    @Test
    @DisplayName("el cambio de estado aplica la arista de la matriz y no toca el resto de la cita")
    void cambiarEstado_aplicaLaAristaYConservaElRestoDeLaCita() {
        var escenario = escenario(EstadoCita.SIN_CONFIRMAR);
        alojarLaCita(escenario);
        when(citaRepository.save(any(Cita.class))).thenAnswer(invocacion -> invocacion.getArgument(0));

        var actualizada = citaService.cambiarEstado(CITA_ID, actor("RECEPCIONISTA"),
                EstadoCita.CONFIRMADA);

        assertThat(actualizada.estado()).isEqualTo(EstadoCita.CONFIRMADA);
        assertThat(actualizada.id()).isEqualTo(CITA_ID);
        assertThat(actualizada.fechaHora().toInstant()).isEqualTo(FUTURA.toInstant());
        assertThat(actualizada.pacienteId()).isEqualTo(PACIENTE_ID);
        assertThat(actualizada.medicoId()).isEqualTo(MEDICO_ID);
        assertThat(actualizada.consultorioId()).isEqualTo(CONSULTORIO_ID);
    }

    @Test
    @DisplayName("el cambio de estado cierra una cita con fecha pasada: el estado no valida la fecha")
    void cambiarEstado_permiteCerrarUnaCitaConFechaPasada() {
        var escenario = escenario(EstadoCita.SIN_CONFIRMAR);
        var pasada = citaEn(EstadoCita.SIN_CONFIRMAR, escenario.organizacion(), escenario.paciente(),
                escenario.medico(), escenario.consultorio(), PASADA);
        when(citaRepository.buscarPorIdYOrganizacion(CITA_ID, ORGANIZACION_ID))
                .thenReturn(Optional.of(pasada));
        when(citaRepository.save(any(Cita.class))).thenAnswer(invocacion -> invocacion.getArgument(0));

        var actualizada = citaService.cambiarEstado(CITA_ID, actor("RECEPCIONISTA"),
                EstadoCita.CONFIRMADA);

        assertThat(actualizada.estado()).isEqualTo(EstadoCita.CONFIRMADA);
        assertThat(actualizada.fechaHora().toInstant()).isEqualTo(PASADA.toInstant());
    }

    @Test
    @DisplayName("el cambio de estado rechaza una arista fuera de la matriz, sin guardar")
    void cambiarEstado_rechazaUnaAristaFueraDeLaMatrizSinGuardar() {
        var escenario = escenario(EstadoCita.SIN_CONFIRMAR);
        alojarLaCita(escenario);

        assertThatThrownBy(() -> citaService.cambiarEstado(CITA_ID, actor("RECEPCIONISTA"),
                EstadoCita.ATENDIDA))
                .as("recepción no se salta CONFIRMADA: la excepción del médico no es para ella")
                .isInstanceOf(TransicionDeEstadoNoPermitidaException.class);
        assertThat(escenario.cita().getEstado()).isEqualTo(EstadoCita.SIN_CONFIRMAR);
        afirmarQueNoGuardo();
    }

    @Test
    @DisplayName("un ADMIN tampoco se salta CONFIRMADA: la excepción es solo del rol MEDICO")
    void cambiarEstado_unAdminTampocoSeSaltaConfirmada() {
        var escenario = escenario(EstadoCita.SIN_CONFIRMAR);
        alojarLaCita(escenario);

        assertThatThrownBy(() -> citaService.cambiarEstado(CITA_ID, actor("ADMIN"),
                EstadoCita.ATENDIDA))
                .isInstanceOf(TransicionDeEstadoNoPermitidaException.class);
        assertThat(escenario.cita().getEstado()).isEqualTo(EstadoCita.SIN_CONFIRMAR);
        afirmarQueNoGuardo();
    }

    @Test
    @DisplayName("un MEDICO marca atendida una cita sin confirmar cuya hora ya pasó (revisión de la "
            + "decisión 9, 2026-12-15)")
    void cambiarEstado_unMedicoMarcaAtendidaUnaCitaSinConfirmarQueYaEmpezo() {
        var escenario = escenarioEn(EstadoCita.SIN_CONFIRMAR, PASADA);
        alojarLaCita(escenario);
        alojarElVinculoDelMedico();
        when(citaRepository.save(any(Cita.class))).thenAnswer(invocacion -> invocacion.getArgument(0));

        var actualizada = citaService.cambiarEstado(CITA_ID, actor("MEDICO"), EstadoCita.ATENDIDA);

        assertThat(actualizada.estado())
                .as("recepción nunca confirmó, pero el médico tenía al paciente enfrente")
                .isEqualTo(EstadoCita.ATENDIDA);
    }

    @Test
    @DisplayName("un MEDICO no marca atendida una cita sin confirmar que todavía no empieza")
    void cambiarEstado_unMedicoNoMarcaAtendidaUnaCitaSinConfirmarQueTodaviaNoEmpieza() {
        var escenario = escenarioEn(EstadoCita.SIN_CONFIRMAR, porEmpezar());
        alojarLaCita(escenario);
        alojarElVinculoDelMedico();

        assertThatThrownBy(() -> citaService.cambiarEstado(CITA_ID, actor("MEDICO"),
                EstadoCita.ATENDIDA))
                .as("la excepción del médico no reabre la regla de la atención futura (decisión 10)")
                .isInstanceOf(CitaAtendidaEnElFuturoException.class);
        assertThat(escenario.cita().getEstado()).isEqualTo(EstadoCita.SIN_CONFIRMAR);
        afirmarQueNoGuardo();
    }

    @Test
    @DisplayName("el cambio de estado rechaza CANCELADA y remite a la operación de cancelación")
    void cambiarEstado_rechazaCanceladaPorqueLaCancelacionTieneSuPropioVerbo() {
        var escenario = escenario(EstadoCita.SIN_CONFIRMAR);
        alojarLaCita(escenario);

        assertThatThrownBy(() -> citaService.cambiarEstado(CITA_ID, actor("ADMIN"),
                EstadoCita.CANCELADA))
                .as("cancelar exige un motivo que el cambio de estado no tiene")
                .isInstanceOf(CancelacionPorCambioDeEstadoException.class);
        assertThat(escenario.cita().getEstado()).isEqualTo(EstadoCita.SIN_CONFIRMAR);
        assertThat(escenario.cita().getMotivoCancelacion()).isNull();
        assertThat(escenario.cita().getCanceladaEn()).isNull();
        assertThat(escenario.cita().getCanceladaPor()).isNull();
        afirmarQueNoGuardo();
    }

    @Test
    @DisplayName("el cambio de estado rechaza cualquier arista sobre una cita terminal, sin tocar la fila")
    void cambiarEstado_rechazaCualquierCambioSobreUnaCitaTerminal() {
        for (EstadoCita terminal : List.of(EstadoCita.ATENDIDA, EstadoCita.NO_ASISTIO,
                EstadoCita.CANCELADA, EstadoCita.REAGENDADA)) {
            var escenario = escenario(terminal);
            alojarLaCita(escenario);

            assertThatThrownBy(() -> citaService.cambiarEstado(CITA_ID, actor("ADMIN"),
                    EstadoCita.CONFIRMADA))
                    .as("una cita en %s ya ocurrió y no se reescribe", terminal)
                    .isInstanceOf(TransicionDeEstadoNoPermitidaException.class);
            assertThat(escenario.cita().getEstado()).isEqualTo(terminal);
        }
        afirmarQueNoGuardo();
    }

    @Test
    @DisplayName("una cita de ayer se marca atendida hoy sin reabrir las reglas del agendamiento")
    void cambiarEstado_marcaAtendidaUnaCitaDeAyerSinReabrirElAgendamiento() {
        var escenario = escenarioEn(EstadoCita.CONFIRMADA, PASADA);
        alojarLaCita(escenario);
        when(citaRepository.save(any(Cita.class))).thenAnswer(invocacion -> invocacion.getArgument(0));

        var actualizada = citaService.cambiarEstado(CITA_ID, actor("RECEPCIONISTA"),
                EstadoCita.ATENDIDA);

        assertThat(actualizada.estado()).isEqualTo(EstadoCita.ATENDIDA);
        assertThat(actualizada.fechaHora().toInstant())
                .as("cerrar la atención no mueve el instante agendado")
                .isEqualTo(PASADA.toInstant());
        verifyNoInteractions(horarioMedicoRepository);
        verify(citaRepository, never()).contarCitasVivasSolapadas(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("una cita de hoy que ya empezó se marca atendida")
    void cambiarEstado_marcaAtendidaUnaCitaDeHoyQueYaEmpezo() {
        var escenario = escenarioEn(EstadoCita.CONFIRMADA, yaEmpezo());
        alojarLaCita(escenario);
        when(citaRepository.save(any(Cita.class))).thenAnswer(invocacion -> invocacion.getArgument(0));

        assertThat(citaService.cambiarEstado(CITA_ID, actor("RECEPCIONISTA"), EstadoCita.ATENDIDA)
                .estado()).isEqualTo(EstadoCita.ATENDIDA);
    }

    @Test
    @DisplayName("una cita de hoy cuya hora todavía no llegó no se marca atendida: 409 y la fila no cambia")
    void cambiarEstado_rechazaAtendidaDeUnaCitaDeHoyQueTodaviaNoEmpieza() {
        var escenario = escenarioEn(EstadoCita.CONFIRMADA, porEmpezar());
        alojarLaCita(escenario);

        assertThatThrownBy(() -> citaService.cambiarEstado(CITA_ID, actor("RECEPCIONISTA"),
                EstadoCita.ATENDIDA))
                .as("la comparación es contra el instante de inicio, no contra el día")
                .isInstanceOf(CitaAtendidaEnElFuturoException.class)
                .hasMessageContaining("todavía no ha empezado")
                .hasMessageNotContaining(escenario.paciente().getNombre())
                .hasMessageNotContaining(MOTIVO);
        assertThat(escenario.cita().getEstado())
                .as("un rechazo no puede dejar la cita marcada como atendida")
                .isEqualTo(EstadoCita.CONFIRMADA);
        afirmarQueNoGuardo();
    }

    @Test
    @DisplayName("una cita de mañana no se marca atendida")
    void cambiarEstado_rechazaAtendidaDeUnaCitaDeManana() {
        var escenario = escenario(EstadoCita.CONFIRMADA);
        alojarLaCita(escenario);

        assertThatThrownBy(() -> citaService.cambiarEstado(CITA_ID, actor("ADMIN"),
                EstadoCita.ATENDIDA))
                .isInstanceOf(CitaAtendidaEnElFuturoException.class);
        assertThat(escenario.cita().getEstado()).isEqualTo(EstadoCita.CONFIRMADA);
        afirmarQueNoGuardo();
    }

    @Test
    @DisplayName("NO_ASISTIO y la cancelación siguen disponibles en una cita que no ha llegado")
    void cambiarEstado_permiteNoAsistioYCancelarUnaCitaFutura() {
        var noAsistio = escenario(EstadoCita.CONFIRMADA);
        alojarLaCita(noAsistio);
        when(citaRepository.save(any(Cita.class))).thenAnswer(invocacion -> invocacion.getArgument(0));

        assertThat(citaService.cambiarEstado(CITA_ID, actor("RECEPCIONISTA"), EstadoCita.NO_ASISTIO)
                .estado())
                .as("no presentarse decide algo de una cita que puede no haber empezado")
                .isEqualTo(EstadoCita.NO_ASISTIO);

        var cancelada = escenario(EstadoCita.CONFIRMADA);
        alojarLaCita(cancelada);
        assertThat(citaService.cancelar(CITA_ID, actor("RECEPCIONISTA"), MOTIVO_CANCELACION).estado())
                .isEqualTo(EstadoCita.CANCELADA);
    }

    // ─────────────────────────────────────────
    // Cancelación
    // ─────────────────────────────────────────

    @Test
    @DisplayName("la cancelación escribe su motivo, la fecha y la categoría sin tocar el motivo clínico")
    void cancelar_escribeElMotivoPropioLaFechaYLaCategoriaSinTocarElMotivoClinico() {
        var escenario = escenario(EstadoCita.CONFIRMADA);
        alojarLaCita(escenario);
        when(citaRepository.save(any(Cita.class))).thenAnswer(invocacion -> invocacion.getArgument(0));

        var cancelada = citaService.cancelar(CITA_ID, actor("RECEPCIONISTA"), MOTIVO_CANCELACION);

        assertThat(cancelada.estado()).isEqualTo(EstadoCita.CANCELADA);
        assertThat(cancelada.motivoCancelacion()).isEqualTo(MOTIVO_CANCELACION);
        assertThat(cancelada.canceladaEn()).isNotNull();
        assertThat(cancelada.canceladaPor()).isEqualTo(CanceladaPor.RECEPCIONISTA);
        assertThat(cancelada.motivo())
                .as("el motivo de la consulta es dato clínico y la cancelación no lo reescribe")
                .isEqualTo(MOTIVO);
    }

    @Test
    @DisplayName("la categoría de la cancelación sale del rol del token, no del cuerpo")
    void cancelar_tomaLaCategoriaDelRolDelToken() {
        for (String rol : List.of("PACIENTE", "ADMIN", "MEDICO", "RECEPCIONISTA")) {
            var escenario = escenario(EstadoCita.SIN_CONFIRMAR);
            alojarLaCita(escenario);
            if (ROL_MEDICO.equals(rol)) {
                alojarElVinculoDelMedico();
            }
            when(citaRepository.save(any(Cita.class)))
                    .thenAnswer(invocacion -> invocacion.getArgument(0));

            var cancelada = citaService.cancelar(CITA_ID, actor(rol), MOTIVO_CANCELACION);

            assertThat(cancelada.canceladaPor().name())
                    .as("la fila guarda el papel real de quien canceló, no un ADMIN que lo absorba")
                    .isEqualTo(rol);
        }
    }

    @Test
    @DisplayName("la cancelación rechaza una cita terminal, sin guardar")
    void cancelar_rechazaUnaCitaTerminalSinGuardar() {
        for (EstadoCita terminal : List.of(EstadoCita.ATENDIDA, EstadoCita.NO_ASISTIO,
                EstadoCita.CANCELADA, EstadoCita.REAGENDADA)) {
            var escenario = escenario(terminal);
            alojarLaCita(escenario);

            assertThatThrownBy(() -> citaService.cancelar(CITA_ID, actor("ADMIN"),
                    MOTIVO_CANCELACION))
                    .as("una cita en %s ya terminó su ciclo", terminal)
                    .isInstanceOf(TransicionDeEstadoNoPermitidaException.class);
            assertThat(escenario.cita().getEstado()).isEqualTo(terminal);
        }
        afirmarQueNoGuardo();
    }

    // ─────────────────────────────────────────
    // Reprogramación
    // ─────────────────────────────────────────

    @Test
    @DisplayName("la reprogramación crea la cita nueva enlazada y deja la original reagendada sin moverla")
    void reprogramar_creaLaCitaNuevaEnlazadaYDejaLaOriginalReagendadaSinMoverSusDatos() {
        var escenario = escenario(EstadoCita.SIN_CONFIRMAR);
        var nuevoConsultorio = consultorio(escenario.organizacion(), CONSULTORIO_NUEVO_ID, true);
        var nuevaFecha = FUTURA.plusHours(2);
        alojarLaCita(escenario);
        when(consultorioRepository.buscarPorIdYOrganizacion(CONSULTORIO_NUEVO_ID, ORGANIZACION_ID))
                .thenReturn(Optional.of(nuevoConsultorio));
        alojarElHorario(escenario);
        alojarAgendaLibre(CITA_ID);
        alojarLosGuardados();

        var nueva = citaService.reprogramar(CITA_ID, actor("ADMIN"), nuevaFecha,
                CONSULTORIO_NUEVO_ID);

        assertThat(nueva.citaOrigenId())
                .as("la cita nueva apunta a la que reemplaza: el historial es una cadena")
                .isEqualTo(CITA_ID);
        assertThat(nueva.pacienteId()).isEqualTo(PACIENTE_ID);
        assertThat(nueva.medicoId()).isEqualTo(MEDICO_ID);
        assertThat(nueva.consultorioId()).isEqualTo(CONSULTORIO_NUEVO_ID);
        assertThat(nueva.fechaHora().toInstant()).isEqualTo(nuevaFecha.toInstant());
        assertThat(nueva.duracionMin()).isEqualTo(DURACION_DEL_BLOQUE);
        assertThat(nueva.motivo()).isEqualTo(MOTIVO);
        assertThat(nueva.estado()).isEqualTo(EstadoCita.SIN_CONFIRMAR);

        var original = escenario.cita();
        assertThat(original.getEstado()).isEqualTo(EstadoCita.REAGENDADA);
        assertThat(original.getFechaHora().toInstant())
                .as("la cita original conserva la fecha que ocurrió")
                .isEqualTo(FUTURA.toInstant());
        assertThat(original.getConsultorio()).isSameAs(escenario.consultorio());
        assertThat(original.getMedico()).isSameAs(escenario.medico());
        verify(citaRepository).save(original);
        verify(citaRepository).saveAndFlush(any(Cita.class));
        verify(citaRepository).contarCitasVivasSolapadas(MEDICO_ID, ORGANIZACION_ID, nuevaFecha,
                nuevaFecha.plusMinutes(DURACION_DEL_BLOQUE), CITA_ID);
    }

    @Test
    @DisplayName("la reprogramación de una cita terminal crea la nueva y deja la original intacta")
    void reprogramar_dejaIntactaUnaOriginalYaTerminal() {
        for (EstadoCita terminal : List.of(EstadoCita.ATENDIDA, EstadoCita.NO_ASISTIO)) {
            var escenario = escenario(terminal);
            var nuevoConsultorio = consultorio(escenario.organizacion(), CONSULTORIO_NUEVO_ID, true);
            alojarLaCita(escenario);
            when(consultorioRepository.buscarPorIdYOrganizacion(CONSULTORIO_NUEVO_ID,
                    ORGANIZACION_ID)).thenReturn(Optional.of(nuevoConsultorio));
            alojarElHorario(escenario);
            alojarAgendaLibre(CITA_ID);
            alojarElGuardadoDeLaCitaNueva();

            var nueva = citaService.reprogramar(CITA_ID, actor("ADMIN"), FUTURA.plusHours(2),
                    CONSULTORIO_NUEVO_ID);

            assertThat(nueva.citaOrigenId()).isEqualTo(CITA_ID);
            assertThat(escenario.cita().getEstado())
                    .as("una cita en %s ya ocurrió: su estado no se reescribe", terminal)
                    .isEqualTo(terminal);
            assertThat(escenario.cita().getFechaHora().toInstant()).isEqualTo(FUTURA.toInstant());
            verify(citaRepository, never()).save(escenario.cita());
            verify(citaRepository, never()).saveAndFlush(escenario.cita());
        }
    }

    @Test
    @DisplayName("la reprogramación rechaza una cita cancelada o ya reagendada, sin guardar")
    void reprogramar_rechazaUnaCitaCanceladaOReagendadaSinGuardar() {
        for (EstadoCita muerta : List.of(EstadoCita.CANCELADA, EstadoCita.REAGENDADA)) {
            var escenario = escenario(muerta);
            alojarLaCita(escenario);

            assertThatThrownBy(() -> citaService.reprogramar(CITA_ID, actor("ADMIN"),
                    FUTURA.plusHours(2), CONSULTORIO_NUEVO_ID))
                    .as("una cita en %s no tiene continuación: la viva es otra o ninguna", muerta)
                    .isInstanceOf(TransicionDeEstadoNoPermitidaException.class);
            assertThat(escenario.cita().getEstado()).isEqualTo(muerta);
        }
        afirmarQueNoGuardo();
    }

    @Test
    @DisplayName("la reprogramación rechaza una fecha que no es futura, sin guardar")
    void reprogramar_rechazaUnaFechaQueNoEsFuturaSinGuardar() {
        var escenario = escenario(EstadoCita.CONFIRMADA);
        var nuevoConsultorio = consultorio(escenario.organizacion(), CONSULTORIO_NUEVO_ID, true);
        alojarLaCita(escenario);
        when(consultorioRepository.buscarPorIdYOrganizacion(CONSULTORIO_NUEVO_ID, ORGANIZACION_ID))
                .thenReturn(Optional.of(nuevoConsultorio));

        assertThatThrownBy(() -> citaService.reprogramar(CITA_ID, actor("ADMIN"), PASADA,
                CONSULTORIO_NUEVO_ID))
                .as("reprogramar fija una fecha nueva, así que la fecha vuelve a validarse")
                .isInstanceOf(CitaEnElPasadoException.class);
        assertThat(escenario.cita().getEstado()).isEqualTo(EstadoCita.CONFIRMADA);
        afirmarQueNoGuardo();
    }

    @Test
    @DisplayName("la reprogramación rechaza el solapamiento con otra cita viva, sin guardar")
    void reprogramar_rechazaElSolapamientoConOtraCitaVivaSinGuardar() {
        var escenario = escenario(EstadoCita.CONFIRMADA);
        var nuevoConsultorio = consultorio(escenario.organizacion(), CONSULTORIO_NUEVO_ID, true);
        alojarLaCita(escenario);
        when(consultorioRepository.buscarPorIdYOrganizacion(CONSULTORIO_NUEVO_ID, ORGANIZACION_ID))
                .thenReturn(Optional.of(nuevoConsultorio));
        alojarElHorario(escenario);
        alojarAgendaLibre(null);

        assertThatThrownBy(() -> citaService.reprogramar(CITA_ID, actor("ADMIN"), FUTURA.plusHours(2),
                CONSULTORIO_NUEVO_ID))
                .isInstanceOf(SolapamientoDeCitasException.class);
        assertThat(escenario.cita().getEstado()).isEqualTo(EstadoCita.CONFIRMADA);
        afirmarQueNoGuardo();
    }

    // ─────────────────────────────────────────
    // Consultas
    // ─────────────────────────────────────────

    @Test
    @DisplayName("la consulta por id devuelve la cita de la propia organización")
    void buscarPorId_devuelveLaCitaDeLaPropiaOrganizacion() {
        var escenario = escenario(EstadoCita.CONFIRMADA);
        alojarLaCita(escenario);

        var encontrada = citaService.buscarPorId(CITA_ID, actor("ADMIN"));

        assertThat(encontrada.id()).isEqualTo(CITA_ID);
        assertThat(encontrada.estado()).isEqualTo(EstadoCita.CONFIRMADA);
        verify(citaRepository).buscarPorIdYOrganizacion(CITA_ID, ORGANIZACION_ID);
    }

    @Test
    @DisplayName("la consulta por id responde 404 a una cita de otra organización")
    void buscarPorId_respondeComoInexistenteUnaCitaDeOtraOrganizacion() {
        when(citaRepository.buscarPorIdYOrganizacion(CITA_ID, ORGANIZACION_ID))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> citaService.buscarPorId(CITA_ID, actor("MEDICO")))
                .as("un id ajeno y uno inexistente producen la misma respuesta")
                .isInstanceOf(ResourceNotFoundException.class);
        verify(citaRepository).buscarPorIdYOrganizacion(CITA_ID, ORGANIZACION_ID);
    }

    @Test
    @DisplayName("la agenda del médico se lee acotada a la organización del token")
    void listarPorMedicoYRango_devuelveLaAgendaDelMedico() {
        var escenario = escenario(EstadoCita.CONFIRMADA);
        var desde = FUTURA.minusDays(1);
        var hasta = FUTURA.plusDays(1);
        when(medicoRepository.buscarPorIdYOrganizacion(MEDICO_ID, ORGANIZACION_ID))
                .thenReturn(Optional.of(escenario.medico()));
        alojarElVinculoDelMedico();
        when(citaRepository.listarPorMedicoYRango(MEDICO_ID, ORGANIZACION_ID, desde, hasta))
                .thenReturn(List.of(escenario.cita()));

        var agenda = citaService.listarPorMedicoYRango(MEDICO_ID, actor("MEDICO"), desde, hasta);

        assertThat(agenda).extracting(CitaResponse::id).containsExactly(CITA_ID);
    }

    @Test
    @DisplayName("la agenda de un médico inexistente responde 404 y no consulta las citas")
    void listarPorMedicoYRango_rechazaUnMedicoInexistente() {
        when(medicoRepository.buscarPorIdYOrganizacion(MEDICO_ID, ORGANIZACION_ID))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> citaService.listarPorMedicoYRango(MEDICO_ID, actor("ADMIN"),
                FUTURA.minusDays(1), FUTURA.plusDays(1)))
                .as("una agenda vacía ocultaría que el médico pedido no existe")
                .isInstanceOf(ResourceNotFoundException.class);
        verify(citaRepository, never()).listarPorMedicoYRango(any(), any(), any(), any());
    }

    @Test
    @DisplayName("la agenda rechaza el rango invertido y el vacío, sin resolver al médico")
    void listarPorMedicoYRango_rechazaUnRangoInvertidoOVacio() {
        var hasta = FUTURA.plusDays(1);

        assertThatThrownBy(() -> citaService.listarPorMedicoYRango(MEDICO_ID, actor("ADMIN"), hasta,
                FUTURA))
                .as("desde posterior a hasta no puede devolver una agenda")
                .isInstanceOf(RangoDeAgendaInvalidoException.class)
                .hasMessageContaining(hasta.toString())
                .hasMessageContaining(FUTURA.toString());
        assertThatThrownBy(() -> citaService.listarPorMedicoYRango(MEDICO_ID, actor("ADMIN"), FUTURA,
                FUTURA))
                .as("un rango semiabierto con los dos extremos iguales está vacío")
                .isInstanceOf(RangoDeAgendaInvalidoException.class);
        verifyNoInteractions(medicoRepository, citaRepository);
    }

    @Test
    @DisplayName("un rol sin categoría de cancelación no persiste nada y responde como permiso denegado")
    void cancelar_rechazaUnRolSinCategoriaDeCancelacionSinGuardar() {
        var escenario = escenario(EstadoCita.CONFIRMADA);
        alojarLaCita(escenario);

        assertThatThrownBy(() -> citaService.cancelar(CITA_ID, actor("ENFERMERO"),
                MOTIVO_CANCELACION))
                .as("la fila dice el papel real de quien canceló, así que un rol sin categoría no la escribe")
                .isInstanceOf(AccessDeniedException.class);
        assertThat(escenario.cita().getEstado()).isEqualTo(EstadoCita.CONFIRMADA);
        assertThat(escenario.cita().getMotivoCancelacion()).isNull();
        assertThat(escenario.cita().getCanceladaPor()).isNull();
        afirmarQueNoGuardo();
    }

    // ─────────────────────────────────────────
    // Zona horaria de la clínica
    // ─────────────────────────────────────────

    @Test
    @DisplayName("la franja se interpreta en la zona de la clínica y respeta su horario de verano")
    void laFranjaSeInterpretaEnLaZonaDeLaClinicaConHorarioDeVerano() {
        var servicioEnNuevaYork = servicioEnLaZona(ZONA_CON_HORARIO_DE_VERANO);
        var escenario = escenario(EstadoCita.SIN_CONFIRMAR);
        alojarRecursos(escenario);
        // Miércoles 09:00–10:00 hora de Nueva York. Los tres instantes de esta prueba caen en miércoles
        // en esa zona, así que un solo bloque discrimina las tres respuestas.
        alojarElBloque(escenario.medico(), (short) 3, LocalTime.of(9, 0), LocalTime.of(10, 0));
        alojarAgendaLibre(NINGUNA_CITA);
        when(citaRepository.saveAndFlush(any(Cita.class)))
                .thenAnswer(invocacion -> citaNuevaPersistida(invocacion.getArgument(0)));

        var verano = OffsetDateTime.parse("2030-07-10T13:30:00Z");
        var creadaEnVerano = servicioEnNuevaYork.crear(ORGANIZACION_ID, actor("ADMIN"), PACIENTE_ID,
                MEDICO_ID, CONSULTORIO_ID, verano, MOTIVO);
        assertThat(creadaEnVerano.fechaHora().toInstant())
                .as("13:30Z son las 09:30 en Nueva York en julio, dentro del bloque")
                .isEqualTo(verano.toInstant());

        var invierno = OffsetDateTime.parse("2030-01-09T14:30:00Z");
        servicioEnNuevaYork.crear(ORGANIZACION_ID, actor("ADMIN"), PACIENTE_ID, MEDICO_ID,
                CONSULTORIO_ID, invierno, MOTIVO);

        var antesDelBloqueEnInvierno = OffsetDateTime.parse("2030-01-09T13:30:00Z");
        assertThatThrownBy(() -> servicioEnNuevaYork.crear(ORGANIZACION_ID, actor("ADMIN"),
                PACIENTE_ID, MEDICO_ID, CONSULTORIO_ID, antesDelBloqueEnInvierno, MOTIVO))
                .as("13:30Z son las 08:30 en Nueva York en enero: la misma hora UTC, fuera del bloque")
                .isInstanceOf(CitaFueraDeHorarioException.class);
    }

    /**
     * El mismo reloj, dos instantes que la zona de la clínica separa: 10:00 y 04:00 locales. Fija que la
     * franja se juzga en la zona declarada por el servicio y no en la de la máquina: con el andamiaje
     * anterior el servicio quedaba en {@code ZoneId.systemDefault()} y el caso fallaba en un runner en UTC.
     */
    @Test
    @DisplayName("la franja se juzga en la zona de la clínica: 10:00 locales dentro, 04:00 locales fuera")
    void laFranjaSeJuzgaEnLaZonaDeLaClinicaYNoEnLaDeLaMaquina() {
        var escenario = escenario(EstadoCita.SIN_CONFIRMAR);
        alojarRecursos(escenario);
        alojarElHorario(escenario);
        alojarAgendaLibre(NINGUNA_CITA);
        when(citaRepository.saveAndFlush(any(Cita.class)))
                .thenAnswer(invocacion -> citaNuevaPersistida(invocacion.getArgument(0)));

        var diezEnLaClinica = FUTURA;
        var creada = citaService.crear(ORGANIZACION_ID, actor("ADMIN"), PACIENTE_ID, MEDICO_ID,
                CONSULTORIO_ID, diezEnLaClinica, MOTIVO);
        assertThat(creada.fechaHora().toInstant())
                .as("las 10:00 de %s caen dentro del bloque 09:00–13:00", ZONA_DE_LA_CLINICA)
                .isEqualTo(diezEnLaClinica.toInstant());

        var cuatroEnLaClinica = diezEnLaClinica.minusHours(6);
        assertThatThrownBy(() -> citaService.crear(ORGANIZACION_ID, actor("ADMIN"), PACIENTE_ID,
                MEDICO_ID, CONSULTORIO_ID, cuatroEnLaClinica, MOTIVO))
                .as("seis horas antes son las 04:00 de %s: fuera del bloque, aunque sea la misma hora UTC "
                        + "que un runner en UTC leería como 10:00", ZONA_DE_LA_CLINICA)
                .isInstanceOf(CitaFueraDeHorarioException.class);
    }

    /**
     * El caso fija la zona del despliegue en Tokio (UTC+9) mientras dura la prueba: las 10:00 de Tokio son la
     * 01:00Z y las 19:00 del día anterior en la clínica, así que la cita solo cae dentro del bloque si el
     * servicio tomó de verdad la zona del sistema como zona de la clínica. Sin esa fijación el caso pasaba
     * por coincidencia con la zona de la máquina, que es justo lo que se quitó de estas pruebas.
     */
    @Test
    @DisplayName("sin la propiedad, la franja se interpreta en la zona del despliegue, sea cual sea")
    void sinPropiedadLaFranjaSeInterpretaEnLaZonaDelSistema() {
        var zonaDelDespliegue = TimeZone.getDefault();
        var zonaFijada = ZoneId.of("Asia/Tokyo");
        TimeZone.setDefault(TimeZone.getTimeZone(zonaFijada));
        try {
            var servicioSinPropiedad = servicioConEntorno(entorno -> { });
            var escenario = escenario(EstadoCita.SIN_CONFIRMAR);
            alojarRecursos(escenario);
            var enLaZonaDelSistema = LocalDate.now(zonaFijada).plusDays(7).atTime(10, 0)
                    .atZone(zonaFijada).toOffsetDateTime();
            alojarElBloque(escenario.medico(),
                    (short) (enLaZonaDelSistema.toLocalDate().getDayOfWeek().getValue() % 7), APERTURA,
                    CIERRE);
            alojarAgendaLibre(NINGUNA_CITA);
            when(citaRepository.saveAndFlush(any(Cita.class)))
                    .thenAnswer(invocacion -> citaNuevaPersistida(invocacion.getArgument(0)));

            var creada = servicioSinPropiedad.crear(ORGANIZACION_ID, actor("ADMIN"), PACIENTE_ID,
                    MEDICO_ID, CONSULTORIO_ID, enLaZonaDelSistema, MOTIVO);

            assertThat(creada.fechaHora().toInstant())
                    .as("10:00 del despliegue caen dentro del bloque 09:00–13:00 de esa misma zona")
                    .isEqualTo(enLaZonaDelSistema.toInstant());
        } finally {
            TimeZone.setDefault(zonaDelDespliegue);
        }
    }

    @Test
    @DisplayName("una zona horaria inválida o en blanco aborta la construcción: el arranque falla")
    void unaZonaHorariaInvalidaAbortaElArranque() {
        assertThatThrownBy(() -> servicioEnLaZona("Marte/Olimpo"))
                .as("una errata no puede degradar en silencio a UTC")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(CitaService.PROPIEDAD_ZONA_HORARIA)
                .hasMessageContaining("Marte/Olimpo");
        assertThatThrownBy(() -> servicioEnLaZona("   "))
                .as("una propiedad presente y en blanco es una configuración que nadie quiso")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(CitaService.PROPIEDAD_ZONA_HORARIA);
    }

    // ─────────────────────────────────────────
    // Propiedad de la agenda
    // ─────────────────────────────────────────

    @Test
    @DisplayName("un médico no agenda en la agenda de un colega, sin guardar")
    void crear_rechazaElMedicoIdDeOtroMedicoSinGuardar() {
        var escenario = escenarioDeOtroMedico(EstadoCita.SIN_CONFIRMAR);
        alojarRecursosDelMedico(escenario);
        alojarElVinculoDelMedico();

        assertThatThrownBy(() -> citaService.crear(ORGANIZACION_ID, actor(ROL_MEDICO), PACIENTE_ID,
                OTRO_MEDICO_ID, CONSULTORIO_ID, FUTURA, MOTIVO))
                .as("el rol del token no dice de quién es la agenda: el cuerpo no puede elegir otro médico")
                .isInstanceOf(AgendaDeOtroMedicoException.class)
                .hasMessageContaining("su propia agenda");
        afirmarQueNoGuardo();
    }

    @Test
    @DisplayName("un médico agenda en su propia agenda")
    void crear_permiteAlMedicoAgendarEnSuPropiaAgenda() {
        var escenario = escenario(EstadoCita.SIN_CONFIRMAR);
        alojarRecursos(escenario);
        alojarElVinculoDelMedico();
        alojarElHorario(escenario);
        alojarAgendaLibre(NINGUNA_CITA);
        when(citaRepository.saveAndFlush(any(Cita.class)))
                .thenAnswer(invocacion -> citaNuevaPersistida(invocacion.getArgument(0)));

        var creada = citaService.crear(ORGANIZACION_ID, actor(ROL_MEDICO), PACIENTE_ID, MEDICO_ID,
                CONSULTORIO_ID, FUTURA, MOTIVO);

        assertThat(creada.medicoId()).isEqualTo(MEDICO_ID);
        verify(citaRepository).saveAndFlush(any(Cita.class));
    }

    @Test
    @DisplayName("ADMIN y RECEPCIONISTA agendan en la agenda de cualquier médico, sin resolver vínculo")
    void crear_permiteALosRolesDeMostradorAgendarEnLaAgendaDeCualquierMedico() {
        for (String rol : List.of("ADMIN", "RECEPCIONISTA")) {
            var escenario = escenarioDeOtroMedico(EstadoCita.SIN_CONFIRMAR);
            alojarRecursosDelMedico(escenario);
            when(consultorioRepository.buscarPorIdYOrganizacion(CONSULTORIO_ID, ORGANIZACION_ID))
                    .thenReturn(Optional.of(escenario.consultorio()));
            alojarElHorarioDelMedico(escenario.medico());
            alojarAgendaLibre(NINGUNA_CITA);
            when(citaRepository.saveAndFlush(any(Cita.class)))
                    .thenAnswer(invocacion -> citaNuevaPersistida(invocacion.getArgument(0)));

            var creada = citaService.crear(ORGANIZACION_ID, actor(rol), PACIENTE_ID, OTRO_MEDICO_ID,
                    CONSULTORIO_ID, FUTURA, MOTIVO);

            assertThat(creada.medicoId())
                    .as("%s opera la agenda completa de su organización", rol)
                    .isEqualTo(OTRO_MEDICO_ID);
        }
        verifyNoInteractions(usuarioRepository);
    }

    @Test
    @DisplayName("un médico sin vínculo con ningún médico responde 403 con su propio mensaje")
    void crear_rechazaAlMedicoSinVinculoConSuPropioMensaje() {
        var escenario = escenario(EstadoCita.SIN_CONFIRMAR);
        when(organizacionRepository.findById(ORGANIZACION_ID))
                .thenReturn(Optional.of(escenario.organizacion()));
        when(pacienteRepository.buscarPorIdYOrganizacion(PACIENTE_ID, ORGANIZACION_ID))
                .thenReturn(Optional.of(escenario.paciente()));
        when(medicoRepository.buscarPorIdYOrganizacion(MEDICO_ID, ORGANIZACION_ID))
                .thenReturn(Optional.of(escenario.medico()));
        when(usuarioRepository.buscarMedicoIdDeLaCuentaAutenticada(USUARIO_ID, ORGANIZACION_ID))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> citaService.crear(ORGANIZACION_ID, actor(ROL_MEDICO), PACIENTE_ID,
                MEDICO_ID, CONSULTORIO_ID, FUTURA, MOTIVO))
                .as("sin vínculo no hay agenda propia, y conceder cualquiera sería peor que denegar")
                .isInstanceOf(AgendaDeOtroMedicoException.class)
                .hasMessageContaining("vinculada");
        afirmarQueNoGuardo();
    }

    @Test
    @DisplayName("un médico no lee la agenda de un colega, sin consultar las citas")
    void listarPorMedicoYRango_rechazaLaAgendaDeOtroMedicoSinListarCitas() {
        var escenario = escenarioDeOtroMedico(EstadoCita.CONFIRMADA);
        when(medicoRepository.buscarPorIdYOrganizacion(OTRO_MEDICO_ID, ORGANIZACION_ID))
                .thenReturn(Optional.of(escenario.medico()));
        alojarElVinculoDelMedico();

        assertThatThrownBy(() -> citaService.listarPorMedicoYRango(OTRO_MEDICO_ID,
                actor(ROL_MEDICO), FUTURA.minusDays(1), FUTURA.plusDays(1)))
                .as("un médico que lee otra agenda ve la consulta de un paciente que no atiende")
                .isInstanceOf(AgendaDeOtroMedicoException.class);
        verify(citaRepository, never()).listarPorMedicoYRango(any(), any(), any(), any());
    }

    @Test
    @DisplayName("un médico lee la cita de su propia agenda")
    void buscarPorId_permiteAlMedicoLeerSuPropiaCita() {
        var escenario = escenario(EstadoCita.CONFIRMADA);
        alojarLaCita(escenario);
        alojarElVinculoDelMedico();

        var encontrada = citaService.buscarPorId(CITA_ID, actor(ROL_MEDICO));

        assertThat(encontrada.medicoId()).isEqualTo(MEDICO_ID);
    }

    @Test
    @DisplayName("un médico no lee la cita de un colega, sin tocar la fila")
    void buscarPorId_rechazaLaCitaDeOtroMedicoSinGuardar() {
        var escenario = escenarioDeOtroMedico(EstadoCita.CONFIRMADA);
        alojarLaCita(escenario);
        alojarElVinculoDelMedico();

        assertThatThrownBy(() -> citaService.buscarPorId(CITA_ID, actor(ROL_MEDICO)))
                .as("la cita existe en la organización; lo que falta es el permiso sobre ella")
                .isInstanceOf(AgendaDeOtroMedicoException.class);
        afirmarQueNoGuardo();
    }

    @Test
    @DisplayName("un médico no cambia el estado ni cancela ni reprograma la cita de un colega, sin guardar")
    void losVerbosDelCiclo_rechazanLaCitaDeOtroMedicoSinGuardar() {
        var cambiarEstado = escenarioDeOtroMedico(EstadoCita.SIN_CONFIRMAR);
        alojarLaCita(cambiarEstado);
        alojarElVinculoDelMedico();
        assertThatThrownBy(() -> citaService.cambiarEstado(CITA_ID, actor(ROL_MEDICO),
                EstadoCita.CONFIRMADA))
                .as("cerrar la consulta de un colega no es parte de su propia agenda")
                .isInstanceOf(AgendaDeOtroMedicoException.class);

        var cancelar = escenarioDeOtroMedico(EstadoCita.CONFIRMADA);
        alojarLaCita(cancelar);
        assertThatThrownBy(() -> citaService.cancelar(CITA_ID, actor(ROL_MEDICO),
                MOTIVO_CANCELACION))
                .as("cancelar deja la fila con la categoría del papel que lo hizo: tampoco se delega")
                .isInstanceOf(AgendaDeOtroMedicoException.class);
        assertThat(cancelar.cita().getEstado()).isEqualTo(EstadoCita.CONFIRMADA);
        assertThat(cancelar.cita().getMotivoCancelacion()).isNull();

        var reprogramar = escenarioDeOtroMedico(EstadoCita.CONFIRMADA);
        alojarLaCita(reprogramar);
        assertThatThrownBy(() -> citaService.reprogramar(CITA_ID, actor(ROL_MEDICO),
                FUTURA.plusHours(2), CONSULTORIO_NUEVO_ID))
                .as("reprogramar crea una cita en la agenda del colega")
                .isInstanceOf(AgendaDeOtroMedicoException.class);
        assertThat(reprogramar.cita().getEstado()).isEqualTo(EstadoCita.CONFIRMADA);

        afirmarQueNoGuardo();
        verifyNoInteractions(consultorioRepository, horarioMedicoRepository);
    }

    @Test
    @DisplayName("el médico registra la atención: marca su cita como ATENDIDA y como NO_ASISTIO")
    void cambiarEstado_permiteAlMedicoRegistrarLaAtencion() {
        var confirmada = escenarioEn(EstadoCita.CONFIRMADA, yaEmpezo());
        alojarLaCita(confirmada);
        alojarElVinculoDelMedico();
        when(citaRepository.save(any(Cita.class)))
                .thenAnswer(invocacion -> invocacion.getArgument(0));
        assertThat(citaService.cambiarEstado(CITA_ID, actor(ROL_MEDICO), EstadoCita.ATENDIDA).estado())
                .as("cerrar la consulta que atendió es exactamente lo que la agenda del médico registra")
                .isEqualTo(EstadoCita.ATENDIDA);

        var sinConfirmar = escenario(EstadoCita.SIN_CONFIRMAR);
        alojarLaCita(sinConfirmar);
        assertThat(citaService.cambiarEstado(CITA_ID, actor(ROL_MEDICO), EstadoCita.NO_ASISTIO).estado())
                .as("dejar constancia de que el paciente no llegó tampoco decide el ciclo")
                .isEqualTo(EstadoCita.NO_ASISTIO);
    }

    @Test
    @DisplayName("el médico no confirma ni cancela su propia cita: lo que falta es el permiso, no la arista")
    void cambiarEstado_rechazaAlMedicoLosEstadosQueNoSonLaAtencion() {
        var confirmar = escenario(EstadoCita.SIN_CONFIRMAR);
        alojarLaCita(confirmar);
        alojarElVinculoDelMedico();

        assertThatThrownBy(() -> citaService.cambiarEstado(CITA_ID, actor(ROL_MEDICO),
                EstadoCita.CONFIRMADA))
                .as("confirmar la cita es de administración y recepción, no del médico que la atiende")
                .isInstanceOf(OperacionDeCitaNoPermitidaParaElRolException.class)
                .hasMessageContaining("solo registra la atención");
        var cancelar = escenario(EstadoCita.SIN_CONFIRMAR);
        alojarLaCita(cancelar);
        assertThatThrownBy(() -> citaService.cambiarEstado(CITA_ID, actor(ROL_MEDICO),
                EstadoCita.CANCELADA))
                .as("cancelar por el cambio de estado ya era 400; al médico se le niega antes por el rol")
                .isInstanceOf(OperacionDeCitaNoPermitidaParaElRolException.class)
                .hasMessageContaining("ATENDIDA");

        assertThat(confirmar.cita().getEstado()).isEqualTo(EstadoCita.SIN_CONFIRMAR);
        assertThat(cancelar.cita().getMotivoCancelacion()).isNull();
        afirmarQueNoGuardo();
    }

    @Test
    @DisplayName("ADMIN y RECEPCIONISTA leen y operan la cita de cualquier médico")
    void losVerbosDelCiclo_permitenALosRolesDeMostradorLaCitaDeCualquierMedico() {
        for (String rol : List.of("ADMIN", "RECEPCIONISTA")) {
            var lectura = escenarioDeOtroMedico(EstadoCita.CONFIRMADA);
            alojarLaCita(lectura);
            assertThat(citaService.buscarPorId(CITA_ID, actor(rol)).medicoId())
                    .as("%s ve la agenda completa de su organización", rol)
                    .isEqualTo(OTRO_MEDICO_ID);

            var cambio = escenarioDeOtroMedico(EstadoCita.SIN_CONFIRMAR);
            alojarLaCita(cambio);
            when(citaRepository.save(any(Cita.class)))
                    .thenAnswer(invocacion -> invocacion.getArgument(0));
            assertThat(citaService.cambiarEstado(CITA_ID, actor(rol), EstadoCita.CONFIRMADA).estado())
                    .isEqualTo(EstadoCita.CONFIRMADA);

            var cancelacion = escenarioDeOtroMedico(EstadoCita.CONFIRMADA);
            alojarLaCita(cancelacion);
            assertThat(citaService.cancelar(CITA_ID, actor(rol), MOTIVO_CANCELACION).estado())
                    .isEqualTo(EstadoCita.CANCELADA);

            var reprogramacion = escenarioDeOtroMedico(EstadoCita.CONFIRMADA);
            var nuevoConsultorio = consultorio(reprogramacion.organizacion(), CONSULTORIO_NUEVO_ID,
                    true);
            alojarLaCita(reprogramacion);
            when(consultorioRepository.buscarPorIdYOrganizacion(CONSULTORIO_NUEVO_ID,
                    ORGANIZACION_ID)).thenReturn(Optional.of(nuevoConsultorio));
            alojarElHorarioDelMedico(reprogramacion.medico());
            alojarAgendaLibre(CITA_ID);
            alojarLosGuardados();
            assertThat(citaService.reprogramar(CITA_ID, actor(rol), FUTURA.plusHours(2),
                    CONSULTORIO_NUEVO_ID).citaOrigenId()).isEqualTo(CITA_ID);
        }
        verifyNoInteractions(usuarioRepository);
    }

    @Test
    @DisplayName("el claim medicoId del token manda sobre el vínculo de la base")
    void exigirAgendaPropia_prefiereElClaimDelToken() {
        var escenario = escenario(EstadoCita.CONFIRMADA);
        alojarLaCita(escenario);

        var encontrada = citaService.buscarPorId(CITA_ID, actorConMedico(ROL_MEDICO, MEDICO_ID));

        assertThat(encontrada.medicoId()).isEqualTo(MEDICO_ID);
        verifyNoInteractions(usuarioRepository);
    }

    @Test
    @DisplayName("con claim, la agenda de otro médico sigue respondiendo 403 sin consultar la base")
    void exigirAgendaPropia_conClaimNoConsultaLaBaseYRechazaLaAgendaAjena() {
        var escenario = escenarioDeOtroMedico(EstadoCita.CONFIRMADA);
        alojarLaCita(escenario);

        assertThatThrownBy(() -> citaService.buscarPorId(CITA_ID,
                actorConMedico(ROL_MEDICO, MEDICO_ID)))
                .isInstanceOf(AgendaDeOtroMedicoException.class)
                .hasMessageContaining("su propia agenda");
        verifyNoInteractions(usuarioRepository);
    }

    // ─────────────────────────────────────────
    // Auxiliares
    // ─────────────────────────────────────────

    /** Piezas de una prueba, cada una con su identificador ya asignado como si estuviera persistida. */
    private record Escenario(Organizacion organizacion, Paciente paciente, Medico medico,
            Consultorio consultorio, Cita cita) {
    }

    private static AuthenticatedUser actor(String rol) {
        return new AuthenticatedUser(USUARIO_ID, "operador@dev-auth.local", rol, ORGANIZACION_ID, null);
    }

    private static AuthenticatedUser actorConMedico(String rol, UUID medicoId) {
        return new AuthenticatedUser(USUARIO_ID, "operador@dev-auth.local", rol, ORGANIZACION_ID,
                medicoId);
    }

    /**
     * Construye el servicio con la zona de la clínica indicada, como la resolvería el contenedor al
     * crear el bean: si la zona no es válida, la construcción falla y con ella el arranque.
     *
     * @param zona valor de la propiedad {@code app.citas.zona-horaria}
     * @return el servicio con esa zona
     */
    private CitaService servicioEnLaZona(String zona) {
        return servicioConEntorno(entornoDeLaZona -> when(entornoDeLaZona
                .getProperty(CitaService.PROPIEDAD_ZONA_HORARIA)).thenReturn(zona));
    }

    /**
     * Construye el servicio con un entorno propio, para las pruebas que necesitan otra configuración que
     * la declarada en {@link #declararLaZonaHorariaDeLaClinica()} o ninguna.
     *
     * @param configurarEntorno preparación del entorno antes de construir el servicio
     * @return el servicio construido con ese entorno
     */
    private CitaService servicioConEntorno(Consumer<Environment> configurarEntorno) {
        var entornoPropio = mock(Environment.class);
        configurarEntorno.accept(entornoPropio);
        return new CitaService(citaRepository, organizacionRepository, pacienteRepository,
                medicoRepository, consultorioRepository, horarioMedicoRepository,
                new MedicoDelActor(usuarioRepository), emisorDeAuditoria, entornoPropio);
    }

    private Escenario escenario(EstadoCita estado) {
        return escenario(estado, true, true, true);
    }

    private Escenario escenario(EstadoCita estado, boolean pacienteActivo, boolean medicoActivo,
            boolean consultorioActivo) {
        return escenarioEn(estado, FUTURA, pacienteActivo, medicoActivo, consultorioActivo);
    }

    private Escenario escenarioEn(EstadoCita estado, OffsetDateTime fechaHora) {
        return escenarioEn(estado, fechaHora, true, true, true);
    }

    private Escenario escenarioEn(EstadoCita estado, OffsetDateTime fechaHora, boolean pacienteActivo,
            boolean medicoActivo, boolean consultorioActivo) {
        var organizacion = organizacion(ORGANIZACION_ID);
        var paciente = paciente(organizacion, pacienteActivo);
        var consultorio = consultorio(organizacion, CONSULTORIO_ID, consultorioActivo);
        var medico = medico(organizacion, consultorio, medicoActivo);
        return new Escenario(organizacion, paciente, medico, consultorio,
                citaEn(estado, organizacion, paciente, medico, consultorio, fechaHora));
    }

    private static Organizacion organizacion(UUID id) {
        var espia = spy(new Organizacion("Clínica de pruebas", PlanTipo.SOLO, null));
        lenient().doReturn(id).when(espia).getId();
        return espia;
    }

    private static Paciente paciente(Organizacion organizacion, boolean activo) {
        var paciente = new Paciente(organizacion, "Paciente de pruebas", null, null, null, null, null);
        if (!activo) {
            paciente.desactivar();
        }
        var espia = spy(paciente);
        lenient().doReturn(PACIENTE_ID).when(espia).getId();
        return espia;
    }

    private static Consultorio consultorio(Organizacion organizacion, UUID id, boolean activo) {
        var consultorio = new Consultorio(organizacion, "Consultorio de pruebas", null, null);
        if (!activo) {
            consultorio.desactivar();
        }
        var espia = spy(consultorio);
        lenient().doReturn(id).when(espia).getId();
        return espia;
    }

    private Escenario escenarioDeOtroMedico(EstadoCita estado) {
        var organizacion = organizacion(ORGANIZACION_ID);
        var paciente = paciente(organizacion, true);
        var consultorio = consultorio(organizacion, CONSULTORIO_ID, true);
        var medico = medico(organizacion, consultorio, OTRO_MEDICO_ID, true);
        return new Escenario(organizacion, paciente, medico, consultorio,
                citaEn(estado, organizacion, paciente, medico, consultorio, FUTURA));
    }

    /**
     * Aloja los recursos que el alta resuelve antes de la guarda de propiedad: organización, paciente y
     * médico. El consultorio no se incluye porque la guarda lo corta antes de pedirlo.
     */
    private void alojarRecursosDelMedico(Escenario escenario) {
        when(organizacionRepository.findById(ORGANIZACION_ID))
                .thenReturn(Optional.of(escenario.organizacion()));
        when(pacienteRepository.buscarPorIdYOrganizacion(PACIENTE_ID, ORGANIZACION_ID))
                .thenReturn(Optional.of(escenario.paciente()));
        when(medicoRepository.buscarPorIdYOrganizacion(OTRO_MEDICO_ID, ORGANIZACION_ID))
                .thenReturn(Optional.of(escenario.medico()));
    }

    /**
     * Declara el vínculo del actor con el médico dueño de la cita de estas pruebas: el servicio lo lee
     * de {@code usuario.medico_id} por el {@code sub} del token, no de un claim de la petición.
     */
    private void alojarElVinculoDelMedico() {
        when(usuarioRepository.buscarMedicoIdDeLaCuentaAutenticada(USUARIO_ID, ORGANIZACION_ID))
                .thenReturn(Optional.of(MEDICO_ID));
    }

    private static Medico medico(Organizacion organizacion, Consultorio consultorio, boolean activo) {
        return medico(organizacion, consultorio, MEDICO_ID, activo);
    }

    private static Medico medico(Organizacion organizacion, Consultorio consultorio, UUID id,
            boolean activo) {
        var medico = new Medico(organizacion, consultorio, "Dra. de pruebas", null, null, null,
                new BigDecimal("600.00"));
        if (!activo) {
            medico.desactivar();
        }
        var espia = spy(medico);
        lenient().doReturn(id).when(espia).getId();
        return espia;
    }

    private void alojarElHorarioDelMedico(Medico medico) {
        var medicoId = medico.getId();
        var bloque = bloque(medico);
        when(horarioMedicoRepository.listarPorMedico(medicoId, ORGANIZACION_ID))
                .thenReturn(List.of(bloque));
    }

    private static HorarioMedico bloque(Medico medico) {
        return new HorarioMedico(medico, DIA, APERTURA, CIERRE, DURACION_DEL_BLOQUE);
    }

    private static HorarioMedico bloque(Medico medico, short dia, LocalTime inicio, LocalTime fin) {
        return new HorarioMedico(medico, dia, inicio, fin, DURACION_DEL_BLOQUE);
    }

    private void alojarElBloque(Medico medico, short dia, LocalTime inicio, LocalTime fin) {
        var medicoId = medico.getId();
        var horario = bloque(medico, dia, inicio, fin);
        when(horarioMedicoRepository.listarPorMedico(medicoId, ORGANIZACION_ID))
                .thenReturn(List.of(horario));
    }

    private static Cita citaEn(EstadoCita estado, Organizacion organizacion, Paciente paciente,
            Medico medico, Consultorio consultorio, OffsetDateTime fechaHora) {
        var cita = new Cita(organizacion, paciente, medico, consultorio, fechaHora,
                DURACION_DEL_BLOQUE, MOTIVO);
        switch (estado) {
            case SIN_CONFIRMAR -> {
                // La columna ya nace en este estado: no hay operación que aplicar.
            }
            case CONFIRMADA -> cita.confirmar();
            case ATENDIDA -> cita.marcarAtendida();
            case NO_ASISTIO -> cita.marcarNoAsistio();
            case CANCELADA -> cita.cancelar(MOTIVO_CANCELACION, fechaHora.minusDays(1),
                    CanceladaPor.ADMIN);
            case REAGENDADA -> cita.marcarReagendada();
        }
        var espia = spy(cita);
        lenient().doReturn(CITA_ID).when(espia).getId();
        return espia;
    }

    private void alojarRecursos(Escenario escenario) {
        when(organizacionRepository.findById(ORGANIZACION_ID))
                .thenReturn(Optional.of(escenario.organizacion()));
        when(pacienteRepository.buscarPorIdYOrganizacion(PACIENTE_ID, ORGANIZACION_ID))
                .thenReturn(Optional.of(escenario.paciente()));
        when(medicoRepository.buscarPorIdYOrganizacion(MEDICO_ID, ORGANIZACION_ID))
                .thenReturn(Optional.of(escenario.medico()));
        when(consultorioRepository.buscarPorIdYOrganizacion(CONSULTORIO_ID, ORGANIZACION_ID))
                .thenReturn(Optional.of(escenario.consultorio()));
    }

    private void alojarElHorario(Escenario escenario) {
        alojarElHorarioDelMedico(escenario.medico());
    }

    /** La reprogramación escribe dos veces: la original con {@code save} y la cita nueva con {@code saveAndFlush}. */
    private void alojarLosGuardados() {
        when(citaRepository.save(any(Cita.class))).thenAnswer(invocacion -> invocacion.getArgument(0));
        when(citaRepository.saveAndFlush(any(Cita.class)))
                .thenAnswer(invocacion -> citaNuevaPersistida(invocacion.getArgument(0)));
    }

    /** La reprogramación de una cita terminal solo guarda la nueva: la original no se reescribe. */
    private void alojarElGuardadoDeLaCitaNueva() {
        when(citaRepository.saveAndFlush(any(Cita.class)))
                .thenAnswer(invocacion -> citaNuevaPersistida(invocacion.getArgument(0)));
    }

    /**
     * Simula la identidad que asigna Hibernate al insertar: sin id, la auditoría no tendría sobre qué emitir
     * y la prueba dejaría un aviso provocado por su propio andamiaje.
     */
    private static Cita citaNuevaPersistida(Cita cita) {
        var espia = spy(cita);
        doReturn(CITA_NUEVA_ID).when(espia).getId();
        return espia;
    }

    /**
     * Prepara el conteo de solapamiento: cero con {@code idExcluido} significa agenda libre, y un
     * {@code null} simula que otra cita viva ocupa el hueco.
     */
    private void alojarAgendaLibre(UUID idExcluido) {
        var ocupadas = idExcluido == null ? 1L : 0L;
        when(citaRepository.contarCitasVivasSolapadas(any(), any(), any(), any(), any()))
                .thenReturn(ocupadas);
    }

    /**
     * Ninguna operación rechazada puede escribir. Se comprueban las dos formas de guardar que usa el
     * servicio: el alta y la reprogramación necesitan {@code saveAndFlush} para devolver el
     * {@code createdAt} que genera el insert.
     */
    private void afirmarQueNoGuardo() {
        verify(citaRepository, never()).save(any(Cita.class));
        verify(citaRepository, never()).saveAndFlush(any(Cita.class));
    }

    private void alojarLaCita(Escenario escenario) {
        when(citaRepository.buscarPorIdYOrganizacion(CITA_ID, ORGANIZACION_ID))
                .thenReturn(Optional.of(escenario.cita()));
    }
}
