package com.intoglobe.clinicas.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;

import com.intoglobe.clinicas.dto.request.CorreccionNotaRequest;
import com.intoglobe.clinicas.dto.request.NotaConsultaRequest;
import com.intoglobe.clinicas.exception.Cie10InvalidoException;
import com.intoglobe.clinicas.exception.CitaNoAtendidaException;
import com.intoglobe.clinicas.exception.ConflictoDeNotaOriginalException;
import com.intoglobe.clinicas.exception.NotaCerradaException;
import com.intoglobe.clinicas.exception.NotaDeOtroMedicoException;
import com.intoglobe.clinicas.exception.NotaNoCerradaException;
import com.intoglobe.clinicas.exception.RangoDeHistorialInvalidoException;
import com.intoglobe.clinicas.exception.ResourceNotFoundException;
import com.intoglobe.clinicas.integracion.audit.EmisorDeAuditoria;
import com.intoglobe.clinicas.model.CanceladaPor;
import com.intoglobe.clinicas.model.Cie10Codigo;
import com.intoglobe.clinicas.model.Cita;
import com.intoglobe.clinicas.model.Consultorio;
import com.intoglobe.clinicas.model.EstadoCita;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Pruebas unitarias de {@link NotaConsultaService}: las reglas del expediente —alta sobre una cita atendida,
 * edición solo del borrador, cierre idempotente, corrección como registro nuevo y lecturas acotadas— sin
 * contexto de Spring.
 *
 * <p>Los repositorios se simulan y las entidades con aspecto de registro persistido son espías de Mockito:
 * la identidad la asigna Hibernate y el módulo prohíbe poblar por reflexión. El servicio devuelve el DTO, así
 * que lo que se fija aquí es el comportamiento observable de cada regla en las dos caras: lo que viaja al
 * repositorio —capturado de la entidad, que es la fila que decide la base— y lo que sale al cliente.</p>
 *
 * <p>El mapeo de status vive en el traductor de errores y el alcance por rol en la matriz de seguridad, y cada
 * uno se ejercita en su capa. El alta duplicada es la excepción: la rechaza la restricción única de la tabla y
 * el servicio es el que le pone nombre, porque el alta no comprueba antes de insertar.</p>
 */
@ExtendWith(MockitoExtension.class)
class NotaConsultaServiceTest {

    private static final UUID ORGANIZACION_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID PACIENTE_ID = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID USUARIO_ID = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final UUID CITA_ID = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final UUID MEDICO_ID = UUID.fromString("66666666-6666-4666-8666-666666666666");
    private static final UUID NOTA_ID = UUID.fromString("88888888-8888-4888-8888-888888888888");
    private static final UUID CORRECCION_ID =
            UUID.fromString("99999999-9999-4999-8999-999999999999");
    private static final UUID SEGUNDA_CORRECCION_ID =
            UUID.fromString("cccccccc-cccc-4ccc-8ccc-cccccccccccc");

    /** Colega de la misma organización: su cita es la que un médico no puede documentar. */
    private static final UUID OTRO_MEDICO_ID = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");

    /** Cuenta que firmó la original: puede no ser la que firma la corrección. */
    private static final UUID AUTOR_ID = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");

    /**
     * Clave de la fila de la cuenta que firma. Es distinta del claim {@code sub} ({@link #USUARIO_ID}) a
     * propósito: el {@code sub} es el {@code auth_user_id}, así que simular la cuenta con el sub como clave
     * primaria reproduciría el defecto en lugar de detectarlo.
     */
    private static final UUID CUENTA_ID = UUID.fromString("55555555-5555-4555-8555-555555555555");

    private static final OffsetDateTime FECHA_DE_LA_CITA =
            OffsetDateTime.of(2027, 3, 1, 9, 0, 0, 0, ZoneOffset.UTC);

    /** Cierre de la original de las pruebas: es el estado que habilita corregirla. */
    private static final OffsetDateTime CIERRE =
            OffsetDateTime.of(2027, 3, 1, 18, 0, 0, 0, ZoneOffset.UTC);

    /** El instante del reloj de la clínica: fijo, así que la marca de cierre no depende de la corrida. */
    private static final OffsetDateTime AHORA =
            OffsetDateTime.of(2027, 3, 1, 19, 0, 0, 0, ZoneOffset.UTC);

    /** Ese instante como reloj: lo que el contenedor inyecta, congelado para la prueba. */
    private static final Clock RELOJ = Clock.fixed(AHORA.toInstant(), ZoneOffset.UTC);

    private static final short DURACION_MIN = 30;
    private static final String MOTIVO = "Cita de control";
    private static final String CONTENIDO = "Paciente con dolor lumbar de dos semanas";
    private static final String CONTENIDO_NUEVO = "Paciente con dolor lumbar de un mes";
    private static final String CORRECCION = "Se corrige la evolución: el dolor inició hace un mes";
    private static final String MEDICO_ROLE = "MEDICO";
    private static final String DIAGNOSTICO = "Lumbalgia mecánica";
    private static final String TRATAMIENTO = "Naproxeno 250 mg vía oral cada 12 horas por 5 días";
    private static final String CODIGO_CIE10 = "M54.5";

    /** Estados que no documentan una atención: el alta solo se acepta sobre una cita atendida. */
    private static final List<EstadoCita> ESTADOS_SIN_ATENCION = List.of(EstadoCita.SIN_CONFIRMAR,
            EstadoCita.CONFIRMADA, EstadoCita.CANCELADA, EstadoCita.REAGENDADA,
            EstadoCita.NO_ASISTIO);

    /** Roles que no escriben contenido clínico ni siquiera en su propia organización. */
    private static final List<String> ROLES_SIN_ESCRITURA = List.of("ADMIN", "RECEPCIONISTA",
            "PACIENTE");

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

    /** La auditoría se prueba en {@code AuditoriaDeExpedienteTest}; aquí solo se satisface la dependencia. */
    @Mock
    private EmisorDeAuditoria emisorDeAuditoria;

    private NotaConsultaService notaConsultaService;

    @BeforeEach
    void construirElServicio() {
        notaConsultaService = new NotaConsultaService(notaConsultaRepository, citaRepository,
                pacienteRepository, usuarioRepository, cie10CodigoRepository,
                new MedicoDelActor(usuarioRepository), emisorDeAuditoria, RELOJ);
    }

    // ─────────────────────────────────────────
    // Lecturas
    // ─────────────────────────────────────────

    @Test
    @DisplayName("la lectura por id devuelve la nota del tenant con su cita y su paciente derivados")
    void buscarPorId_devuelveLaNotaDelTenant() {
        var escenario = escenario(EstadoCita.ATENDIDA, MEDICO_ID);
        var original = nota(NOTA_ID, escenario, CONTENIDO);
        alojarLaNota(NOTA_ID, original);

        var encontrada = notaConsultaService.buscarPorId(NOTA_ID, actor());

        assertThat(encontrada.id()).isEqualTo(NOTA_ID);
        assertThat(encontrada.citaId()).isEqualTo(CITA_ID);
        assertThat(encontrada.pacienteId()).isEqualTo(PACIENTE_ID);
        assertThat(encontrada.contenido()).isEqualTo(CONTENIDO);
        assertThat(encontrada.correccionDe())
                .as("una original no corrige a nadie")
                .isNull();
        verify(notaConsultaRepository).buscarPorIdYOrganizacion(NOTA_ID, ORGANIZACION_ID);
    }

    @Test
    @DisplayName("la lectura por id de una nota de otra organización es un inexistente")
    void buscarPorId_rechazaLaNotaDeOtraOrganizacion() {
        when(notaConsultaRepository.buscarPorIdYOrganizacion(NOTA_ID, ORGANIZACION_ID))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> notaConsultaService.buscarPorId(NOTA_ID, actor()))
                .as("un 403 confirmaría que esa nota existe en otra clínica")
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    @DisplayName("las notas de la cita salen ordenadas por el repositorio, con la corrección y su vínculo")
    void listarPorCita_devuelveLaOriginalYSuCorreccionConElVinculo() {
        var escenario = escenario(EstadoCita.ATENDIDA, MEDICO_ID);
        var original = notaCerrada(NOTA_ID, escenario, CONTENIDO);
        var correccion = correccion(CORRECCION_ID, escenario, CORRECCION, original);
        alojarLaCita(escenario.cita());
        when(notaConsultaRepository.listarPorCita(CITA_ID, ORGANIZACION_ID))
                .thenReturn(List.of(original, correccion));

        var notas = notaConsultaService.listarPorCita(CITA_ID, actor());

        assertThat(notas)
                .extracting(nota -> nota.id())
                .containsExactly(NOTA_ID, CORRECCION_ID);
        assertThat(notas.get(1).correccionDe())
                .as("el vínculo con el original viaja en la respuesta")
                .isEqualTo(NOTA_ID);
        assertThat(notas.get(1).citaId())
                .as("la corrección no lleva cita propia: la hereda de su original")
                .isEqualTo(CITA_ID);
    }

    @Test
    @DisplayName("las notas de una cita inexistente son un inexistente, no una lista vacía")
    void listarPorCita_rechazaLaCitaInexistente() {
        when(citaRepository.buscarPorIdYOrganizacion(CITA_ID, ORGANIZACION_ID))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> notaConsultaService.listarPorCita(CITA_ID, actor()))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(notaConsultaRepository, never()).listarPorCita(any(), any());
    }

    @Test
    @DisplayName("el expediente del paciente se lee en el rango pedido")
    void listarPorPaciente_devuelveLasNotasDelRango() {
        var escenario = escenario(EstadoCita.ATENDIDA, MEDICO_ID);
        var original = notaCerrada(NOTA_ID, escenario, CONTENIDO);
        alojarElPaciente(escenario.paciente());
        when(notaConsultaRepository.listarPorPaciente(PACIENTE_ID, ORGANIZACION_ID, FECHA_DE_LA_CITA,
                FECHA_DE_LA_CITA.plusDays(30))).thenReturn(List.of(original));

        var expediente = notaConsultaService.listarPorPaciente(PACIENTE_ID, actor(),
                FECHA_DE_LA_CITA, FECHA_DE_LA_CITA.plusDays(30));

        assertThat(expediente).extracting(nota -> nota.id()).containsExactly(NOTA_ID);
        assertThat(expediente.get(0).pacienteId()).isEqualTo(PACIENTE_ID);
    }

    @Test
    @DisplayName("el expediente de un paciente inexistente es un inexistente, sin leer las notas")
    void listarPorPaciente_rechazaElPacienteDeOtraOrganizacion() {
        when(pacienteRepository.buscarPorIdYOrganizacion(PACIENTE_ID, ORGANIZACION_ID))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> notaConsultaService.listarPorPaciente(PACIENTE_ID, actor(),
                FECHA_DE_LA_CITA, FECHA_DE_LA_CITA.plusDays(30)))
                .isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(notaConsultaRepository);
    }

    @Test
    @DisplayName("un rango del expediente que no avanza es un 400 y no lee nada")
    void listarPorPaciente_rechazaElRangoInvertidoSinLeer() {
        var desde = FECHA_DE_LA_CITA.plusDays(30);

        assertThatThrownBy(() -> notaConsultaService.listarPorPaciente(PACIENTE_ID, actor(),
                desde, FECHA_DE_LA_CITA))
                .as("uno invertido no puede devolver nada y el cliente no sabría si pidió mal las fechas")
                .isInstanceOf(RangoDeHistorialInvalidoException.class)
                .hasMessageContaining("'desde'")
                .hasMessageContaining("expediente")
                .hasMessageNotContaining("agenda")
                .hasMessageNotContaining("bloques horarios");
        verifyNoInteractions(notaConsultaRepository, pacienteRepository);
    }

    @Test
    @DisplayName("el rango del expediente es obligatorio: sin sus fechas no hay consulta y no lee nada")
    void listarPorPaciente_rechazaElRangoAusenteSinLeer() {
        assertThatThrownBy(() -> notaConsultaService.listarPorPaciente(PACIENTE_ID, actor(), null,
                FECHA_DE_LA_CITA))
                .as("sin desde el rango no existe y devolver todo ocultaría que falta un parámetro")
                .isInstanceOf(RangoDeHistorialInvalidoException.class)
                .hasMessage("El parámetro 'desde' es obligatorio");
        assertThatThrownBy(() -> notaConsultaService.listarPorPaciente(PACIENTE_ID, actor(),
                FECHA_DE_LA_CITA, null))
                .as("sin hasta tampoco hay intervalo que consultar")
                .isInstanceOf(RangoDeHistorialInvalidoException.class)
                .hasMessage("El parámetro 'hasta' es obligatorio");
        verifyNoInteractions(notaConsultaRepository, pacienteRepository);
    }

    // ─────────────────────────────────────────
    // Alta
    // ─────────────────────────────────────────

    @Test
    @DisplayName("el alta guarda la nota del médico de la cita con el autor del token y en borrador")
    void crear_guardaLaNotaConElAutorDelTokenYEnBorrador() {
        var escenario = escenario(EstadoCita.ATENDIDA, MEDICO_ID);
        alojarLaCita(escenario.cita());
        alojarElVinculoDelMedico();
        alojarLaCuentaDelToken(escenario.cuentaDelToken());
        alojarElAlta();

        var creada = notaConsultaService.crear(CITA_ID, actor(), request(CONTENIDO));

        assertThat(creada.citaId())
                .as("la nota se ancla a la cita, que es de donde se derivan paciente y organización")
                .isEqualTo(CITA_ID);
        assertThat(creada.pacienteId()).isEqualTo(PACIENTE_ID);
        assertThat(creada.medicoId())
                .as("la cita dice de qué médico es para que la pantalla no ofrezca escritura ajena")
                .isEqualTo(MEDICO_ID);
        assertThat(creada.autorId())
                .as("el autor sale del token y nunca del cuerpo de la petición")
                .isEqualTo(CUENTA_ID);
        assertThat(creada.contenido()).isEqualTo(CONTENIDO);
        assertThat(creada.cerradaEn())
                .as("toda nota nace borrador: el cierre lo pide su propio verbo")
                .isNull();
        assertThat(creada.correccionDe())
                .as("una original no corrige a nadie")
                .isNull();
        verify(usuarioRepository).buscarPorAuthUserIdYOrganizacion(USUARIO_ID, ORGANIZACION_ID);
        verify(notaConsultaRepository).saveAndFlush(any(NotaConsulta.class));
    }

    @Test
    @DisplayName("el alta con un código CIE-10 existente lo resuelve y lo guarda en la nota")
    void crear_conCie10ExistenteLoResuelveYLoGuarda() {
        var escenario = escenario(EstadoCita.ATENDIDA, MEDICO_ID);
        alojarLaCita(escenario.cita());
        alojarElVinculoDelMedico();
        alojarLaCuentaDelToken(escenario.cuentaDelToken());
        alojarElAlta();
        var codigo = mock(Cie10Codigo.class);
        when(cie10CodigoRepository.findById(CODIGO_CIE10)).thenReturn(Optional.of(codigo));

        var creada = notaConsultaService.crear(CITA_ID, actor(), new NotaConsultaRequest(CONTENIDO,
                null, null, null, null, null, null, null, CODIGO_CIE10, DIAGNOSTICO, TRATAMIENTO));
        var guardada = capturarElAlta();

        assertThat(creada.diagnosticoTexto()).isEqualTo(DIAGNOSTICO);
        assertThat(creada.tratamiento()).isEqualTo(TRATAMIENTO);
        assertThat(guardada.getDiagnosticoCie10())
                .as("el código resuelto es la fila del catálogo, no el texto del cuerpo")
                .isSameAs(codigo);
    }

    @Test
    @DisplayName("el alta con un código CIE-10 inexistente es un 400, sin guardar")
    void crear_conCie10InexistenteEsUnRechazoSinGuardar() {
        var escenario = escenario(EstadoCita.ATENDIDA, MEDICO_ID);
        alojarLaCita(escenario.cita());
        alojarElVinculoDelMedico();
        when(cie10CodigoRepository.findById(CODIGO_CIE10)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> notaConsultaService.crear(CITA_ID, actor(),
                new NotaConsultaRequest(CONTENIDO, null, null, null, null, null, null, null,
                        CODIGO_CIE10, DIAGNOSTICO, TRATAMIENTO)))
                .as("el código no existe en el catálogo: es un dato del cuerpo, no un recurso por id")
                .isInstanceOf(Cie10InvalidoException.class)
                .hasMessageContaining(CODIGO_CIE10);
        afirmarQueNoGuardo();
    }

    @Test
    @DisplayName("el alta rechaza una cita que no se atendió, sin guardar")
    void crear_rechazaUnaCitaQueNoSeAtendioSinGuardar() {
        for (EstadoCita estado : ESTADOS_SIN_ATENCION) {
            var escenario = escenario(estado, MEDICO_ID);
            alojarLaCita(escenario.cita());
            alojarElVinculoDelMedico();

            assertThatThrownBy(() -> notaConsultaService.crear(CITA_ID, actor(),
                    request(CONTENIDO)))
                    .as("una nota documenta una atención que ocurrió, y la cita está en %s", estado)
                    .isInstanceOf(CitaNoAtendidaException.class)
                    .hasMessageContaining(estado.name())
                    .hasMessageContaining("ATENDIDA");
        }
        afirmarQueNoGuardo();
    }

    @Test
    @DisplayName("el alta rechaza la cita de otro médico, sin guardar")
    void crear_rechazaLaCitaDeOtroMedicoSinGuardar() {
        var escenario = escenario(EstadoCita.ATENDIDA, OTRO_MEDICO_ID);
        alojarLaCita(escenario.cita());
        alojarElVinculoDelMedico();

        assertThatThrownBy(() -> notaConsultaService.crear(CITA_ID, actor(),
                request(CONTENIDO)))
                .as("el expediente pertenece al paciente, pero lo escribe el médico de esa cita")
                .isInstanceOf(NotaDeOtroMedicoException.class)
                .hasMessageNotContaining("agenda");
        afirmarQueNoGuardo();
    }

    @Test
    @DisplayName("el alta responde como inexistente la cita de otra organización, sin guardar")
    void crear_rechazaUnaCitaDeOtraOrganizacionSinGuardar() {
        when(citaRepository.buscarPorIdYOrganizacion(CITA_ID, ORGANIZACION_ID))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> notaConsultaService.crear(CITA_ID, actor(),
                request(CONTENIDO)))
                .as("un 403 confirmaría que esa cita existe en otra clínica")
                .isInstanceOf(ResourceNotFoundException.class);
        afirmarQueNoGuardo();
    }

    @Test
    @DisplayName("la segunda original de la misma cita se traduce en el conflicto propio del expediente")
    void crear_traduceLaSegundaOriginalEnElConflictoDelExpediente() {
        var escenario = escenario(EstadoCita.ATENDIDA, MEDICO_ID);
        alojarLaCita(escenario.cita());
        alojarElVinculoDelMedico();
        alojarLaCuentaDelToken(escenario.cuentaDelToken());
        when(notaConsultaRepository.saveAndFlush(any(NotaConsulta.class)))
                .thenThrow(new DataIntegrityViolationException("could not execute statement "
                        + "[Unique index or primary key violation: \"public."
                        + "uq_nota_consulta_cita_original_index_9 on public.nota_consulta(cita_id) "
                        + "values (X'44', 1)\"]"));

        assertThatThrownBy(() -> notaConsultaService.crear(CITA_ID, actor(),
                request(CONTENIDO)))
                .as("una sola original por cita: la restricción es la última palabra y el servicio le "
                        + "pone nombre al conflicto en lugar de dejarlo como error de integridad")
                .isInstanceOf(ConflictoDeNotaOriginalException.class)
                .hasMessageContaining("una sola nota original")
                .hasMessageContaining("corrección");
    }

    @Test
    @DisplayName("una violación de integridad que no es la unicidad de la original se relanza intacta")
    void crear_noTraduceOtraViolacionDeIntegridad() {
        var escenario = escenario(EstadoCita.ATENDIDA, MEDICO_ID);
        alojarLaCita(escenario.cita());
        alojarElVinculoDelMedico();
        alojarLaCuentaDelToken(escenario.cuentaDelToken());
        when(notaConsultaRepository.saveAndFlush(any(NotaConsulta.class)))
                .thenThrow(new DataIntegrityViolationException("could not execute statement "
                        + "[Check constraint violation: nota_consulta_cita_o_correccion_check]"));

        assertThatThrownBy(() -> notaConsultaService.crear(CITA_ID, actor(),
                request(CONTENIDO)))
                .as("traducir en bloque convertiría en conflicto de negocio cualquier fallo de integridad")
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("nota_consulta_cita_o_correccion_check");
    }

    // ─────────────────────────────────────────
    // Edición del borrador
    // ─────────────────────────────────────────

    @Test
    @DisplayName("la edición escribe el contenido del borrador y no toca el resto de la nota")
    void actualizar_escribeElContenidoDelBorradorYSoloEso() {
        var escenario = escenario(EstadoCita.ATENDIDA, MEDICO_ID);
        var borrador = nota(NOTA_ID, escenario, CONTENIDO);
        alojarLaNota(NOTA_ID, borrador);
        alojarElVinculoDelMedico();
        alojarLaEdicion();

        var actualizada = notaConsultaService.actualizar(NOTA_ID, actor(),
                request(CONTENIDO_NUEVO));

        assertThat(actualizada.contenido()).isEqualTo(CONTENIDO_NUEVO);
        assertThat(actualizada.citaId()).isEqualTo(CITA_ID);
        assertThat(actualizada.autorId())
                .as("editar el texto no cambia quién respondió por el registro")
                .isEqualTo(AUTOR_ID);
        assertThat(actualizada.correccionDe()).isNull();
        assertThat(actualizada.cerradaEn()).isNull();
    }

    @Test
    @DisplayName("la edición de una nota cerrada es un conflicto, sin guardar ni reescribir el contenido")
    void actualizar_rechazaUnaNotaCerradaSinGuardar() {
        var escenario = escenario(EstadoCita.ATENDIDA, MEDICO_ID);
        var cerrada = notaCerrada(NOTA_ID, escenario, CONTENIDO);
        alojarLaNota(NOTA_ID, cerrada);
        alojarElVinculoDelMedico();

        assertThatThrownBy(() -> notaConsultaService.actualizar(NOTA_ID, actor(),
                request(CONTENIDO_NUEVO)))
                .as("lo cerrado no se reescribe y el mensaje dice cómo se enmienda")
                .isInstanceOf(NotaCerradaException.class)
                .hasMessageContaining("corrección");
        assertThat(cerrada.getContenido())
                .as("un rechazo no puede dejar el contenido a medio escribir")
                .isEqualTo(CONTENIDO);
        assertThat(cerrada.getCerradaEn().toInstant()).isEqualTo(CIERRE.toInstant());
        afirmarQueNoGuardo();
    }

    @Test
    @DisplayName("la edición de un borrador que es corrección comprueba la propiedad contra su original")
    void actualizar_sobreUnaCorreccionCompruebaLaPropiedadEnSuOriginal() {
        var escenario = escenario(EstadoCita.ATENDIDA, MEDICO_ID);
        var original = notaCerrada(NOTA_ID, escenario, CONTENIDO);
        var correccion = correccion(CORRECCION_ID, escenario, CORRECCION, original);
        alojarLaNota(CORRECCION_ID, correccion);
        alojarElVinculoDelMedico();
        alojarLaEdicion();

        var actualizada = notaConsultaService.actualizar(CORRECCION_ID, actor(),
                request(CONTENIDO_NUEVO));
        var guardada = capturarLaEdicion();

        assertThat(actualizada.contenido()).isEqualTo(CONTENIDO_NUEVO);
        assertThat(actualizada.correccionDe())
                .as("la corrección sigue apuntando a su original")
                .isEqualTo(NOTA_ID);
        assertThat(actualizada.citaId())
                .as("la cita de la corrección se lee de su original")
                .isEqualTo(CITA_ID);
        assertThat(guardada.getCita())
                .as("la fila de la corrección no lleva cita propia")
                .isNull();
        assertThat(guardada.getCorreccionDe()).isSameAs(original);
    }

    @Test
    @DisplayName("la edición de un borrador de otro médico es un rechazo de propiedad, sin guardar")
    void actualizar_rechazaLaNotaDeOtroMedicoSinGuardar() {
        var escenario = escenario(EstadoCita.ATENDIDA, OTRO_MEDICO_ID);
        var borrador = nota(NOTA_ID, escenario, CONTENIDO);
        alojarLaNota(NOTA_ID, borrador);
        alojarElVinculoDelMedico();

        assertThatThrownBy(() -> notaConsultaService.actualizar(NOTA_ID, actor(),
                request(CONTENIDO_NUEVO)))
                .as("la propiedad se comprueba contra la cita de la nota")
                .isInstanceOf(NotaDeOtroMedicoException.class)
                .hasMessageNotContaining("agenda");
        assertThat(borrador.getContenido()).isEqualTo(CONTENIDO);
        afirmarQueNoGuardo();
    }

    // ─────────────────────────────────────────
    // Cierre
    // ─────────────────────────────────────────

    @Test
    @DisplayName("el cierre marca la fecha del servidor sin tocar el contenido")
    void cerrar_marcaLaFechaSinTocarElContenido() {
        var escenario = escenario(EstadoCita.ATENDIDA, MEDICO_ID);
        var borrador = nota(NOTA_ID, escenario, CONTENIDO);
        alojarLaNota(NOTA_ID, borrador);
        alojarElVinculoDelMedico();
        alojarLaEdicion();

        var cerrada = notaConsultaService.cerrar(NOTA_ID, actor());

        assertThat(cerrada.cerradaEn()).isNotNull();
        assertThat(cerrada.contenido())
                .as("cerrar no es editar: el contenido queda como se escribió")
                .isEqualTo(CONTENIDO);
        verify(notaConsultaRepository).save(any(NotaConsulta.class));
    }

    @Test
    @DisplayName("el cierre fecha con el instante del reloj de la clínica, no con el de la máquina")
    void cerrar_marcaElInstanteDelRelojDeLaClinica() {
        var escenario = escenario(EstadoCita.ATENDIDA, MEDICO_ID);
        var borrador = nota(NOTA_ID, escenario, CONTENIDO);
        alojarLaNota(NOTA_ID, borrador);
        alojarElVinculoDelMedico();
        alojarLaEdicion();

        var cerrada = notaConsultaService.cerrar(NOTA_ID, actor());

        assertThat(cerrada.cerradaEn().toInstant())
                .as("la retención se cuenta sobre esta marca: el instante lo dicta el reloj, no el azar")
                .isEqualTo(AHORA.toInstant());
    }

    @Test
    @DisplayName("el cierre es idempotente: la segunda vez conserva la marca de la primera")
    void cerrar_dosVecesConservaLaPrimeraMarca() {
        var escenario = escenario(EstadoCita.ATENDIDA, MEDICO_ID);
        var borrador = nota(NOTA_ID, escenario, CONTENIDO);
        alojarLaNota(NOTA_ID, borrador);
        alojarElVinculoDelMedico();
        alojarLaEdicion();

        var primeraVez = notaConsultaService.cerrar(NOTA_ID, actor());
        var marcaOriginal = primeraVez.cerradaEn();
        var segundaVez = notaConsultaService.cerrar(NOTA_ID, actor());

        assertThat(segundaVez).isEqualTo(primeraVez);
        assertThat(segundaVez.cerradaEn())
                .as("la fecha de cierre cuenta la retención: repetir el verbo no la mueve")
                .isEqualTo(marcaOriginal);
        assertThat(segundaVez.contenido()).isEqualTo(CONTENIDO);
    }

    @Test
    @DisplayName("el cierre de una nota ya cerrada no mueve la marca que tenía")
    void cerrar_sobreUnaNotaYaCerradaNoMueveLaMarca() {
        var escenario = escenario(EstadoCita.ATENDIDA, MEDICO_ID);
        var cerrada = notaCerrada(NOTA_ID, escenario, CONTENIDO);
        alojarLaNota(NOTA_ID, cerrada);
        alojarElVinculoDelMedico();
        alojarLaEdicion();

        var devuelta = notaConsultaService.cerrar(NOTA_ID, actor());

        assertThat(devuelta.cerradaEn())
                .as("la marca existente se conserva: reescribirla correría el plazo de retención")
                .isEqualTo(CIERRE);
        assertThat(devuelta.contenido()).isEqualTo(CONTENIDO);
    }

    // ─────────────────────────────────────────
    // Corrección
    // ─────────────────────────────────────────
    @Test
    @DisplayName("la corrección de una cerrada crea la fila nueva firmada por el médico, sin tocar el original")
    void corregir_creaLaFilaNuevaFirmadaPorElMedicoDeLaCitaSinTocarElOriginal() {
        var escenario = escenario(EstadoCita.ATENDIDA, MEDICO_ID);
        var original = notaCerrada(NOTA_ID, escenario, CONTENIDO);
        alojarLaNota(NOTA_ID, original);
        alojarElVinculoDelMedico();
        alojarLaCuentaDelToken(escenario.cuentaDelToken());
        alojarElAlta();

        var nueva = notaConsultaService.corregir(NOTA_ID, actor(),
                new CorreccionNotaRequest(CORRECCION));
        var guardada = capturarElAlta();

        assertThat(guardada.getCita())
                .as("la corrección no repite la cita: la base no acepta una corrección con cita_id")
                .isNull();
        assertThat(guardada.getCorreccionDe())
                .as("la fila nueva apunta al registro que corrige")
                .isSameAs(original);
        assertThat(guardada.getAutor())
                .as("firma quien atiende hoy la cita, aunque no sea el autor del original")
                .isSameAs(escenario.cuentaDelToken());
        assertThat(escenario.cuentaDelToken().getId())
                .as("la cuenta que firma tiene clave propia —el sub no es el id de la fila— y no es el autor")
                .isEqualTo(CUENTA_ID)
                .isNotEqualTo(USUARIO_ID)
                .isNotEqualTo(AUTOR_ID);
        assertThat(escenario.cuentaDelToken().getAuthUserId())
                .as("lo que el token afirma del actor es su auth_user_id, no su clave primaria")
                .isEqualTo(USUARIO_ID);
        assertThat(guardada.getContenido()).isEqualTo(CORRECCION);
        assertThat(guardada.getCerradaEn())
                .as("la corrección nace borrador y se cierra por su propio verbo")
                .isNull();
        assertThat(original.getContenido())
                .as("el original nunca se reescribe: la historia es la fila nueva")
                .isEqualTo(CONTENIDO);
        assertThat(original.getCerradaEn().toInstant()).isEqualTo(CIERRE.toInstant());
        assertThat(nueva.correccionDe())
                .as("el vínculo con el original viaja en la respuesta")
                .isEqualTo(NOTA_ID);
        assertThat(nueva.citaId())
                .as("la cita de la corrección se lee de su original")
                .isEqualTo(CITA_ID);
        assertThat(nueva.autorId())
                .as("el autor que viaja al cliente es la cuenta del token, no su sub")
                .isEqualTo(CUENTA_ID);
        verify(notaConsultaRepository, never()).save(any(NotaConsulta.class));
        verify(notaConsultaRepository).saveAndFlush(any(NotaConsulta.class));
    }

    @Test
    @DisplayName("la corrección de un borrador es un conflicto, sin guardar")
    void corregir_rechazaUnBorradorSinGuardar() {
        var escenario = escenario(EstadoCita.ATENDIDA, MEDICO_ID);
        var borrador = nota(NOTA_ID, escenario, CONTENIDO);
        alojarLaNota(NOTA_ID, borrador);
        alojarElVinculoDelMedico();

        assertThatThrownBy(() -> notaConsultaService.corregir(NOTA_ID, actor(),
                new CorreccionNotaRequest(CORRECCION)))
                .as("lo que se corrige es el original cerrado; el borrador se edita directamente")
                .isInstanceOf(NotaNoCerradaException.class)
                .hasMessageContaining("borrador");
        afirmarQueNoGuardo();
    }

    @Test
    @DisplayName("corregir una corrección cerrada agrega la fila nueva directo a la raíz, no a la intermedia")
    void corregir_sobreUnaCorreccionLaAgregaDirectoALaRaiz() {
        var escenario = escenario(EstadoCita.ATENDIDA, MEDICO_ID);
        var original = notaCerrada(NOTA_ID, escenario, CONTENIDO);
        var correccionCerrada = correccionCerrada(CORRECCION_ID, escenario, CORRECCION, original);
        alojarLaNota(CORRECCION_ID, correccionCerrada);
        alojarElVinculoDelMedico();
        alojarLaCuentaDelToken(escenario.cuentaDelToken());
        alojarElAlta();

        var nueva = notaConsultaService.corregir(CORRECCION_ID, actor(),
                new CorreccionNotaRequest(CONTENIDO_NUEVO));
        var guardada = capturarElAlta();

        assertThat(guardada.getCorreccionDe())
                .as("la cadena no se anida: la segunda corrección apunta a la raíz, no a la primera")
                .isSameAs(original);
        assertThat(guardada.getContenido()).isEqualTo(CONTENIDO_NUEVO);
        assertThat(correccionCerrada.getContenido())
                .as("ninguna corrección previa se reescribe")
                .isEqualTo(CORRECCION);
        assertThat(nueva.correccionDe())
                .as("el vínculo que viaja al cliente también es la raíz")
                .isEqualTo(NOTA_ID);
        assertThat(nueva.citaId())
                .as("la cita se sigue leyendo en una sola unión, aunque la cadena tenga dos correcciones")
                .isEqualTo(CITA_ID);
    }

    @Test
    @DisplayName("una tercera corrección en la cadena también apunta directo a la raíz")
    void corregir_unaTerceraCorreccionTambienApuntaALaRaiz() {
        var escenario = escenario(EstadoCita.ATENDIDA, MEDICO_ID);
        var original = notaCerrada(NOTA_ID, escenario, CONTENIDO);
        var primeraCorreccion = correccionCerrada(CORRECCION_ID, escenario, CORRECCION, original);
        var segundaCorreccion = correccionCerrada(SEGUNDA_CORRECCION_ID, escenario, CONTENIDO_NUEVO, original);
        alojarLaNota(SEGUNDA_CORRECCION_ID, segundaCorreccion);
        alojarElVinculoDelMedico();
        alojarLaCuentaDelToken(escenario.cuentaDelToken());
        alojarElAlta();

        notaConsultaService.corregir(SEGUNDA_CORRECCION_ID, actor(), new CorreccionNotaRequest(CORRECCION));
        var guardada = capturarElAlta();

        assertThat(guardada.getCorreccionDe())
                .as("la tercera fila de la cadena sigue apuntando a la misma raíz que las dos anteriores")
                .isSameAs(original);
        assertThat(primeraCorreccion.getCorreccionDe()).isSameAs(original);
    }

    @Test
    @DisplayName("la corrección de la cita de otro médico es un rechazo de propiedad, sin guardar")
    void corregir_rechazaLaNotaDeOtroMedicoSinGuardar() {
        var escenario = escenario(EstadoCita.ATENDIDA, OTRO_MEDICO_ID);
        var original = notaCerrada(NOTA_ID, escenario, CONTENIDO);
        alojarLaNota(NOTA_ID, original);
        alojarElVinculoDelMedico();

        assertThatThrownBy(() -> notaConsultaService.corregir(NOTA_ID, actor(),
                new CorreccionNotaRequest(CORRECCION)))
                .as("en una corrección la cita se lee a través de la original")
                .isInstanceOf(NotaDeOtroMedicoException.class)
                .hasMessageNotContaining("agenda");
        afirmarQueNoGuardo();
    }

    @Test
    @DisplayName("la corrección de una nota inexistente es un inexistente")
    void corregir_rechazaUnaNotaInexistente() {
        when(notaConsultaRepository.buscarPorIdYOrganizacion(NOTA_ID, ORGANIZACION_ID))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> notaConsultaService.corregir(NOTA_ID, actor(),
                new CorreccionNotaRequest(CORRECCION)))
                .isInstanceOf(ResourceNotFoundException.class);
        afirmarQueNoGuardo();
    }

    // ─────────────────────────────────────────
    // Roles y rechazos
    // ─────────────────────────────────────────

    @Test
    @DisplayName("quien no atiende no escribe el expediente: ni administración, ni recepción, ni paciente")
    void losRolesQueNoAtiendenNoEscribenElExpediente() {
        for (String rol : ROLES_SIN_ESCRITURA) {
            assertThatThrownBy(() -> notaConsultaService.crear(CITA_ID, actor(rol),
                    request(CONTENIDO)))
                    .as("el expediente es dato clínico y %s no lo crea", rol)
                    .isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> notaConsultaService.actualizar(NOTA_ID, actor(rol),
                    request(CONTENIDO)))
                    .as("%s no edita la nota de una consulta", rol)
                    .isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> notaConsultaService.cerrar(NOTA_ID, actor(rol)))
                    .as("%s no cierra la nota de una consulta", rol)
                    .isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> notaConsultaService.corregir(NOTA_ID, actor(rol),
                    new CorreccionNotaRequest(CORRECCION)))
                    .as("%s no firma correcciones", rol)
                    .isInstanceOf(AccessDeniedException.class);
        }
        verifyNoInteractions(notaConsultaRepository, citaRepository, pacienteRepository);
    }

    @Test
    @DisplayName("una cuenta sin provisionar en la organización no escribe el expediente: 403 y no un 404")
    void laCuentaSinProvisionarNoEscribeElExpediente() {
        var escenario = escenario(EstadoCita.ATENDIDA, MEDICO_ID);
        var original = notaCerrada(NOTA_ID, escenario, CONTENIDO);
        alojarLaCita(escenario.cita());
        alojarLaNota(NOTA_ID, original);
        alojarElVinculoDelMedico();
        when(usuarioRepository.buscarPorAuthUserIdYOrganizacion(USUARIO_ID, ORGANIZACION_ID))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> notaConsultaService.crear(CITA_ID, actor(),
                request(CONTENIDO)))
                .as("el sub no es el id de ninguna fila de usuario: un 404 nombraría un recurso que "
                        + "nadie pidió, y el 403 de la plataforma sí dice lo que pasa")
                .isInstanceOf(AccessDeniedException.class)
                .hasMessageContaining("provisionada")
                .hasMessageNotContaining(USUARIO_ID.toString());
        assertThatThrownBy(() -> notaConsultaService.corregir(NOTA_ID, actor(),
                new CorreccionNotaRequest(CORRECCION)))
                .as("la corrección también la firma la cuenta del token")
                .isInstanceOf(AccessDeniedException.class)
                .hasMessageContaining("provisionada")
                .hasMessageNotContaining(USUARIO_ID.toString());
        afirmarQueNoGuardo();
        verify(usuarioRepository, never()).buscarPorIdYOrganizacion(any(), any());
    }

    @Test
    @DisplayName("un rechazo no escribe ni deja a medio escribir el registro")
    void unRechazoNoEscribeNiMutaElRegistro() {
        var escenario = escenario(EstadoCita.ATENDIDA, MEDICO_ID);
        var cerrada = notaCerrada(NOTA_ID, escenario, CONTENIDO);
        var borrador = nota(CORRECCION_ID, escenario, CORRECCION);
        alojarElVinculoDelMedico();
        when(notaConsultaRepository.buscarPorIdYOrganizacion(NOTA_ID, ORGANIZACION_ID))
                .thenReturn(Optional.of(cerrada));
        when(notaConsultaRepository.buscarPorIdYOrganizacion(CORRECCION_ID, ORGANIZACION_ID))
                .thenReturn(Optional.of(borrador));

        assertThatThrownBy(() -> notaConsultaService.actualizar(NOTA_ID, actor(),
                request(CONTENIDO_NUEVO)))
                .isInstanceOf(NotaCerradaException.class);
        assertThatThrownBy(() -> notaConsultaService.corregir(CORRECCION_ID, actor(),
                new CorreccionNotaRequest(CONTENIDO_NUEVO)))
                .isInstanceOf(NotaNoCerradaException.class);

        assertThat(cerrada.getContenido()).isEqualTo(CONTENIDO);
        assertThat(cerrada.getCerradaEn().toInstant()).isEqualTo(CIERRE.toInstant());
        assertThat(borrador.getContenido()).isEqualTo(CORRECCION);
        assertThat(borrador.getCerradaEn()).isNull();
        afirmarQueNoGuardo();
    }

    // ─────────────────────────────────────────
    // Auxiliares
    // ─────────────────────────────────────────

    /** Cita, paciente y cuentas de una prueba: la cita deriva el paciente que la nota no repite. */
    private record Escenario(Cita cita, Paciente paciente, Usuario cuentaDelToken, Usuario otroAutor) {
    }

    /**
     * Monta la cita en el estado pedido con el médico indicado. La cita, el paciente y las cuentas son espías
     * con su identificador fijado: el servicio devuelve DTO y la respuesta lee esos identificadores de las
     * asociaciones sin inicializarlas, igual que en producción.
     */
    private static Escenario escenario(EstadoCita estado, UUID medicoId) {
        var organizacion = new Organizacion("Clínica de pruebas", PlanTipo.SOLO, null);
        var paciente = spy(new Paciente(organizacion, "Paciente de pruebas", null, null, null, null,
                null));
        lenient().doReturn(PACIENTE_ID).when(paciente).getId();
        var consultorio = new Consultorio(organizacion, "Consultorio de pruebas", null, null);
        var medico = spy(new Medico(organizacion, consultorio, "Dra. de pruebas", null, null, null,
                new BigDecimal("600.00")));
        lenient().doReturn(medicoId).when(medico).getId();
        var cita = spy(new Cita(organizacion, paciente, medico, consultorio, FECHA_DE_LA_CITA,
                DURACION_MIN, MOTIVO));
        lenient().doReturn(CITA_ID).when(cita).getId();
        switch (estado) {
            case SIN_CONFIRMAR -> {
                // La columna ya nace en este estado: no hay operación que aplicar.
            }
            case CONFIRMADA -> cita.confirmar();
            case ATENDIDA -> cita.marcarAtendida();
            case NO_ASISTIO -> cita.marcarNoAsistio();
            case CANCELADA -> cita.cancelar("Reprogramada por viaje", FECHA_DE_LA_CITA,
                    CanceladaPor.ADMIN);
            case REAGENDADA -> cita.marcarReagendada();
        }
        return new Escenario(cita, paciente,
                usuario(organizacion, medico, CUENTA_ID, USUARIO_ID, "medica@prueba.test"),
                usuario(organizacion, medico, AUTOR_ID, UUID.randomUUID(), "autora@prueba.test"));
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

    private static NotaConsulta correccionCerrada(UUID id, Escenario escenario, String contenido,
            NotaConsulta original) {
        var correccion = correccion(id, escenario, contenido, original);
        correccion.cerrar(CIERRE.plusHours(1));
        return correccion;
    }

    /** Contenido libre con los campos clínicos obligatorios ya completos y sin signos vitales ni CIE-10. */
    private static NotaConsultaRequest request(String contenido) {
        return new NotaConsultaRequest(contenido, null, null, null, null, null, null, null,
                null, DIAGNOSTICO, TRATAMIENTO);
    }

    private static AuthenticatedUser actor() {
        return actor(MEDICO_ROLE);
    }

    private static AuthenticatedUser actor(String rol) {
        return new AuthenticatedUser(USUARIO_ID, "medica@prueba.test", rol, ORGANIZACION_ID, null);
    }

    private void alojarLaCita(Cita cita) {
        when(citaRepository.buscarPorIdYOrganizacion(CITA_ID, ORGANIZACION_ID))
                .thenReturn(Optional.of(cita));
    }

    private void alojarElPaciente(Paciente paciente) {
        when(pacienteRepository.buscarPorIdYOrganizacion(PACIENTE_ID, ORGANIZACION_ID))
                .thenReturn(Optional.of(paciente));
    }

    private void alojarLaNota(UUID id, NotaConsulta nota) {
        when(notaConsultaRepository.buscarPorIdYOrganizacion(id, ORGANIZACION_ID))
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

    /** Alta y corrección insertan, y el flush es lo que deja la fila con su identidad. */
    private void alojarElAlta() {
        when(notaConsultaRepository.saveAndFlush(any(NotaConsulta.class)))
                .thenAnswer(invocacion -> persistidaCon(invocacion.getArgument(0)));
    }

    /** Simula la identidad que asigna Hibernate al persistir: sin id, el evento no tendría registro que citar. */
    private static NotaConsulta persistidaCon(NotaConsulta nota) {
        var espia = spy(nota);
        lenient().doReturn(NOTA_ID).when(espia).getId();
        return espia;
    }

    private void alojarLaEdicion() {
        when(notaConsultaRepository.save(any(NotaConsulta.class)))
                .thenAnswer(invocacion -> invocacion.getArgument(0));
    }

    /** La fila que se iba a insertar: es lo que decide la base, y el DTO no la sustituye. */
    private NotaConsulta capturarElAlta() {
        var captor = ArgumentCaptor.forClass(NotaConsulta.class);
        verify(notaConsultaRepository).saveAndFlush(captor.capture());
        return captor.getValue();
    }

    private NotaConsulta capturarLaEdicion() {
        var captor = ArgumentCaptor.forClass(NotaConsulta.class);
        verify(notaConsultaRepository).save(captor.capture());
        return captor.getValue();
    }

    /** Ninguna operación rechazada puede escribir, y el alta y la corrección no comparten verbo de guardado. */
    private void afirmarQueNoGuardo() {
        verify(notaConsultaRepository, never()).save(any(NotaConsulta.class));
        verify(notaConsultaRepository, never()).saveAndFlush(any(NotaConsulta.class));
    }
}
