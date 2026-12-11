package com.intoglobe.clinicas.service;

import java.math.BigDecimal;
import java.time.LocalTime;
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
import com.intoglobe.clinicas.model.Consultorio;
import com.intoglobe.clinicas.model.HorarioMedico;
import com.intoglobe.clinicas.model.Medico;
import com.intoglobe.clinicas.model.MedicoConsultorio;
import com.intoglobe.clinicas.model.Organizacion;
import com.intoglobe.clinicas.model.PlanTipo;
import com.intoglobe.clinicas.repository.ConsultorioRepository;
import com.intoglobe.clinicas.repository.HorarioMedicoRepository;
import com.intoglobe.clinicas.repository.MedicoConsultorioRepository;
import com.intoglobe.clinicas.repository.MedicoRepository;
import com.intoglobe.clinicas.repository.UsuarioRepository;
import com.intoglobe.clinicas.security.AuthenticatedUser;
import com.intoglobe.clinicas.security.MedicoDelActor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyShort;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Pruebas unitarias de {@link HorarioMedicoService} y del mapeo que orquesta.
 *
 * <p>No levantan contexto de Spring: los dos repositorios se simulan con Mockito. La
 * identidad ({@code id}) la asigna la base al persistir y las entidades no exponen
 * setters, así que las fixtures con aspecto de registro persistido las aportan espías de
 * Mockito ({@code spy} más {@code doReturn}). Poblar entidades por reflexión está
 * prohibido en este módulo: no se usa {@code ReflectionTestUtils} ni reflexión propia. Las
 * fixtures se construyen siempre <em>antes</em> de la instrucción {@code when} que las
 * consume, porque anidar una simulación dentro de otra deja la primera sin terminar.</p>
 *
 * <p>El orden de validación del servicio es contractual, así que varias pruebas hacen
 * fallar dos reglas a la vez y afirman cuál gana: organización (404) antes que propiedad de
 * la agenda (403), propiedad antes que el rango, el rango antes que la duración y la
 * duración antes que el solapamiento. En todos los rechazos se comprueba además que no se
 * persiste nada.</p>
 *
 * <p>Las validaciones Jakarta del request ({@code @Min}, {@code @Max}, {@code @NotNull})
 * no se prueban aquí: son del DTO y se ejercitan en los tests MVC. El rol de la cadena
 * —{@code PACIENTE} denegado en las cinco rutas— también es de la matriz y se prueba en
 * {@code AislamientoYMatrizRbacTest}; aquí se prueba lo que el rol no puede expresar: el
 * acotamiento por organización y la propiedad de la agenda.</p>
 */
@ExtendWith(MockitoExtension.class)
class HorarioMedicoServiceTest {

    private static final short LUNES = 1;
    private static final short MARTES = 2;
    private static final short DURACION_TREINTA = 30;
    private static final LocalTime NUEVE = LocalTime.of(9, 0);
    private static final LocalTime DIEZ = LocalTime.of(10, 0);
    private static final LocalTime ONCE = LocalTime.of(11, 0);
    private static final LocalTime DOCE = LocalTime.NOON;

    private static final String ROL_ADMIN = "ADMIN";
    private static final String ROL_MEDICO = "MEDICO";
    private static final String CORREO = "ana.torres@clinicasanrafael.test";
    private static final String CONSULTORIO_PRINCIPAL = "Consultorio Centro";

    /** Claim {@code sub} del token: la identidad con la que el vínculo {@code usuario.medico_id} se busca. */
    private static final UUID USUARIO_ID = UUID.randomUUID();

    /**
     * Valor de {@code idExcluido} que el servicio debe enviar al crear: el UUID todo
     * ceros, que nunca coincide con un {@code id} real.
     */
    private static final UUID NINGUN_ID = new UUID(0L, 0L);

    @Mock
    private HorarioMedicoRepository horarioMedicoRepository;

    @Mock
    private MedicoRepository medicoRepository;

    @Mock
    private ConsultorioRepository consultorioRepository;

    @Mock
    private MedicoConsultorioRepository medicoConsultorioRepository;

    @Mock
    private UsuarioRepository usuarioRepository;

    private HorarioMedicoService horarioMedicoService;

    /**
     * Construye el servicio con el componente de verdad sobre el repositorio de cuentas simulado: la
     * precedencia del médico del actor es lo que estas pruebas miden, así que sustituirla por un doble
     * dejaría sin ejercer la mitad del caso —el vínculo {@code usuario.medico_id}—.
     */
    @BeforeEach
    void construirElServicio() {
        horarioMedicoService = new HorarioMedicoService(horarioMedicoRepository, medicoRepository,
                consultorioRepository, medicoConsultorioRepository,
                new MedicoDelActor(usuarioRepository));
    }

    @Test
    @DisplayName("crear resuelve el médico, comprueba solapamientos y guarda el bloque mapeado")
    void crear_shouldSaveHorarioMappedFromRequest_whenMedicoExistsAndBlockIsFree() {
        var tenantId = UUID.randomUUID();
        var medicoId = UUID.randomUUID();
        var medico = medicoEn(organizacionConId(tenantId), medicoId);
        when(medicoRepository.buscarPorIdYOrganizacion(medicoId, tenantId)).thenReturn(Optional.of(medico));
        asignarElPrincipal(medico, tenantId);
        when(horarioMedicoRepository.contarSolapamientos(medicoId, tenantId, LUNES, NUEVE, DIEZ, NINGUN_ID))
                .thenReturn(0L);
        when(horarioMedicoRepository.save(any(HorarioMedico.class)))
                .thenAnswer(invocacion -> invocacion.getArgument(0));
        var request = request(LUNES, NUEVE, DIEZ, DURACION_TREINTA);

        var respuesta = horarioMedicoService.crear(adminDe(tenantId), medicoId, request);

        assertThat(respuesta.medicoId()).isEqualTo(medicoId);
        assertThat(respuesta.consultorioId()).isEqualTo(medico.getConsultorio().getId());
        assertThat(respuesta.consultorioNombre()).isEqualTo(CONSULTORIO_PRINCIPAL);
        assertThat(respuesta.diaSemana()).isEqualTo(LUNES);
        assertThat(respuesta.horaInicio()).isEqualTo(NUEVE);
        assertThat(respuesta.horaFin()).isEqualTo(DIEZ);
        assertThat(respuesta.duracionConsulta()).isEqualTo(DURACION_TREINTA);
        var captor = ArgumentCaptor.forClass(HorarioMedico.class);
        verify(horarioMedicoRepository).save(captor.capture());
        var guardado = captor.getValue();
        assertThat(guardado.getMedico()).isSameAs(medico);
        assertThat(guardado.getConsultorio()).isSameAs(medico.getConsultorio());
        assertThat(guardado.getOrganizacion())
                .as("la organización de la fila se toma del médico, nunca del cliente")
                .isSameAs(medico.getOrganizacion());
        assertThat(guardado.getDiaSemana()).isEqualTo(LUNES);
        assertThat(guardado.getHoraInicio()).isEqualTo(NUEVE);
        assertThat(guardado.getHoraFin()).isEqualTo(DIEZ);
        assertThat(guardado.getDuracionConsulta()).isEqualTo(DURACION_TREINTA);
    }

    @Test
    @DisplayName("crear lanza ResourceNotFoundException y no persiste nada cuando el médico no existe")
    void crear_shouldThrowResourceNotFoundExceptionAndNotSave_whenMedicoMissing() {
        var tenantId = UUID.randomUUID();
        var medicoId = UUID.randomUUID();
        when(medicoRepository.buscarPorIdYOrganizacion(medicoId, tenantId)).thenReturn(Optional.empty());
        var request = request(LUNES, NUEVE, DIEZ, DURACION_TREINTA);

        assertThatThrownBy(() -> horarioMedicoService.crear(adminDe(tenantId), medicoId, request))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Medico")
                .hasMessageContaining(medicoId.toString());
        verify(horarioMedicoRepository, never()).save(any(HorarioMedico.class));
        verify(horarioMedicoRepository, never()).contarSolapamientos(any(UUID.class), any(UUID.class),
                anyShort(), any(LocalTime.class), any(LocalTime.class), any(UUID.class));
    }

    @Test
    @DisplayName("crear de un médico de otra organización responde 404 y no persiste nada")
    void crear_shouldThrowResourceNotFoundException_whenMedicoBelongsToAnotherTenant() {
        var tenantDelToken = UUID.randomUUID();
        var tenantAjeno = UUID.randomUUID();
        var medicoId = UUID.randomUUID();
        var medicoFixture = medicoEn(organizacionConId(tenantAjeno));
        when(medicoRepository.buscarPorIdYOrganizacion(medicoId, tenantDelToken)).thenReturn(Optional.empty());
        var request = request(LUNES, NUEVE, DIEZ, DURACION_TREINTA);

        assertThatThrownBy(() -> horarioMedicoService.crear(adminDe(tenantDelToken), medicoId, request))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Medico")
                .hasMessageContaining(medicoId.toString());
        verify(horarioMedicoRepository, never()).save(any(HorarioMedico.class));
        verify(horarioMedicoRepository, never()).contarSolapamientos(any(UUID.class), any(UUID.class),
                anyShort(), any(LocalTime.class), any(LocalTime.class), any(UUID.class));
    }

    @Test
    @DisplayName("crear gana el 404 del médico aunque el rango también sea inválido: resuelve primero al dueño")
    void crear_shouldThrowResourceNotFoundExceptionBeforeRangeRule_whenBothFail() {
        var tenantId = UUID.randomUUID();
        var medicoId = UUID.randomUUID();
        when(medicoRepository.buscarPorIdYOrganizacion(medicoId, tenantId)).thenReturn(Optional.empty());
        var request = request(LUNES, DIEZ, NUEVE, DURACION_TREINTA);

        assertThatThrownBy(() -> horarioMedicoService.crear(adminDe(tenantId), medicoId, request))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Medico");
        verify(horarioMedicoRepository, never()).save(any(HorarioMedico.class));
    }

    @Test
    @DisplayName("crear con solapamiento consulta con el UUID todo ceros como idExcluido y no guarda")
    void crear_shouldThrowSolapamientoDeHorarioExceptionAndNotSave_whenBlockOverlaps() {
        var tenantId = UUID.randomUUID();
        var medicoId = UUID.randomUUID();
        var medicoFixture = medicoEn(organizacionConId(tenantId));
        when(medicoRepository.buscarPorIdYOrganizacion(medicoId, tenantId)).thenReturn(Optional.of(medicoFixture));
        when(horarioMedicoRepository.contarSolapamientos(any(UUID.class), any(UUID.class), anyShort(),
                any(LocalTime.class), any(LocalTime.class), any(UUID.class))).thenReturn(1L);
        var request = request(LUNES, NUEVE, DIEZ, DURACION_TREINTA);

        assertThatThrownBy(() -> horarioMedicoService.crear(adminDe(tenantId), medicoId, request))
                .isInstanceOf(SolapamientoDeHorarioException.class)
                .hasMessageContaining(NUEVE.toString())
                .hasMessageContaining(DIEZ.toString());
        verify(horarioMedicoRepository, never()).save(any(HorarioMedico.class));

        var captor = ArgumentCaptor.forClass(UUID.class);
        verify(horarioMedicoRepository).contarSolapamientos(eq(medicoId), eq(tenantId), eq(LUNES), eq(NUEVE),
                eq(DIEZ), captor.capture());
        assertThat(captor.getValue())
                .as("al crear no hay bloque propio que excluir; se pasa el UUID cero documentado")
                .isEqualTo(NINGUN_ID);
    }

    @Test
    @DisplayName("crear con rango invertido lanza RangoHorarioInvalidoException y no guarda")
    void crear_shouldThrowRangoHorarioInvalidoExceptionAndNotSave_whenInicioIsAfterFin() {
        var tenantId = UUID.randomUUID();
        var medicoId = UUID.randomUUID();
        var medicoFixture = medicoEn(organizacionConId(tenantId));
        when(medicoRepository.buscarPorIdYOrganizacion(medicoId, tenantId)).thenReturn(Optional.of(medicoFixture));
        var request = request(LUNES, DIEZ, NUEVE, DURACION_TREINTA);

        assertThatThrownBy(() -> horarioMedicoService.crear(adminDe(tenantId), medicoId, request))
                .isInstanceOf(RangoHorarioInvalidoException.class)
                .hasMessageContaining(DIEZ.toString())
                .hasMessageContaining(NUEVE.toString());
        verify(horarioMedicoRepository, never()).save(any(HorarioMedico.class));
        verify(horarioMedicoRepository, never()).contarSolapamientos(any(UUID.class), any(UUID.class),
                anyShort(), any(LocalTime.class), any(LocalTime.class), any(UUID.class));
    }

    @Test
    @DisplayName("crear con un bloque de duración cero lanza RangoHorarioInvalidoException y no guarda")
    void crear_shouldThrowRangoHorarioInvalidoExceptionAndNotSave_whenBlockHasZeroLength() {
        var tenantId = UUID.randomUUID();
        var medicoId = UUID.randomUUID();
        var medicoFixture = medicoEn(organizacionConId(tenantId));
        when(medicoRepository.buscarPorIdYOrganizacion(medicoId, tenantId)).thenReturn(Optional.of(medicoFixture));
        var request = request(LUNES, NUEVE, NUEVE, DURACION_TREINTA);

        assertThatThrownBy(() -> horarioMedicoService.crear(adminDe(tenantId), medicoId, request))
                .isInstanceOf(RangoHorarioInvalidoException.class);
        verify(horarioMedicoRepository, never()).save(any(HorarioMedico.class));
    }

    @Test
    @DisplayName("crear con duración fuera del conjunto permitido (25) lanza DuracionConsultaInvalidaException y no guarda")
    void crear_shouldThrowDuracionConsultaInvalidaExceptionAndNotSave_whenDuracionIsNotAllowed() {
        short veinticinco = 25;
        var tenantId = UUID.randomUUID();
        var medicoId = UUID.randomUUID();
        var medicoFixture = medicoEn(organizacionConId(tenantId));
        when(medicoRepository.buscarPorIdYOrganizacion(medicoId, tenantId)).thenReturn(Optional.of(medicoFixture));
        var request = request(LUNES, NUEVE, DIEZ, veinticinco);

        assertThatThrownBy(() -> horarioMedicoService.crear(adminDe(tenantId), medicoId, request))
                .isInstanceOf(DuracionConsultaInvalidaException.class)
                .hasMessageContaining("25");
        verify(horarioMedicoRepository, never()).save(any(HorarioMedico.class));
        verify(horarioMedicoRepository, never()).contarSolapamientos(any(UUID.class), any(UUID.class),
                anyShort(), any(LocalTime.class), any(LocalTime.class), any(UUID.class));
    }

    @Test
    @DisplayName("crear gana la regla de duración sobre el solapamiento: no llega a consultar solapamientos")
    void crear_shouldThrowDuracionConsultaInvalidaExceptionBeforeOverlapCheck_whenBothFail() {
        short cero = 0;
        var tenantId = UUID.randomUUID();
        var medicoId = UUID.randomUUID();
        var medicoFixture = medicoEn(organizacionConId(tenantId));
        when(medicoRepository.buscarPorIdYOrganizacion(medicoId, tenantId)).thenReturn(Optional.of(medicoFixture));
        var request = request(LUNES, NUEVE, DIEZ, cero);

        assertThatThrownBy(() -> horarioMedicoService.crear(adminDe(tenantId), medicoId, request))
                .isInstanceOf(DuracionConsultaInvalidaException.class)
                .hasMessageContaining("0");
        verify(horarioMedicoRepository, never()).contarSolapamientos(any(UUID.class), any(UUID.class),
                anyShort(), any(LocalTime.class), any(LocalTime.class), any(UUID.class));
        verify(horarioMedicoRepository, never()).save(any(HorarioMedico.class));
    }

    @Test
    @DisplayName("crear gana la regla del rango sobre la duración cuando las dos fallan a la vez")
    void crear_shouldThrowRangoHorarioInvalidoExceptionBeforeDurationRule_whenBothFail() {
        short veinticinco = 25;
        var tenantId = UUID.randomUUID();
        var medicoId = UUID.randomUUID();
        var medicoFixture = medicoEn(organizacionConId(tenantId));
        when(medicoRepository.buscarPorIdYOrganizacion(medicoId, tenantId)).thenReturn(Optional.of(medicoFixture));
        var request = request(LUNES, DIEZ, NUEVE, veinticinco);

        assertThatThrownBy(() -> horarioMedicoService.crear(adminDe(tenantId), medicoId, request))
                .isInstanceOf(RangoHorarioInvalidoException.class);
        verify(horarioMedicoRepository, never()).save(any(HorarioMedico.class));
    }

    @Test
    @DisplayName("crear acepta bloques adyacentes cuando la consulta de solapamientos devuelve 0 y guarda")
    void crear_shouldSave_whenNewBlockIsAdjacentToAnExistingOne() {
        var tenantId = UUID.randomUUID();
        var medicoId = UUID.randomUUID();
        var medico = medicoEn(organizacionConId(tenantId), medicoId);
        when(medicoRepository.buscarPorIdYOrganizacion(medicoId, tenantId)).thenReturn(Optional.of(medico));
        asignarElPrincipal(medico, tenantId);
        when(horarioMedicoRepository.contarSolapamientos(medicoId, tenantId, LUNES, DIEZ, ONCE, NINGUN_ID))
                .thenReturn(0L);
        when(horarioMedicoRepository.save(any(HorarioMedico.class)))
                .thenAnswer(invocacion -> invocacion.getArgument(0));
        var request = request(LUNES, DIEZ, ONCE, DURACION_TREINTA);

        assertThatCode(() -> horarioMedicoService.crear(adminDe(tenantId), medicoId, request))
                .doesNotThrowAnyException();

        verify(horarioMedicoRepository).save(any(HorarioMedico.class));
    }

    @Test
    @DisplayName("crear de un médico sobre su propia agenda funciona: el actor MEDICO dueño no se estorba a sí mismo")
    void crear_shouldSave_whenMedicoActorWritesToHisOwnAgenda() {
        var tenantId = UUID.randomUUID();
        var medicoId = UUID.randomUUID();
        var medico = medicoEn(organizacionConId(tenantId), medicoId);
        when(medicoRepository.buscarPorIdYOrganizacion(medicoId, tenantId)).thenReturn(Optional.of(medico));
        asignarElPrincipal(medico, tenantId);
        when(horarioMedicoRepository.contarSolapamientos(medicoId, tenantId, LUNES, NUEVE, DIEZ, NINGUN_ID))
                .thenReturn(0L);
        when(horarioMedicoRepository.save(any(HorarioMedico.class)))
                .thenAnswer(invocacion -> invocacion.getArgument(0));
        var request = request(LUNES, NUEVE, DIEZ, DURACION_TREINTA);

        var respuesta = horarioMedicoService.crear(medicoDe(tenantId, medicoId), medicoId, request);

        assertThat(respuesta.medicoId()).isEqualTo(medicoId);
        verify(horarioMedicoRepository).save(any(HorarioMedico.class));
    }

    @Test
    @DisplayName("crear en la agenda de otro médico con token MEDICO responde 403 con el motivo y no persiste nada")
    void crear_shouldThrowAgendaDeOtroMedico_whenMedicoActorWritesToAnotherMedicosAgenda() {
        var tenantId = UUID.randomUUID();
        var medicoPropio = UUID.randomUUID();
        var medicoAjeno = UUID.randomUUID();
        var medicoFixture = medicoEn(organizacionConId(tenantId));
        when(medicoRepository.buscarPorIdYOrganizacion(medicoAjeno, tenantId)).thenReturn(Optional.of(medicoFixture));
        var request = request(LUNES, NUEVE, DIEZ, DURACION_TREINTA);

        assertThatThrownBy(() -> horarioMedicoService.crear(medicoDe(tenantId, medicoPropio), medicoAjeno, request))
                .isInstanceOf(AgendaDeOtroMedicoException.class)
                .hasMessageContaining("horarios de su propia agenda");
        verify(horarioMedicoRepository, never()).save(any(HorarioMedico.class));
        verify(horarioMedicoRepository, never()).contarSolapamientos(any(UUID.class), any(UUID.class),
                anyShort(), any(LocalTime.class), any(LocalTime.class), any(UUID.class));
    }

    @Test
    @DisplayName("buscarPorId devuelve los seis campos del horario cuando existe")
    void buscarPorId_shouldReturnAllSixFields_whenHorarioExists() {
        var tenantId = UUID.randomUUID();
        var medicoId = UUID.randomUUID();
        var medico = medicoEn(organizacionConId(tenantId), medicoId);
        var horario = horarioConId(medico, LUNES, NUEVE, DIEZ, DURACION_TREINTA);
        var id = horario.getId();
        when(horarioMedicoRepository.buscarPorIdYOrganizacion(id, tenantId)).thenReturn(Optional.of(horario));

        var respuesta = horarioMedicoService.buscarPorId(adminDe(tenantId), id);

        assertThat(respuesta.id()).isEqualTo(id);
        assertThat(respuesta.medicoId()).isEqualTo(medicoId);
        assertThat(respuesta.diaSemana()).isEqualTo(LUNES);
        assertThat(respuesta.horaInicio()).isEqualTo(NUEVE);
        assertThat(respuesta.horaFin()).isEqualTo(DIEZ);
        assertThat(respuesta.duracionConsulta()).isEqualTo(DURACION_TREINTA);
    }

    @Test
    @DisplayName("buscarPorId lanza ResourceNotFoundException cuando el horario no existe")
    void buscarPorId_shouldThrowResourceNotFoundException_whenHorarioMissing() {
        var tenantId = UUID.randomUUID();
        var id = UUID.randomUUID();
        when(horarioMedicoRepository.buscarPorIdYOrganizacion(id, tenantId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> horarioMedicoService.buscarPorId(adminDe(tenantId), id))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Horario")
                .hasMessageContaining(id.toString());
    }

    @Test
    @DisplayName("buscarPorId de un bloque de otra organización responde 404 sin revelarlo")
    void buscarPorId_shouldThrowResourceNotFoundException_whenHorarioBelongsToAnotherTenant() {
        var tenantDelToken = UUID.randomUUID();
        var tenantAjeno = UUID.randomUUID();
        var horario = horarioConId(medicoEn(organizacionConId(tenantAjeno)), LUNES, NUEVE, DIEZ,
                DURACION_TREINTA);
        var id = horario.getId();
        when(horarioMedicoRepository.buscarPorIdYOrganizacion(id, tenantDelToken)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> horarioMedicoService.buscarPorId(adminDe(tenantDelToken), id))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Horario")
                .hasMessageContaining(id.toString());
    }

    @Test
    @DisplayName("buscarPorId de un bloque propio con token MEDICO devuelve 200")
    void buscarPorId_shouldReturnBlock_whenMedicoActorOwnsIt() {
        var tenantId = UUID.randomUUID();
        var medicoId = UUID.randomUUID();
        var horario = horarioConId(medicoEn(organizacionConId(tenantId), medicoId), LUNES, NUEVE, DIEZ,
                DURACION_TREINTA);
        var id = horario.getId();
        when(horarioMedicoRepository.buscarPorIdYOrganizacion(id, tenantId)).thenReturn(Optional.of(horario));

        var respuesta = horarioMedicoService.buscarPorId(medicoDe(tenantId, medicoId), id);

        assertThat(respuesta.id()).isEqualTo(id);
        assertThat(respuesta.medicoId()).isEqualTo(medicoId);
    }

    @Test
    @DisplayName("buscarPorId con el claim medicoId no consulta el vínculo de la cuenta")
    void buscarPorId_shouldNotReadTheLink_whenTheTokenCarriesTheClaim() {
        var tenantId = UUID.randomUUID();
        var medicoId = UUID.randomUUID();
        var horario = horarioConId(medicoEn(organizacionConId(tenantId), medicoId), LUNES, NUEVE, DIEZ,
                DURACION_TREINTA);
        var id = horario.getId();
        when(horarioMedicoRepository.buscarPorIdYOrganizacion(id, tenantId)).thenReturn(Optional.of(horario));

        var respuesta = horarioMedicoService.buscarPorId(medicoDe(tenantId, medicoId), id);

        assertThat(respuesta.medicoId()).isEqualTo(medicoId);
        verifyNoInteractions(usuarioRepository);
    }

    @Test
    @DisplayName("buscarPorId de un bloque de otro médico con token MEDICO responde 403 con el motivo")
    void buscarPorId_shouldThrowAgendaDeOtroMedico_whenBlockBelongsToAnotherMedico() {
        var tenantId = UUID.randomUUID();
        var medicoPropio = UUID.randomUUID();
        var horario = horarioConId(medicoEn(organizacionConId(tenantId), UUID.randomUUID()), LUNES, NUEVE,
                DIEZ, DURACION_TREINTA);
        var id = horario.getId();
        when(horarioMedicoRepository.buscarPorIdYOrganizacion(id, tenantId)).thenReturn(Optional.of(horario));

        assertThatThrownBy(() -> horarioMedicoService.buscarPorId(medicoDe(tenantId, medicoPropio), id))
                .isInstanceOf(AgendaDeOtroMedicoException.class)
                .hasMessageContaining("horarios de su propia agenda");
    }

    @Test
    @DisplayName("buscarPorId sin claim ni vínculo responde 403 con el motivo de la cuenta sin agenda")
    void buscarPorId_shouldThrowAgendaDeOtroMedico_whenThereIsNeitherClaimNorLink() {
        var tenantId = UUID.randomUUID();
        var horario = horarioConId(medicoEn(organizacionConId(tenantId), UUID.randomUUID()), LUNES, NUEVE,
                DIEZ, DURACION_TREINTA);
        var id = horario.getId();
        when(horarioMedicoRepository.buscarPorIdYOrganizacion(id, tenantId)).thenReturn(Optional.of(horario));
        when(usuarioRepository.buscarMedicoIdDeLaCuentaAutenticada(USUARIO_ID, tenantId))
                .thenReturn(Optional.empty());
        var actor = new AuthenticatedUser(USUARIO_ID, CORREO, ROL_MEDICO, tenantId, null);

        assertThatThrownBy(() -> horarioMedicoService.buscarPorId(actor, id))
                .as("sin claim ni vínculo no hay agenda propia, y conceder cualquiera sería peor que denegar")
                .isInstanceOf(AgendaDeOtroMedicoException.class)
                .hasMessageContaining("vinculada");
    }

    @Test
    @DisplayName("buscarPorId con token MEDICO sin claim resuelve el vínculo de la cuenta y devuelve el bloque")
    void buscarPorId_shouldReturnTheBlock_whenTheTokenHasNoClaimButTheAccountIsLinked() {
        var tenantId = UUID.randomUUID();
        var medicoId = UUID.randomUUID();
        var horario = horarioConId(medicoEn(organizacionConId(tenantId), medicoId), LUNES, NUEVE, DIEZ,
                DURACION_TREINTA);
        var id = horario.getId();
        when(horarioMedicoRepository.buscarPorIdYOrganizacion(id, tenantId)).thenReturn(Optional.of(horario));
        when(usuarioRepository.buscarMedicoIdDeLaCuentaAutenticada(USUARIO_ID, tenantId))
                .thenReturn(Optional.of(medicoId));
        var actor = new AuthenticatedUser(USUARIO_ID, CORREO, ROL_MEDICO, tenantId, null);

        var respuesta = horarioMedicoService.buscarPorId(actor, id);

        assertThat(respuesta.id())
                .as("el emisor no confirma que emita el claim: el vínculo de la cuenta es la segunda fuente")
                .isEqualTo(id);
        assertThat(respuesta.medicoId()).isEqualTo(medicoId);
        verify(usuarioRepository).buscarMedicoIdDeLaCuentaAutenticada(USUARIO_ID, tenantId);
    }

    @Test
    @DisplayName("listarPorMedico devuelve los bloques mapeados en el orden que entrega el repositorio")
    void listarPorMedico_shouldReturnMappedBlocks_whenMedicoExists() {
        var tenantId = UUID.randomUUID();
        var medicoId = UUID.randomUUID();
        var medico = medicoEn(organizacionConId(tenantId), medicoId);
        var lunes = horarioConId(medico, LUNES, NUEVE, DIEZ, DURACION_TREINTA);
        var martes = horarioConId(medico, MARTES, ONCE, DOCE, DURACION_TREINTA);
        when(medicoRepository.buscarPorIdYOrganizacion(medicoId, tenantId)).thenReturn(Optional.of(medico));
        when(horarioMedicoRepository.listarPorMedico(medicoId, tenantId)).thenReturn(List.of(lunes, martes));

        var respuestas = horarioMedicoService.listarPorMedico(adminDe(tenantId), medicoId);

        assertThat(respuestas)
                .extracting(HorarioMedicoResponse::diaSemana)
                .containsExactly(LUNES, MARTES);
        assertThat(respuestas)
                .allMatch(respuesta -> respuesta.medicoId().equals(medicoId));
        verify(horarioMedicoRepository).listarPorMedico(medicoId, tenantId);
    }

    @Test
    @DisplayName("listarPorMedico lanza ResourceNotFoundException y no consulta la lista cuando el médico no existe")
    void listarPorMedico_shouldThrowResourceNotFoundExceptionAndNotQuery_whenMedicoMissing() {
        var tenantId = UUID.randomUUID();
        var medicoId = UUID.randomUUID();
        when(medicoRepository.buscarPorIdYOrganizacion(medicoId, tenantId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> horarioMedicoService.listarPorMedico(adminDe(tenantId), medicoId))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Medico")
                .hasMessageContaining(medicoId.toString());
        verify(horarioMedicoRepository, never()).listarPorMedico(any(UUID.class), any(UUID.class));
    }

    @Test
    @DisplayName("listarPorMedico de un médico de otra organización responde 404 y no consulta la lista")
    void listarPorMedico_shouldThrowResourceNotFoundException_whenMedicoBelongsToAnotherTenant() {
        var tenantDelToken = UUID.randomUUID();
        var medicoId = UUID.randomUUID();
        var medicoFixture = medicoEn(organizacionConId(UUID.randomUUID()));
        when(medicoRepository.buscarPorIdYOrganizacion(medicoId, tenantDelToken)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> horarioMedicoService.listarPorMedico(adminDe(tenantDelToken), medicoId))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Medico")
                .hasMessageContaining(medicoId.toString());
        verify(horarioMedicoRepository, never()).listarPorMedico(any(UUID.class), any(UUID.class));
    }

    @Test
    @DisplayName("listarPorMedico de otro médico con token MEDICO responde 403 con el motivo y no consulta la lista")
    void listarPorMedico_shouldThrowAgendaDeOtroMedico_whenAgendaBelongsToAnotherMedico() {
        var tenantId = UUID.randomUUID();
        var medicoPropio = UUID.randomUUID();
        var medicoAjeno = UUID.randomUUID();
        var medicoFixture = medicoEn(organizacionConId(tenantId));
        when(medicoRepository.buscarPorIdYOrganizacion(medicoAjeno, tenantId)).thenReturn(Optional.of(medicoFixture));

        assertThatThrownBy(() -> horarioMedicoService.listarPorMedico(medicoDe(tenantId, medicoPropio), medicoAjeno))
                .isInstanceOf(AgendaDeOtroMedicoException.class)
                .hasMessageContaining("horarios de su propia agenda");
        verify(horarioMedicoRepository, never()).listarPorMedico(any(UUID.class), any(UUID.class));
    }

    @Test
    @DisplayName("el 404 por organización gana al 403 por propiedad: un MEDICO no confirma que el médico ajeno existe")
    void listarPorMedico_shouldThrowResourceNotFoundExceptionBeforeOwnershipRule_whenBothFail() {
        var tenantDelToken = UUID.randomUUID();
        var medicoAjeno = UUID.randomUUID();
        var medicoFixture = medicoEn(organizacionConId(UUID.randomUUID()));
        when(medicoRepository.buscarPorIdYOrganizacion(medicoAjeno, tenantDelToken))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> horarioMedicoService.listarPorMedico(
                medicoDe(tenantDelToken, UUID.randomUUID()), medicoAjeno))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Medico");
        verify(horarioMedicoRepository, never()).listarPorMedico(any(UUID.class), any(UUID.class));
    }

    @Test
    @DisplayName("actualizar reemplaza los cuatro campos editables y conserva id y médico")
    void actualizar_shouldReplaceEditableFieldsAndPreserveIdAndMedico() {
        var tenantId = UUID.randomUUID();
        var medicoId = UUID.randomUUID();
        var medico = medicoEn(organizacionConId(tenantId), medicoId);
        var horario = horarioConId(medico, LUNES, NUEVE, DIEZ, DURACION_TREINTA);
        var idOriginal = horario.getId();
        when(horarioMedicoRepository.buscarPorIdYOrganizacion(idOriginal, tenantId)).thenReturn(Optional.of(horario));
        when(horarioMedicoRepository.contarSolapamientos(medicoId, tenantId, MARTES, ONCE, DOCE, idOriginal))
                .thenReturn(0L);
        when(horarioMedicoRepository.save(any(HorarioMedico.class)))
                .thenAnswer(invocacion -> invocacion.getArgument(0));
        var request = request(MARTES, ONCE, DOCE, (short) 45);

        var respuesta = horarioMedicoService.actualizar(adminDe(tenantId), idOriginal, request);

        assertThat(respuesta.id()).isEqualTo(idOriginal);
        assertThat(respuesta.medicoId()).isEqualTo(medicoId);
        assertThat(respuesta.diaSemana()).isEqualTo(MARTES);
        assertThat(respuesta.horaInicio()).isEqualTo(ONCE);
        assertThat(respuesta.horaFin()).isEqualTo(DOCE);
        assertThat(respuesta.duracionConsulta()).isEqualTo((short) 45);

        var captor = ArgumentCaptor.forClass(HorarioMedico.class);
        verify(horarioMedicoRepository).save(captor.capture());
        var guardado = captor.getValue();
        assertThat(guardado.getId()).isEqualTo(idOriginal);
        assertThat(guardado.getMedico()).isSameAs(medico);
    }

    @Test
    @DisplayName("actualizar consulta el solapamiento excluyendo el id del propio bloque")
    void actualizar_shouldExcludeItsOwnIdWhenCheckingOverlap() {
        var tenantId = UUID.randomUUID();
        var medicoId = UUID.randomUUID();
        var medico = medicoEn(organizacionConId(tenantId), medicoId);
        var horario = horarioConId(medico, LUNES, NUEVE, DIEZ, DURACION_TREINTA);
        var idPropio = horario.getId();
        when(horarioMedicoRepository.buscarPorIdYOrganizacion(idPropio, tenantId)).thenReturn(Optional.of(horario));
        when(horarioMedicoRepository.contarSolapamientos(any(UUID.class), any(UUID.class), anyShort(),
                any(LocalTime.class), any(LocalTime.class), any(UUID.class))).thenReturn(0L);
        when(horarioMedicoRepository.save(any(HorarioMedico.class)))
                .thenAnswer(invocacion -> invocacion.getArgument(0));
        var request = request(LUNES, NUEVE, ONCE, DURACION_TREINTA);

        horarioMedicoService.actualizar(adminDe(tenantId), idPropio, request);

        verify(horarioMedicoRepository).contarSolapamientos(eq(medicoId), eq(tenantId), eq(LUNES), eq(NUEVE),
                eq(ONCE), eq(idPropio));
        verify(horarioMedicoRepository).save(horario);
    }

    @Test
    @DisplayName("actualizar el bloque propio con token MEDICO responde 200")
    void actualizar_shouldSucceed_whenMedicoActorEditsHisOwnBlock() {
        var tenantId = UUID.randomUUID();
        var medicoId = UUID.randomUUID();
        var medico = medicoEn(organizacionConId(tenantId), medicoId);
        var horario = horarioConId(medico, LUNES, NUEVE, DIEZ, DURACION_TREINTA);
        var idPropio = horario.getId();
        when(horarioMedicoRepository.buscarPorIdYOrganizacion(idPropio, tenantId)).thenReturn(Optional.of(horario));
        when(horarioMedicoRepository.contarSolapamientos(any(UUID.class), any(UUID.class), anyShort(),
                any(LocalTime.class), any(LocalTime.class), any(UUID.class))).thenReturn(0L);
        when(horarioMedicoRepository.save(any(HorarioMedico.class)))
                .thenAnswer(invocacion -> invocacion.getArgument(0));
        var request = request(MARTES, ONCE, DOCE, DURACION_TREINTA);

        var respuesta = horarioMedicoService.actualizar(medicoDe(tenantId, medicoId), idPropio, request);

        assertThat(respuesta.id()).isEqualTo(idPropio);
        assertThat(respuesta.diaSemana()).isEqualTo(MARTES);
        verify(horarioMedicoRepository).save(horario);
    }

    @Test
    @DisplayName("actualizar lanza ResourceNotFoundException y no guarda cuando el horario no existe")
    void actualizar_shouldThrowResourceNotFoundException_whenHorarioMissing() {
        var tenantId = UUID.randomUUID();
        var id = UUID.randomUUID();
        when(horarioMedicoRepository.buscarPorIdYOrganizacion(id, tenantId)).thenReturn(Optional.empty());
        var request = request(LUNES, NUEVE, DIEZ, DURACION_TREINTA);

        assertThatThrownBy(() -> horarioMedicoService.actualizar(adminDe(tenantId), id, request))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Horario")
                .hasMessageContaining(id.toString());
        verify(horarioMedicoRepository, never()).save(any(HorarioMedico.class));
    }

    @Test
    @DisplayName("actualizar un bloque de otra organización responde 404 y no guarda")
    void actualizar_shouldThrowResourceNotFoundException_whenBlockBelongsToAnotherTenant() {
        var tenantDelToken = UUID.randomUUID();
        var horario = horarioConId(medicoEn(organizacionConId(UUID.randomUUID())), LUNES, NUEVE, DIEZ,
                DURACION_TREINTA);
        var id = horario.getId();
        when(horarioMedicoRepository.buscarPorIdYOrganizacion(id, tenantDelToken)).thenReturn(Optional.empty());
        var request = request(MARTES, ONCE, DOCE, DURACION_TREINTA);

        assertThatThrownBy(() -> horarioMedicoService.actualizar(adminDe(tenantDelToken), id, request))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Horario")
                .hasMessageContaining(id.toString());
        verify(horarioMedicoRepository, never()).save(any(HorarioMedico.class));
    }

    @Test
    @DisplayName("actualizar el bloque de otro médico con token MEDICO responde 403 con el motivo y no guarda")
    void actualizar_shouldThrowAgendaDeOtroMedico_whenBlockBelongsToAnotherMedico() {
        var tenantId = UUID.randomUUID();
        var medicoPropio = UUID.randomUUID();
        var horario = horarioConId(medicoEn(organizacionConId(tenantId), UUID.randomUUID()), LUNES, NUEVE, DIEZ,
                DURACION_TREINTA);
        var id = horario.getId();
        when(horarioMedicoRepository.buscarPorIdYOrganizacion(id, tenantId)).thenReturn(Optional.of(horario));
        var request = request(MARTES, ONCE, DOCE, DURACION_TREINTA);

        assertThatThrownBy(() -> horarioMedicoService.actualizar(medicoDe(tenantId, medicoPropio), id, request))
                .isInstanceOf(AgendaDeOtroMedicoException.class)
                .hasMessageContaining("horarios de su propia agenda");
        verify(horarioMedicoRepository, never()).save(any(HorarioMedico.class));
        verify(horarioMedicoRepository, never()).contarSolapamientos(any(UUID.class), any(UUID.class),
                anyShort(), any(LocalTime.class), any(LocalTime.class), any(UUID.class));
    }

    @Test
    @DisplayName("actualizar con solapamiento lanza SolapamientoDeHorarioException y no guarda")
    void actualizar_shouldThrowSolapamientoDeHorarioExceptionAndNotSave_whenBlockOverlaps() {
        var tenantId = UUID.randomUUID();
        var medicoId = UUID.randomUUID();
        var medico = medicoEn(organizacionConId(tenantId), medicoId);
        var horario = horarioConId(medico, LUNES, NUEVE, DIEZ, DURACION_TREINTA);
        var idOriginal = horario.getId();
        when(horarioMedicoRepository.buscarPorIdYOrganizacion(idOriginal, tenantId)).thenReturn(Optional.of(horario));
        when(horarioMedicoRepository.contarSolapamientos(any(UUID.class), any(UUID.class), anyShort(),
                any(LocalTime.class), any(LocalTime.class), any(UUID.class))).thenReturn(1L);
        var request = request(LUNES, NUEVE, ONCE, DURACION_TREINTA);

        assertThatThrownBy(() -> horarioMedicoService.actualizar(adminDe(tenantId), idOriginal, request))
                .isInstanceOf(SolapamientoDeHorarioException.class);
        verify(horarioMedicoRepository, never()).save(any(HorarioMedico.class));
        assertThat(horario.getHoraFin()).isEqualTo(DIEZ);
    }

    @Test
    @DisplayName("actualizar con duración inválida lanza DuracionConsultaInvalidaException y no guarda")
    void actualizar_shouldThrowDuracionConsultaInvalidaExceptionAndNotSave_whenDuracionIsNotAllowed() {
        var tenantId = UUID.randomUUID();
        var horario = horarioConId(medicoEn(organizacionConId(tenantId)), LUNES, NUEVE, DIEZ, DURACION_TREINTA);
        var idOriginal = horario.getId();
        when(horarioMedicoRepository.buscarPorIdYOrganizacion(idOriginal, tenantId)).thenReturn(Optional.of(horario));
        var request = request(LUNES, NUEVE, ONCE, (short) 25);

        assertThatThrownBy(() -> horarioMedicoService.actualizar(adminDe(tenantId), idOriginal, request))
                .isInstanceOf(DuracionConsultaInvalidaException.class)
                .hasMessageContaining("25");
        verify(horarioMedicoRepository, never()).save(any(HorarioMedico.class));
        verify(horarioMedicoRepository, never()).contarSolapamientos(any(UUID.class), any(UUID.class),
                anyShort(), any(LocalTime.class), any(LocalTime.class), any(UUID.class));
    }

    @Test
    @DisplayName("eliminar borra el bloque existente")
    void eliminar_shouldDeleteHorario_whenHorarioExists() {
        var tenantId = UUID.randomUUID();
        var horario = horarioConId(medicoEn(organizacionConId(tenantId)), LUNES, NUEVE, DIEZ, DURACION_TREINTA);
        var id = horario.getId();
        when(horarioMedicoRepository.buscarPorIdYOrganizacion(id, tenantId)).thenReturn(Optional.of(horario));

        horarioMedicoService.eliminar(adminDe(tenantId), id);

        verify(horarioMedicoRepository).delete(horario);
    }

    @Test
    @DisplayName("eliminar el bloque propio con token MEDICO borra el bloque")
    void eliminar_shouldDeleteHorario_whenMedicoActorOwnsTheBlock() {
        var tenantId = UUID.randomUUID();
        var medicoId = UUID.randomUUID();
        var horario = horarioConId(medicoEn(organizacionConId(tenantId), medicoId), LUNES, NUEVE, DIEZ,
                DURACION_TREINTA);
        var id = horario.getId();
        when(horarioMedicoRepository.buscarPorIdYOrganizacion(id, tenantId)).thenReturn(Optional.of(horario));

        horarioMedicoService.eliminar(medicoDe(tenantId, medicoId), id);

        verify(horarioMedicoRepository).delete(horario);
    }

    @Test
    @DisplayName("eliminar lanza ResourceNotFoundException y no borra nada cuando el horario no existe")
    void eliminar_shouldThrowResourceNotFoundException_whenHorarioMissing() {
        var tenantId = UUID.randomUUID();
        var id = UUID.randomUUID();
        when(horarioMedicoRepository.buscarPorIdYOrganizacion(id, tenantId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> horarioMedicoService.eliminar(adminDe(tenantId), id))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Horario")
                .hasMessageContaining(id.toString());
        verify(horarioMedicoRepository, never()).delete(any(HorarioMedico.class));
    }

    @Test
    @DisplayName("eliminar un bloque de otra organización responde 404 y no borra nada")
    void eliminar_shouldThrowResourceNotFoundException_whenBlockBelongsToAnotherTenant() {
        var tenantDelToken = UUID.randomUUID();
        var horario = horarioConId(medicoEn(organizacionConId(UUID.randomUUID())), LUNES, NUEVE, DIEZ,
                DURACION_TREINTA);
        var id = horario.getId();
        when(horarioMedicoRepository.buscarPorIdYOrganizacion(id, tenantDelToken)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> horarioMedicoService.eliminar(adminDe(tenantDelToken), id))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Horario");
        verify(horarioMedicoRepository, never()).delete(any(HorarioMedico.class));
    }

    @Test
    @DisplayName("eliminar el bloque de otro médico con token MEDICO responde 403 con el motivo y no borra nada")
    void eliminar_shouldThrowAgendaDeOtroMedico_whenBlockBelongsToAnotherMedico() {
        var tenantId = UUID.randomUUID();
        var medicoPropio = UUID.randomUUID();
        var horario = horarioConId(medicoEn(organizacionConId(tenantId), UUID.randomUUID()), LUNES, NUEVE, DIEZ,
                DURACION_TREINTA);
        var id = horario.getId();
        when(horarioMedicoRepository.buscarPorIdYOrganizacion(id, tenantId)).thenReturn(Optional.of(horario));

        assertThatThrownBy(() -> horarioMedicoService.eliminar(medicoDe(tenantId, medicoPropio), id))
                .isInstanceOf(AgendaDeOtroMedicoException.class)
                .hasMessageContaining("horarios de su propia agenda");
        verify(horarioMedicoRepository, never()).delete(any(HorarioMedico.class));
    }

    @Test
    @DisplayName("crear con un consultorio explícito asignado guarda el bloque en ese consultorio")
    void crear_shouldUseTheRequestedConsultorio_whenItIsAssignedToTheMedico() {
        var tenantId = UUID.randomUUID();
        var medicoId = UUID.randomUUID();
        var medico = medicoEn(organizacionConId(tenantId), medicoId);
        var solicitado = consultorioConId(medico.getOrganizacion(), "Consultorio Norte");
        var consultorioId = solicitado.getId();
        var asignacion = new MedicoConsultorio(medico, solicitado, medico.getOrganizacion());
        when(medicoRepository.buscarPorIdYOrganizacion(medicoId, tenantId)).thenReturn(Optional.of(medico));
        when(consultorioRepository.buscarPorIdYOrganizacion(consultorioId, tenantId))
                .thenReturn(Optional.of(solicitado));
        when(medicoConsultorioRepository.buscarAsignacion(medicoId, consultorioId, tenantId))
                .thenReturn(Optional.of(asignacion));
        when(horarioMedicoRepository.contarSolapamientos(medicoId, tenantId, LUNES, NUEVE, DIEZ, NINGUN_ID))
                .thenReturn(0L);
        when(horarioMedicoRepository.save(any(HorarioMedico.class)))
                .thenAnswer(invocacion -> invocacion.getArgument(0));
        var request = request(LUNES, NUEVE, DIEZ, DURACION_TREINTA, consultorioId);

        var respuesta = horarioMedicoService.crear(adminDe(tenantId), medicoId, request);

        assertThat(respuesta.consultorioId()).isEqualTo(consultorioId);
        assertThat(respuesta.consultorioNombre()).isEqualTo("Consultorio Norte");
        var captor = ArgumentCaptor.forClass(HorarioMedico.class);
        verify(horarioMedicoRepository).save(captor.capture());
        assertThat(captor.getValue().getConsultorio())
                .as("el bloque se dicta en el consultorio pedido, no en el principal")
                .isSameAs(solicitado);
    }

    @Test
    @DisplayName("crear con un consultorio no asignado responde 409 con el motivo y no guarda nada")
    void crear_shouldThrowConsultorioNoAsignadoAlMedicoExceptionAndNotSave_whenConsultorioIsNotAssigned() {
        var tenantId = UUID.randomUUID();
        var medicoId = UUID.randomUUID();
        var medico = medicoEn(organizacionConId(tenantId), medicoId);
        var noAsignado = consultorioConId(medico.getOrganizacion(), "Consultorio Norte");
        var consultorioId = noAsignado.getId();
        when(medicoRepository.buscarPorIdYOrganizacion(medicoId, tenantId)).thenReturn(Optional.of(medico));
        when(consultorioRepository.buscarPorIdYOrganizacion(consultorioId, tenantId))
                .thenReturn(Optional.of(noAsignado));
        when(medicoConsultorioRepository.buscarAsignacion(medicoId, consultorioId, tenantId))
                .thenReturn(Optional.empty());
        when(horarioMedicoRepository.contarSolapamientos(medicoId, tenantId, LUNES, NUEVE, DIEZ, NINGUN_ID))
                .thenReturn(0L);
        var request = request(LUNES, NUEVE, DIEZ, DURACION_TREINTA, consultorioId);

        assertThatThrownBy(() -> horarioMedicoService.crear(adminDe(tenantId), medicoId, request))
                .isInstanceOf(ConsultorioNoAsignadoAlMedicoException.class)
                .hasMessageContaining(consultorioId.toString())
                .hasMessageContaining(medicoId.toString())
                .hasMessageContaining("asignarlo");
        verify(horarioMedicoRepository, never()).save(any(HorarioMedico.class));
    }

    @Test
    @DisplayName("crear con un consultorio principal sin asignación falla cerrado con 409 en vez de un error de integridad")
    void crear_shouldThrowConsultorioNoAsignadoAlMedicoException_whenThePrincipalIsNotAssigned() {
        var tenantId = UUID.randomUUID();
        var medicoId = UUID.randomUUID();
        var medico = medicoEn(organizacionConId(tenantId), medicoId);
        var idDelPrincipal = medico.getConsultorio().getId();
        when(medicoRepository.buscarPorIdYOrganizacion(medicoId, tenantId)).thenReturn(Optional.of(medico));
        when(medicoConsultorioRepository.buscarAsignacion(medicoId, idDelPrincipal, tenantId))
                .thenReturn(Optional.empty());
        when(horarioMedicoRepository.contarSolapamientos(medicoId, tenantId, LUNES, NUEVE, DIEZ, NINGUN_ID))
                .thenReturn(0L);
        var request = request(LUNES, NUEVE, DIEZ, DURACION_TREINTA);

        assertThatThrownBy(() -> horarioMedicoService.crear(adminDe(tenantId), medicoId, request))
                .isInstanceOf(ConsultorioNoAsignadoAlMedicoException.class)
                .hasMessageContaining(medicoId.toString());
        verify(horarioMedicoRepository, never()).save(any(HorarioMedico.class));
    }

    @Test
    @DisplayName("crear con un consultorio de otra organización responde 404 y no guarda nada")
    void crear_shouldThrowResourceNotFoundExceptionAndNotSave_whenRequestedConsultorioIsNotInTheTenant() {
        var tenantId = UUID.randomUUID();
        var medicoId = UUID.randomUUID();
        // El 404 del consultorio gana antes de leer el identificador del médico, así que la
        // fixture no necesita la identidad simulada.
        var medico = medicoEn(organizacionConId(tenantId));
        var consultorioId = UUID.randomUUID();
        when(medicoRepository.buscarPorIdYOrganizacion(medicoId, tenantId)).thenReturn(Optional.of(medico));
        when(consultorioRepository.buscarPorIdYOrganizacion(consultorioId, tenantId))
                .thenReturn(Optional.empty());
        when(horarioMedicoRepository.contarSolapamientos(medicoId, tenantId, LUNES, NUEVE, DIEZ, NINGUN_ID))
                .thenReturn(0L);
        var request = request(LUNES, NUEVE, DIEZ, DURACION_TREINTA, consultorioId);

        assertThatThrownBy(() -> horarioMedicoService.crear(adminDe(tenantId), medicoId, request))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Consultorio")
                .hasMessageContaining(consultorioId.toString());
        verify(horarioMedicoRepository, never()).save(any(HorarioMedico.class));
    }

    @Test
    @DisplayName("actualizar sin consultorioId conserva el consultorio actual del bloque")
    void actualizar_shouldKeepTheCurrentConsultorio_whenRequestHasNoConsultorioId() {
        var tenantId = UUID.randomUUID();
        var medicoId = UUID.randomUUID();
        var medico = medicoEn(organizacionConId(tenantId), medicoId);
        var secundario = consultorioConId(medico.getOrganizacion(), "Consultorio Norte");
        var horario = horarioConId(medico, secundario, LUNES, NUEVE, DIEZ, DURACION_TREINTA);
        var idOriginal = horario.getId();
        when(horarioMedicoRepository.buscarPorIdYOrganizacion(idOriginal, tenantId)).thenReturn(Optional.of(horario));
        when(horarioMedicoRepository.contarSolapamientos(any(UUID.class), any(UUID.class), anyShort(),
                any(LocalTime.class), any(LocalTime.class), any(UUID.class))).thenReturn(0L);
        when(horarioMedicoRepository.save(any(HorarioMedico.class)))
                .thenAnswer(invocacion -> invocacion.getArgument(0));
        var request = request(MARTES, ONCE, DOCE, DURACION_TREINTA);

        var respuesta = horarioMedicoService.actualizar(adminDe(tenantId), idOriginal, request);

        assertThat(respuesta.consultorioId())
                .as("un PUT que no nombra el consultorio no puede mover el bloque al principal sin avisar")
                .isEqualTo(secundario.getId());
        verify(consultorioRepository, never()).buscarPorIdYOrganizacion(any(UUID.class), any(UUID.class));
    }

    @Test
    @DisplayName("actualizar con un consultorio asignado mueve el bloque a ese consultorio")
    void actualizar_shouldMoveTheBlock_whenRequestedConsultorioIsAssigned() {
        var tenantId = UUID.randomUUID();
        var medicoId = UUID.randomUUID();
        var medico = medicoEn(organizacionConId(tenantId), medicoId);
        var principal = medico.getConsultorio();
        var secundario = consultorioConId(medico.getOrganizacion(), "Consultorio Norte");
        var consultorioId = secundario.getId();
        var horario = horarioConId(medico, principal, LUNES, NUEVE, DIEZ, DURACION_TREINTA);
        var idOriginal = horario.getId();
        var asignacion = new MedicoConsultorio(medico, secundario, medico.getOrganizacion());
        when(horarioMedicoRepository.buscarPorIdYOrganizacion(idOriginal, tenantId)).thenReturn(Optional.of(horario));
        when(consultorioRepository.buscarPorIdYOrganizacion(consultorioId, tenantId))
                .thenReturn(Optional.of(secundario));
        when(medicoConsultorioRepository.buscarAsignacion(medicoId, consultorioId, tenantId))
                .thenReturn(Optional.of(asignacion));
        when(horarioMedicoRepository.contarSolapamientos(any(UUID.class), any(UUID.class), anyShort(),
                any(LocalTime.class), any(LocalTime.class), any(UUID.class))).thenReturn(0L);
        when(horarioMedicoRepository.save(any(HorarioMedico.class)))
                .thenAnswer(invocacion -> invocacion.getArgument(0));
        var request = request(MARTES, ONCE, DOCE, DURACION_TREINTA, consultorioId);

        var respuesta = horarioMedicoService.actualizar(adminDe(tenantId), idOriginal, request);

        assertThat(respuesta.consultorioId()).isEqualTo(consultorioId);
        assertThat(respuesta.consultorioNombre()).isEqualTo("Consultorio Norte");
        verify(horarioMedicoRepository).save(horario);
        assertThat(horario.getConsultorio()).isSameAs(secundario);
    }

    @Test
    @DisplayName("actualizar con un consultorio no asignado responde 409 y conserva el bloque como estaba")
    void actualizar_shouldThrowConsultorioNoAsignadoAlMedicoException_whenConsultorioIsNotAssigned() {
        var tenantId = UUID.randomUUID();
        var medicoId = UUID.randomUUID();
        var medico = medicoEn(organizacionConId(tenantId), medicoId);
        var principal = medico.getConsultorio();
        var noAsignado = consultorioConId(medico.getOrganizacion(), "Consultorio Norte");
        var consultorioId = noAsignado.getId();
        var horario = horarioConId(medico, principal, LUNES, NUEVE, DIEZ, DURACION_TREINTA);
        var idOriginal = horario.getId();
        when(horarioMedicoRepository.buscarPorIdYOrganizacion(idOriginal, tenantId)).thenReturn(Optional.of(horario));
        when(consultorioRepository.buscarPorIdYOrganizacion(consultorioId, tenantId))
                .thenReturn(Optional.of(noAsignado));
        when(medicoConsultorioRepository.buscarAsignacion(medicoId, consultorioId, tenantId))
                .thenReturn(Optional.empty());
        when(horarioMedicoRepository.contarSolapamientos(any(UUID.class), any(UUID.class), anyShort(),
                any(LocalTime.class), any(LocalTime.class), any(UUID.class))).thenReturn(0L);
        var request = request(MARTES, ONCE, DOCE, DURACION_TREINTA, consultorioId);

        assertThatThrownBy(() -> horarioMedicoService.actualizar(adminDe(tenantId), idOriginal, request))
                .isInstanceOf(ConsultorioNoAsignadoAlMedicoException.class);
        verify(horarioMedicoRepository, never()).save(any(HorarioMedico.class));
        assertThat(horario.getConsultorio()).isSameAs(principal);
        assertThat(horario.getDiaSemana()).isEqualTo(LUNES);
    }

    @Test
    @DisplayName("crear en la agenda de un médico dado de baja responde 409 y no guarda (S10)")
    void crear_shouldThrowAgendaDeMedicoInactivo_whenMedicoIsInactive() {
        var tenantId = UUID.randomUUID();
        var medicoId = UUID.randomUUID();
        var medico = medicoEn(organizacionConId(tenantId));
        medico.desactivar();
        when(medicoRepository.buscarPorIdYOrganizacion(medicoId, tenantId)).thenReturn(Optional.of(medico));
        var request = request(LUNES, NUEVE, DIEZ, DURACION_TREINTA);

        assertThatThrownBy(() -> horarioMedicoService.crear(adminDe(tenantId), medicoId, request))
                .isInstanceOf(AgendaDeMedicoInactivoException.class)
                .hasMessageContaining("Reactiva primero al médico");
        verify(horarioMedicoRepository, never()).save(any(HorarioMedico.class));
        verify(horarioMedicoRepository, never()).contarSolapamientos(any(UUID.class), any(UUID.class),
                anyShort(), any(LocalTime.class), any(LocalTime.class), any(UUID.class));
    }

    @Test
    @DisplayName("crear en un consultorio dado de baja responde 409 y no guarda (S11)")
    void crear_shouldThrowConsultorioInactivo_whenTheTargetConsultorioIsInactive() {
        var tenantId = UUID.randomUUID();
        var medicoId = UUID.randomUUID();
        var medico = medicoEn(organizacionConId(tenantId));
        medico.getConsultorio().desactivar();
        when(medicoRepository.buscarPorIdYOrganizacion(medicoId, tenantId)).thenReturn(Optional.of(medico));
        when(horarioMedicoRepository.contarSolapamientos(any(UUID.class), any(UUID.class), anyShort(),
                any(LocalTime.class), any(LocalTime.class), any(UUID.class))).thenReturn(0L);
        var request = request(LUNES, NUEVE, DIEZ, DURACION_TREINTA);

        assertThatThrownBy(() -> horarioMedicoService.crear(adminDe(tenantId), medicoId, request))
                .isInstanceOf(ConsultorioInactivoParaBloqueException.class)
                .hasMessageContaining("Reactiva primero el consultorio");
        verify(horarioMedicoRepository, never()).save(any(HorarioMedico.class));
    }

    @Test
    @DisplayName("crear se permite cuando el consultorio pedido está activo y asignado (S11)")
    void crear_shouldPersist_whenTheTargetConsultorioIsActive() {
        var tenantId = UUID.randomUUID();
        var medicoId = UUID.randomUUID();
        var medico = medicoEn(organizacionConId(tenantId), medicoId);
        var norte = consultorioConId(medico.getOrganizacion(), "Consultorio Norte");
        when(medicoRepository.buscarPorIdYOrganizacion(medicoId, tenantId)).thenReturn(Optional.of(medico));
        when(consultorioRepository.buscarPorIdYOrganizacion(norte.getId(), tenantId))
                .thenReturn(Optional.of(norte));
        var asignacionAlNorte = new MedicoConsultorio(medico, norte, medico.getOrganizacion());
        when(medicoConsultorioRepository.buscarAsignacion(medicoId, norte.getId(), tenantId))
                .thenReturn(Optional.of(asignacionAlNorte));
        when(horarioMedicoRepository.contarSolapamientos(any(UUID.class), any(UUID.class), anyShort(),
                any(LocalTime.class), any(LocalTime.class), any(UUID.class))).thenReturn(0L);
        when(horarioMedicoRepository.save(any(HorarioMedico.class)))
                .thenAnswer(invocacion -> invocacion.getArgument(0));
        var request = request(LUNES, NUEVE, DIEZ, DURACION_TREINTA, norte.getId());

        var respuesta = horarioMedicoService.crear(adminDe(tenantId), medicoId, request);

        assertThat(respuesta.consultorioId()).isEqualTo(norte.getId());
        assertThat(respuesta.consultorioNombre()).isEqualTo("Consultorio Norte");
        verify(horarioMedicoRepository).save(any(HorarioMedico.class));
    }

    @Test
    @DisplayName("actualizar un bloque de un médico dado de baja responde 409 y no guarda (S10)")
    void actualizar_shouldThrowAgendaDeMedicoInactivo_whenMedicoIsInactive() {
        var tenantId = UUID.randomUUID();
        var medico = medicoEn(organizacionConId(tenantId), UUID.randomUUID());
        var horario = horarioConId(medico, LUNES, NUEVE, DIEZ, DURACION_TREINTA);
        medico.desactivar();
        when(horarioMedicoRepository.buscarPorIdYOrganizacion(horario.getId(), tenantId)).thenReturn(Optional.of(horario));
        var request = request(LUNES, NUEVE, ONCE, DURACION_TREINTA);

        assertThatThrownBy(() -> horarioMedicoService.actualizar(adminDe(tenantId), horario.getId(), request))
                .isInstanceOf(AgendaDeMedicoInactivoException.class)
                .hasMessageContaining("Reactiva primero al médico");
        assertThat(horario.getHoraFin())
                .as("un rechazo no debe mover el bloque")
                .isEqualTo(DIEZ);
        verify(horarioMedicoRepository, never()).save(any(HorarioMedico.class));
    }

    @Test
    @DisplayName("mover un bloque a un consultorio dado de baja responde 409 y no guarda (S11)")
    void actualizar_shouldThrowConsultorioInactivo_whenMovingToAnInactiveConsultorio() {
        var tenantId = UUID.randomUUID();
        var medico = medicoEn(organizacionConId(tenantId), UUID.randomUUID());
        var norte = consultorioConId(medico.getOrganizacion(), "Consultorio Norte");
        norte.desactivar();
        var horario = horarioConId(medico, LUNES, NUEVE, DIEZ, DURACION_TREINTA);
        when(horarioMedicoRepository.buscarPorIdYOrganizacion(horario.getId(), tenantId)).thenReturn(Optional.of(horario));
        when(consultorioRepository.buscarPorIdYOrganizacion(norte.getId(), tenantId))
                .thenReturn(Optional.of(norte));
        when(horarioMedicoRepository.contarSolapamientos(any(UUID.class), any(UUID.class), anyShort(),
                any(LocalTime.class), any(LocalTime.class), any(UUID.class))).thenReturn(0L);
        var request = request(LUNES, NUEVE, DIEZ, DURACION_TREINTA, norte.getId());

        assertThatThrownBy(() -> horarioMedicoService.actualizar(adminDe(tenantId), horario.getId(), request))
                .isInstanceOf(ConsultorioInactivoParaBloqueException.class)
                .hasMessageContaining("Reactiva primero el consultorio");
        assertThat(horario.getConsultorio().getId())
                .as("un rechazo no debe mover el bloque de consultorio")
                .isEqualTo(medico.getConsultorio().getId());
        verify(horarioMedicoRepository, never()).save(any(HorarioMedico.class));
    }

    @Test
    @DisplayName("eliminar el bloque de un médico dado de baja se permite: hay que poder limpiar (S10)")
    void eliminar_shouldAllowDeletingAblock_whenTheMedicoIsInactive() {
        var tenantId = UUID.randomUUID();
        var medico = medicoEn(organizacionConId(tenantId), UUID.randomUUID());
        var horario = horarioConId(medico, LUNES, NUEVE, DIEZ, DURACION_TREINTA);
        medico.desactivar();
        when(horarioMedicoRepository.buscarPorIdYOrganizacion(horario.getId(), tenantId)).thenReturn(Optional.of(horario));

        horarioMedicoService.eliminar(adminDe(tenantId), horario.getId());

        verify(horarioMedicoRepository).delete(horario);
    }

    @Test
    @DisplayName("buscarPorId resuelve el bloque con el tenant del token, sin comparar la organización")
    void buscarPorId_shouldResolveTheBlockWithTheTenantOfTheToken() {
        var tenantId = UUID.randomUUID();
        var id = UUID.randomUUID();
        when(horarioMedicoRepository.buscarPorIdYOrganizacion(id, tenantId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> horarioMedicoService.buscarPorId(adminDe(tenantId), id))
                .isInstanceOf(ResourceNotFoundException.class);

        verify(horarioMedicoRepository).buscarPorIdYOrganizacion(id, tenantId);
        verify(horarioMedicoRepository, never()).findById(any(UUID.class));
    }

    @Test
    @DisplayName("listarPorMedico resuelve al médico con el tenant del token, sin comparar la organización")
    void listarPorMedico_shouldResolveTheMedicoWithTheTenantOfTheToken() {
        var tenantId = UUID.randomUUID();
        var medicoId = UUID.randomUUID();
        when(medicoRepository.buscarPorIdYOrganizacion(medicoId, tenantId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> horarioMedicoService.listarPorMedico(adminDe(tenantId), medicoId))
                .isInstanceOf(ResourceNotFoundException.class);

        verify(medicoRepository).buscarPorIdYOrganizacion(medicoId, tenantId);
        verify(medicoRepository, never()).findById(any(UUID.class));
    }

    /**
     * Actor {@code ADMIN} del tenant indicado.
     *
     * @param tenantId organización del token
     * @return el principal que deja el filtro JWT para un administrador
     */
    private static AuthenticatedUser adminDe(UUID tenantId) {
        return new AuthenticatedUser(UUID.randomUUID(), CORREO, ROL_ADMIN, tenantId, null);
    }

    /**
     * Actor {@code MEDICO} del tenant y con el médico indicados.
     *
     * @param tenantId organización del token
     * @param medicoId claim {@code medicoId}; {@code null} simula el token de un médico que no
     *                 lo trae
     * @return el principal que deja el filtro JWT para un médico
     */
    private static AuthenticatedUser medicoDe(UUID tenantId, UUID medicoId) {
        return new AuthenticatedUser(UUID.randomUUID(), CORREO, ROL_MEDICO, tenantId, medicoId);
    }

    /**
     * Request válido con el bloque indicado, en el consultorio principal del médico.
     */
    private static HorarioMedicoRequest request(short diaSemana, LocalTime horaInicio, LocalTime horaFin,
            short duracionConsulta) {
        return request(diaSemana, horaInicio, horaFin, duracionConsulta, null);
    }

    /**
     * Request válido con el bloque indicado y un consultorio explícito.
     */
    private static HorarioMedicoRequest request(short diaSemana, LocalTime horaInicio, LocalTime horaFin,
            short duracionConsulta, UUID consultorioId) {
        return new HorarioMedicoRequest(diaSemana, horaInicio, horaFin, duracionConsulta, consultorioId);
    }

    /**
     * Simula la asignación del consultorio principal al médico, que el alta del médico deja
     * escrita: sin esa fila, un bloque en el consultorio principal no puede existir.
     *
     * @param medico   médico al que se le asigna su principal
     * @param tenantId organización del token
     */
    private void asignarElPrincipal(Medico medico, UUID tenantId) {
        var principal = medico.getConsultorio();
        var asignacion = new MedicoConsultorio(medico, principal, medico.getOrganizacion());
        var idDelMedico = medico.getId();
        var idDelPrincipal = principal.getId();
        when(medicoConsultorioRepository.buscarAsignacion(idDelMedico, idDelPrincipal, tenantId))
                .thenReturn(Optional.of(asignacion));
    }

    /**
     * Organización con identidad simulada mediante un espía: es el tenant contra el que el
     * servicio compara la organización del médico.
     *
     * <p>La simulación de {@code getId()} es {@code lenient} a propósito: el servicio ya no lee
     * la organización de la fila para compararla con el tenant —el filtro viaja en el
     * {@code WHERE} de la consulta—, así que en las pruebas cuyo desenlace no depende de ese
     * identificador la simulación queda sin uso. Fallar por eso sería fallar por un motivo que
     * la prueba no está midiendo.</p>
     *
     * @param organizacionId identificador que devolverá {@code getId()}
     * @return la organización espía
     */
    private static Organizacion organizacionConId(UUID organizacionId) {
        var organizacion = spy(new Organizacion("Clínica Demo", PlanTipo.CLINICA, null));
        lenient().doReturn(organizacionId).when(organizacion).getId();
        return organizacion;
    }

    /**
     * Médico transitorio de la organización indicada. Se usa cuando la prueba no lee su
     * identificador.
     *
     * @param organizacion organización dueña
     * @return el médico transitorio
     */
    private static Medico medicoEn(Organizacion organizacion) {
        var consultorio = consultorioConId(organizacion, CONSULTORIO_PRINCIPAL);
        return new Medico(organizacion, consultorio, "Dra. Ana Torres", "Cardiología", "1234567",
                "+52 55 1111 2222", new BigDecimal("500.00"));
    }

    /**
     * Consultorio con identidad simulada mediante un espía. La identidad importa porque el
     * servicio resuelve el consultorio del bloque y comprueba su asignación por identificador.
     *
     * @param organizacion organización dueña del consultorio
     * @param nombre       nombre del consultorio
     * @return el consultorio espía
     */
    private static Consultorio consultorioConId(Organizacion organizacion, String nombre) {
        var consultorio = spy(new Consultorio(organizacion, nombre, null, null));
        // La identidad solo la lee la prueba que la necesita; el espía se crea siempre para no
        // bifurcar las fixtures, así que el stub no puede exigirse usado en todas.
        lenient().doReturn(UUID.randomUUID()).when(consultorio).getId();
        return consultorio;
    }

    /**
     * Médico de la organización indicada, con identidad simulada mediante un espía para
     * respetar la prohibición de poblar entidades por reflexión.
     *
     * @param organizacion organización dueña
     * @param medicoId     identificador que devolverá {@code getId()}
     * @return el médico espía
     */
    private static Medico medicoEn(Organizacion organizacion, UUID medicoId) {
        var medico = spy(medicoEn(organizacion));
        doReturn(medicoId).when(medico).getId();
        return medico;
    }

    /**
     * Bloque de disponibilidad con identidad simulada mediante un espía.
     */
    private static HorarioMedico horarioConId(Medico medico, short diaSemana, LocalTime horaInicio,
            LocalTime horaFin, short duracionConsulta) {
        return horarioConId(medico, medico.getConsultorio(), diaSemana, horaInicio, horaFin, duracionConsulta);
    }

    /**
     * Bloque de disponibilidad con identidad simulada, dictado en el consultorio indicado.
     */
    private static HorarioMedico horarioConId(Medico medico, Consultorio consultorio, short diaSemana,
            LocalTime horaInicio, LocalTime horaFin, short duracionConsulta) {
        var horario = spy(new HorarioMedico(medico, consultorio, diaSemana, horaInicio, horaFin,
                duracionConsulta));
        doReturn(UUID.randomUUID()).when(horario).getId();
        return horario;
    }
}
