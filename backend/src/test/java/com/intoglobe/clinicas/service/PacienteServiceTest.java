package com.intoglobe.clinicas.service;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.AccessDeniedException;

import com.intoglobe.clinicas.dto.request.PacienteRequest;
import com.intoglobe.clinicas.dto.response.PacienteResponse;
import com.intoglobe.clinicas.exception.CurpDuplicadaEnOrganizacionException;
import com.intoglobe.clinicas.exception.ResourceNotFoundException;
import com.intoglobe.clinicas.integracion.audit.ActorDeLaPeticion;
import com.intoglobe.clinicas.integracion.audit.RegistroDeAuditoria;
import com.intoglobe.clinicas.model.Organizacion;
import com.intoglobe.clinicas.model.Paciente;
import com.intoglobe.clinicas.model.PlanTipo;
import com.intoglobe.clinicas.paginacion.Pagina;
import com.intoglobe.clinicas.paginacion.PeticionDePagina;
import com.intoglobe.clinicas.paginacion.PropiedadesDePaginacion;
import com.intoglobe.clinicas.repository.OrganizacionRepository;
import com.intoglobe.clinicas.repository.PacienteRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Pruebas unitarias de {@link PacienteService} y del mapeo que orquesta.
 *
 * <p>No levantan contexto de Spring: los dos repositorios se simulan con Mockito. La
 * identidad ({@code id}) y {@code createdAt} los asigna Hibernate al persistir y la
 * entidad no expone setters, así que las fixtures con aspecto de registro persistido
 * las aportan espías de Mockito ({@code spy} más {@code doReturn}). Poblar la entidad
 * por reflexión está prohibido en este módulo: no se usa {@code ReflectionTestUtils}
 * ni reflexión propia.</p>
 *
 * <p>El acotamiento por tenant se prueba en las dos direcciones que fija D5. La
 * organización del <em>path</em> distinta del tenant del token responde
 * {@link AccessDeniedException} —403— sin consultar la base: el path es una afirmación del
 * cliente y desmentirla no cuesta ninguna lectura. Un <em>paciente</em> pedido por id que
 * es de otra organización responde {@link ResourceNotFoundException} —404—, igual que un
 * id inexistente, porque un 403 confirmaría que existe en otra clínica. En ambos casos la
 * operación rechazada no persiste nada ni consulta el listado.</p>
 *
 * <p>Las validaciones Jakarta ({@code @NotBlank}, {@code @Size}, {@code @Pattern}) no se
 * prueban aquí: son del DTO y se ejercitan en los tests MVC de S3.</p>
 *
 * <p><strong>La auditoría se simula.</strong> El puerto {@link RegistroDeAuditoria} entra como
 * mock porque lo que estas pruebas fijan es el comportamiento de negocio (qué se guarda, qué se
 * rechaza, qué campos cambian), no la forma del evento. Las reglas de auditoría —acción, actor,
 * tenant, conteo del listado, ausencia de contenido clínico y fallo del registrador— se prueban
 * en {@code integracion.audit.AuditoriaDePacientesTest}, que es donde el evento es el objeto de
 * la prueba.</p>
 */
@ExtendWith(MockitoExtension.class)
class PacienteServiceTest {

    private static final String CURP = "SASC850101MDFRRN01";

    /** Claim {@code sub} de las peticiones simuladas: la identidad del usuario autenticado. */
    private static final UUID USUARIO_ID = UUID.fromString("9f0d2c4a-1b2e-4c7d-9a11-5b7f3e2d1a01");

    @Mock
    private PacienteRepository pacienteRepository;

    @Mock
    private OrganizacionRepository organizacionRepository;

    @Mock
    private RegistroDeAuditoria registroDeAuditoria;

    @InjectMocks
    private PacienteService pacienteService;

    @Test
    @DisplayName("crear resuelve la organización, guarda el paciente y devuelve su representación")
    void crear_shouldSavePacienteAndReturnResponse_whenOrganizationExists() {
        var organizacionId = UUID.randomUUID();
        var organizacion = organizacionConId(organizacionId);
        when(organizacionRepository.findById(organizacionId)).thenReturn(Optional.of(organizacion));
        when(pacienteRepository.save(any(Paciente.class))).thenAnswer(invocacion -> pacienteGuardado(invocacion.getArgument(0)));

        var respuesta = pacienteService.crear(organizacionId, actorDe(organizacionId), requestCompleto());

        assertThat(respuesta.organizacionId()).isEqualTo(organizacionId);
        assertThat(respuesta.nombre()).isEqualTo("María López Ramírez");
        assertThat(respuesta.telefono()).isEqualTo("+52 55 5555 4321");
        assertThat(respuesta.fechaNacimiento()).isEqualTo(LocalDate.of(1985, 3, 14));
        assertThat(respuesta.sexo()).isEqualTo("F");
        assertThat(respuesta.email()).isEqualTo("maria.lopez@example.com");
        assertThat(respuesta.notas()).isEqualTo("Alergia a la penicilina");
        assertThat(respuesta.activo()).isTrue();
        verify(pacienteRepository).save(any(Paciente.class));
    }

    @Test
    @DisplayName("crear lanza ResourceNotFoundException y no persiste nada cuando la organización no existe")
    void crear_shouldThrowResourceNotFoundExceptionAndNotSave_whenOrganizationMissing() {
        var organizacionId = UUID.randomUUID();
        when(organizacionRepository.findById(organizacionId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> pacienteService.crear(organizacionId, actorDe(organizacionId), requestCompleto()))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Organizacion")
                .hasMessageContaining(organizacionId.toString());
        verify(pacienteRepository, never()).save(any(Paciente.class));
    }

    @Test
    @DisplayName("crear con la organización de otro tenant responde 403 y no consulta ni persiste nada")
    void crear_shouldThrowAccessDeniedAndNotSave_whenOrganizationBelongsToAnotherTenant() {
        var organizacionAjena = UUID.randomUUID();
        var tenantId = UUID.randomUUID();

        assertThatThrownBy(() -> pacienteService.crear(organizacionAjena, actorDe(tenantId), requestCompleto()))
                .as("el path es una afirmación del cliente: desmentirla no cuesta ninguna lectura")
                .isInstanceOf(AccessDeniedException.class);
        verify(organizacionRepository, never()).findById(any(UUID.class));
        verify(pacienteRepository, never()).save(any(Paciente.class));
    }

    @Test
    @DisplayName("buscarPorId devuelve los diez campos del paciente cuando existe en el tenant")
    void buscarPorId_shouldReturnAllTenFields_whenPacienteExists() {
        var organizacionId = UUID.randomUUID();
        var organizacion = organizacionConId(organizacionId);
        var paciente = pacientePersistido(organizacion);
        var createdAt = OffsetDateTime.parse("2025-01-15T10:30:00-06:00");
        doReturn(createdAt).when(paciente).getCreatedAt();
        when(pacienteRepository.buscarPorIdYOrganizacion(paciente.getId(), organizacionId)).thenReturn(Optional.of(paciente));

        var respuesta = pacienteService.buscarPorId(paciente.getId(), actorDe(organizacionId));

        assertThat(respuesta.id()).isEqualTo(paciente.getId());
        assertThat(respuesta.organizacionId()).isEqualTo(organizacionId);
        assertThat(respuesta.nombre()).isEqualTo("María López Ramírez");
        assertThat(respuesta.telefono()).isEqualTo("+52 55 5555 4321");
        assertThat(respuesta.fechaNacimiento()).isEqualTo(LocalDate.of(1985, 3, 14));
        assertThat(respuesta.sexo()).isEqualTo("F");
        assertThat(respuesta.email()).isEqualTo("maria.lopez@example.com");
        assertThat(respuesta.notas()).isEqualTo("Alergia a la penicilina");
        assertThat(respuesta.activo()).isTrue();
        assertThat(respuesta.createdAt()).isEqualTo(createdAt);
    }

    @Test
    @DisplayName("buscarPorId lanza ResourceNotFoundException cuando el paciente no existe")
    void buscarPorId_shouldThrowResourceNotFoundException_whenPacienteMissing() {
        var id = UUID.randomUUID();
        var tenantId = UUID.randomUUID();
        when(pacienteRepository.buscarPorIdYOrganizacion(id, tenantId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> pacienteService.buscarPorId(id, actorDe(tenantId)))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Paciente")
                .hasMessageContaining(id.toString());
    }

    @Test
    @DisplayName("buscarPorId de un paciente de otro tenant lanza ResourceNotFoundException (404, no 403)")
    void buscarPorId_shouldThrowResourceNotFound_whenPacienteBelongsToAnotherTenant() {
        var organizacion = organizacionConId(UUID.randomUUID());
        var paciente = pacientePersistido(organizacion);
        var otroTenant = UUID.randomUUID();
        // La fila es de otra organización y la consulta acotada no la devuelve: el cliente
        // recibe el mismo 404 que un id inexistente.
        when(pacienteRepository.buscarPorIdYOrganizacion(paciente.getId(), otroTenant)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> pacienteService.buscarPorId(paciente.getId(), actorDe(otroTenant)))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Paciente")
                .hasMessageContaining(paciente.getId().toString());
        verify(pacienteRepository).buscarPorIdYOrganizacion(paciente.getId(), otroTenant);
    }

    @Test
    @DisplayName("listarPorOrganizacion devuelve los pacientes activos mapeados cuando la organización existe")
    void listarPorOrganizacion_shouldReturnMappedPacientes_whenOrganizationExists() {
        var organizacionId = UUID.randomUUID();
        var organizacion = organizacionConId(organizacionId);
        var primero = pacientePersistidoConNombre(organizacion, "Ana Alfa");
        var segundo = pacientePersistidoConNombre(organizacion, "Beto Beta");
        when(organizacionRepository.findById(organizacionId)).thenReturn(Optional.of(organizacion));
        when(pacienteRepository.listarActivosPorOrganizacion(organizacionId))
                .thenReturn(List.of(primero, segundo));

        var respuestas = pacienteService.listarPorOrganizacion(organizacionId, actorDe(organizacionId));

        assertThat(respuestas)
                .extracting(PacienteResponse::nombre)
                .containsExactly("Ana Alfa", "Beto Beta");
        assertThat(respuestas)
                .allMatch(PacienteResponse::activo)
                .allMatch(respuesta -> respuesta.organizacionId().equals(organizacionId));
        verify(pacienteRepository).listarActivosPorOrganizacion(organizacionId);
    }

    @Test
    @DisplayName("listarPorOrganizacion lanza ResourceNotFoundException y no consulta la lista cuando la organización no existe")
    void listarPorOrganizacion_shouldThrowResourceNotFoundExceptionAndNotQuery_whenOrganizationMissing() {
        var organizacionId = UUID.randomUUID();
        when(organizacionRepository.findById(organizacionId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> pacienteService.listarPorOrganizacion(organizacionId, actorDe(organizacionId)))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Organizacion")
                .hasMessageContaining(organizacionId.toString());
        verify(pacienteRepository, never()).listarActivosPorOrganizacion(any(UUID.class));
    }

    @Test
    @DisplayName("listarPorOrganizacion de otro tenant responde 403 sin consultar el listado")
    void listarPorOrganizacion_shouldThrowAccessDeniedAndNotQuery_whenAnotherTenant() {
        var organizacionAjena = UUID.randomUUID();
        var tenantId = UUID.randomUUID();

        assertThatThrownBy(() -> pacienteService.listarPorOrganizacion(organizacionAjena, actorDe(tenantId),
                false, PeticionDePagina.sinParametros()))
                .as("el path es una afirmación del cliente: desmentirla no cuesta ninguna lectura")
                .isInstanceOf(AccessDeniedException.class);
        verify(organizacionRepository, never()).findById(any(UUID.class));
        verify(pacienteRepository, never()).paginarActivosPorOrganizacion(any(UUID.class), any(Pageable.class));
        verify(pacienteRepository, never()).listarActivosPorOrganizacion(any(UUID.class));
    }

    @Test
    @DisplayName("sin parámetros de página el listado conserva la consulta de siempre y su total")
    void listarPorOrganizacion_shouldKeepTheCurrentQuery_whenNotPaginated() {
        var organizacionId = UUID.randomUUID();
        var organizacion = organizacionConId(organizacionId);
        var primero = pacientePersistidoConNombre(organizacion, "Ana Alfa");
        var segundo = pacientePersistidoConNombre(organizacion, "Beto Beta");
        when(organizacionRepository.findById(organizacionId)).thenReturn(Optional.of(organizacion));
        when(pacienteRepository.listarActivosPorOrganizacion(organizacionId))
                .thenReturn(List.of(primero, segundo));

        Pagina<PacienteResponse> pagina = pacienteService.listarPorOrganizacion(organizacionId,
                actorDe(organizacionId), false, PeticionDePagina.sinParametros());

        assertThat(pagina.paginada()).isFalse();
        assertThat(pagina.total()).isEqualTo(2);
        assertThat(pagina.contenido()).extracting(PacienteResponse::nombre)
                .containsExactly("Ana Alfa", "Beto Beta");
        verify(pacienteRepository, never()).paginarActivosPorOrganizacion(any(UUID.class), any(Pageable.class));
    }

    @Test
    @DisplayName("con ventana el repositorio recibe el Pageable: no se pagina en memoria")
    void listarPorOrganizacion_shouldPassThePageableToTheRepository_whenPaginated() {
        var organizacionId = UUID.randomUUID();
        var organizacion = organizacionConId(organizacionId);
        var quinto = pacientePersistidoConNombre(organizacion, "Eva Epsilon");
        when(organizacionRepository.findById(organizacionId)).thenReturn(Optional.of(organizacion));
        when(pacienteRepository.paginarActivosPorOrganizacion(eq(organizacionId), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(quinto),
                        PageRequest.of(2, 2, Sort.by("nombre", "id")), 5));

        Pagina<PacienteResponse> pagina = pacienteService.listarPorOrganizacion(organizacionId,
                actorDe(organizacionId), false, PeticionDePagina.desde("2", "2", null,
                        new PropiedadesDePaginacion(50, 200)));

        var captor = ArgumentCaptor.forClass(Pageable.class);
        verify(pacienteRepository).paginarActivosPorOrganizacion(eq(organizacionId), captor.capture());
        assertThat(captor.getValue().getPageNumber()).isEqualTo(2);
        assertThat(captor.getValue().getPageSize()).isEqualTo(2);
        assertThat(captor.getValue().getOffset())
                .as("el desplazamiento viaja a la consulta: el recorte no ocurre en memoria")
                .isEqualTo(4);
        assertThat(captor.getValue().getSort()).extracting(Sort.Order::getProperty)
                .as("el orden por omisión sigue siendo nombre ascendente")
                .containsExactly("nombre", "id");
        verify(pacienteRepository, never()).listarActivosPorOrganizacion(any(UUID.class));

        assertThat(pagina.total())
                .as("el total es el del filtro, no el de la página")
                .isEqualTo(5);
        assertThat(pagina.contenido()).hasSize(1);
        assertThat(pagina.paginada()).isTrue();
        assertThat(pagina.pagina()).isEqualTo(2);
        assertThat(pagina.tamano()).isEqualTo(2);
    }

    @Test
    @DisplayName("con incluirInactivos la consulta paginada es la de todos y el total los cuenta")
    void listarPorOrganizacion_shouldQueryTheFullListAndCountThem_whenIncluirInactivos() {
        var organizacionId = UUID.randomUUID();
        var organizacion = organizacionConId(organizacionId);
        var activo = pacientePersistidoConNombre(organizacion, "Ana Alfa");
        var inactivo = pacientePersistidoConNombre(organizacion, "Zoe Inactiva");
        inactivo.desactivar();
        when(organizacionRepository.findById(organizacionId)).thenReturn(Optional.of(organizacion));
        when(pacienteRepository.paginarPorOrganizacion(eq(organizacionId), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(activo, inactivo),
                        PageRequest.of(0, 10, Sort.by("nombre", "id")), 12));

        Pagina<PacienteResponse> pagina = pacienteService.listarPorOrganizacion(organizacionId,
                actorDe(organizacionId), true, PeticionDePagina.desde("0", "10", null,
                        new PropiedadesDePaginacion(50, 200)));

        assertThat(pagina.total())
                .as("el total lo pone el count del filtro, no las filas de la ventana")
                .isEqualTo(12);
        assertThat(pagina.contenido()).extracting(PacienteResponse::activo)
                .containsExactly(true, false);
        verify(pacienteRepository).paginarPorOrganizacion(eq(organizacionId), any(Pageable.class));
        verify(pacienteRepository, never()).paginarActivosPorOrganizacion(any(UUID.class), any(Pageable.class));
    }

    @Test
    @DisplayName("actualizar reemplaza los seis campos editables y conserva id, activo, createdAt y organización")
    void actualizar_shouldReplaceEditableFieldsAndPreserveImmutableOnes() {        var organizacionId = UUID.randomUUID();
        var organizacion = organizacionConId(organizacionId);
        var paciente = pacientePersistido(organizacion);
        var createdAt = OffsetDateTime.parse("2025-01-15T10:30:00-06:00");
        doReturn(createdAt).when(paciente).getCreatedAt();
        var idOriginal = paciente.getId();
        when(pacienteRepository.buscarPorIdYOrganizacion(idOriginal, organizacionId)).thenReturn(Optional.of(paciente));
        when(pacienteRepository.save(any(Paciente.class))).thenAnswer(invocacion -> invocacion.getArgument(0));
        var request = new PacienteRequest("María López Ruiz", "+52 55 9999 8888",
                LocalDate.of(1990, 7, 2), "M", "maria.ruiz@example.com", "Sin notas previas",
                null, null, null, null, null, null);

        var respuesta = pacienteService.actualizar(idOriginal, actorDe(organizacionId), request);

        assertThat(respuesta.nombre()).isEqualTo("María López Ruiz");
        assertThat(respuesta.telefono()).isEqualTo("+52 55 9999 8888");
        assertThat(respuesta.fechaNacimiento()).isEqualTo(LocalDate.of(1990, 7, 2));
        assertThat(respuesta.sexo()).isEqualTo("M");
        assertThat(respuesta.email()).isEqualTo("maria.ruiz@example.com");
        assertThat(respuesta.notas()).isEqualTo("Sin notas previas");
        assertThat(respuesta.id()).isEqualTo(idOriginal);
        assertThat(respuesta.activo()).isTrue();
        assertThat(respuesta.createdAt()).isEqualTo(createdAt);
        assertThat(respuesta.organizacionId()).isEqualTo(organizacionId);

        var captor = ArgumentCaptor.forClass(Paciente.class);
        verify(pacienteRepository).save(captor.capture());
        var guardado = captor.getValue();
        assertThat(guardado.getId()).isEqualTo(idOriginal);
        assertThat(guardado.isActivo()).isTrue();
        assertThat(guardado.getCreatedAt()).isEqualTo(createdAt);
        assertThat(guardado.getOrganizacion()).isSameAs(organizacion);
    }

    @Test
    @DisplayName("actualizar lanza ResourceNotFoundException cuando el paciente no existe")
    void actualizar_shouldThrowResourceNotFoundException_whenPacienteMissing() {
        var id = UUID.randomUUID();
        var tenantId = UUID.randomUUID();
        when(pacienteRepository.buscarPorIdYOrganizacion(id, tenantId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> pacienteService.actualizar(id, actorDe(tenantId), requestCompleto()))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Paciente")
                .hasMessageContaining(id.toString());
        verify(pacienteRepository, never()).save(any(Paciente.class));
    }

    @Test
    @DisplayName("actualizar un paciente de otro tenant no persiste nada (404, no 403)")
    void actualizar_shouldNotSave_whenPacienteBelongsToAnotherTenant() {
        var organizacion = organizacionConId(UUID.randomUUID());
        var paciente = pacientePersistido(organizacion);
        var otroTenant = UUID.randomUUID();
        when(pacienteRepository.buscarPorIdYOrganizacion(paciente.getId(), otroTenant)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> pacienteService.actualizar(paciente.getId(), actorDe(otroTenant), requestCompleto()))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Paciente");
        verify(pacienteRepository, never()).save(any(Paciente.class));
        assertThat(paciente.getNombre()).isEqualTo("María López Ramírez");
    }

    @Test
    @DisplayName("desactivar aplica la baja lógica y solo cambia activo")
    void desactivar_shouldDeactivate_whenPacienteExists() {
        var organizacionId = UUID.randomUUID();
        var organizacion = organizacionConId(organizacionId);
        var paciente = pacientePersistido(organizacion);
        when(pacienteRepository.buscarPorIdYOrganizacion(paciente.getId(), organizacionId)).thenReturn(Optional.of(paciente));
        when(pacienteRepository.save(any(Paciente.class))).thenAnswer(invocacion -> invocacion.getArgument(0));

        pacienteService.desactivar(paciente.getId(), actorDe(organizacionId));

        assertThat(paciente.isActivo()).isFalse();
        assertThat(paciente.getOrganizacion()).isSameAs(organizacion);
        verify(pacienteRepository).save(paciente);
    }

    @Test
    @DisplayName("desactivar es idempotente: dos llamadas no lanzan excepción")
    void desactivar_shouldRemainIdempotent_whenCalledTwice() {
        var organizacion = organizacionConId(UUID.randomUUID());
        var paciente = pacientePersistido(organizacion);
        when(pacienteRepository.buscarPorIdYOrganizacion(paciente.getId(), organizacion.getId())).thenReturn(Optional.of(paciente));
        when(pacienteRepository.save(any(Paciente.class))).thenAnswer(invocacion -> invocacion.getArgument(0));

        assertThatCode(() -> {
            pacienteService.desactivar(paciente.getId(), actorDe(organizacion.getId()));
            pacienteService.desactivar(paciente.getId(), actorDe(organizacion.getId()));
        }).doesNotThrowAnyException();

        assertThat(paciente.isActivo()).isFalse();
        verify(pacienteRepository, times(2)).save(paciente);
    }

    @Test
    @DisplayName("desactivar lanza ResourceNotFoundException cuando el paciente no existe")
    void desactivar_shouldThrowResourceNotFoundException_whenPacienteMissing() {
        var id = UUID.randomUUID();
        var tenantId = UUID.randomUUID();
        when(pacienteRepository.buscarPorIdYOrganizacion(id, tenantId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> pacienteService.desactivar(id, actorDe(tenantId)))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Paciente")
                .hasMessageContaining(id.toString());
        verify(pacienteRepository, never()).save(any(Paciente.class));
    }

    @Test
    @DisplayName("activar reactiva un paciente dado de baja y solo cambia activo")
    void activar_shouldReactivate_whenPacienteIsInactive() {
        var organizacionId = UUID.randomUUID();
        var organizacion = organizacionConId(organizacionId);
        var paciente = pacientePersistido(organizacion);
        paciente.desactivar();
        assertThat(paciente.isActivo()).isFalse();
        when(pacienteRepository.buscarPorIdYOrganizacion(paciente.getId(), organizacionId)).thenReturn(Optional.of(paciente));
        when(pacienteRepository.save(any(Paciente.class))).thenAnswer(invocacion -> invocacion.getArgument(0));

        pacienteService.activar(paciente.getId(), actorDe(organizacionId));

        assertThat(paciente.isActivo()).isTrue();
        assertThat(paciente.getOrganizacion()).isSameAs(organizacion);
        verify(pacienteRepository).save(paciente);
    }

    @Test
    @DisplayName("activar es idempotente sobre un paciente ya activo: no lanza y lo deja activo")
    void activar_shouldRemainIdempotent_whenPacienteIsAlreadyActive() {
        var organizacion = organizacionConId(UUID.randomUUID());
        var paciente = pacientePersistido(organizacion);
        when(pacienteRepository.buscarPorIdYOrganizacion(paciente.getId(), organizacion.getId())).thenReturn(Optional.of(paciente));
        when(pacienteRepository.save(any(Paciente.class))).thenAnswer(invocacion -> invocacion.getArgument(0));

        assertThatCode(() -> {
            pacienteService.activar(paciente.getId(), actorDe(organizacion.getId()));
            pacienteService.activar(paciente.getId(), actorDe(organizacion.getId()));
        }).doesNotThrowAnyException();

        assertThat(paciente.isActivo()).isTrue();
        verify(pacienteRepository, times(2)).save(paciente);
    }

    @Test
    @DisplayName("activar lanza ResourceNotFoundException cuando el paciente no existe")
    void activar_shouldThrowResourceNotFoundException_whenPacienteMissing() {
        var id = UUID.randomUUID();
        var tenantId = UUID.randomUUID();
        when(pacienteRepository.buscarPorIdYOrganizacion(id, tenantId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> pacienteService.activar(id, actorDe(tenantId)))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Paciente")
                .hasMessageContaining(id.toString());
        verify(pacienteRepository, never()).save(any(Paciente.class));
    }

    @Test
    @DisplayName("activar un paciente de otro tenant no lo reactiva (404, no 403)")
    void activar_shouldNotReactivate_whenPacienteBelongsToAnotherTenant() {
        var organizacion = organizacionConId(UUID.randomUUID());
        var paciente = pacientePersistido(organizacion);
        paciente.desactivar();
        var otroTenant = UUID.randomUUID();
        when(pacienteRepository.buscarPorIdYOrganizacion(paciente.getId(), otroTenant)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> pacienteService.activar(paciente.getId(), actorDe(otroTenant)))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("Paciente");
        verify(pacienteRepository, never()).save(any(Paciente.class));
        assertThat(paciente.isActivo()).isFalse();
    }

    @Test
    @DisplayName("actualizar limpia teléfono, fecha de nacimiento, sexo, correo y notas cuando el request los envía en null")
    void actualizar_shouldClearOptionalFields_whenRequestSendsNull() {
        var organizacionId = UUID.randomUUID();
        var organizacion = organizacionConId(organizacionId);
        var paciente = pacientePersistido(organizacion);
        when(pacienteRepository.buscarPorIdYOrganizacion(paciente.getId(), organizacionId)).thenReturn(Optional.of(paciente));
        when(pacienteRepository.save(any(Paciente.class))).thenAnswer(invocacion -> invocacion.getArgument(0));
        var request = new PacienteRequest("María López Ramírez", null, null, null, null, null,
                null, null, null, null, null, null);

        var respuesta = pacienteService.actualizar(paciente.getId(), actorDe(organizacionId), request);

        assertThat(respuesta.nombre()).isEqualTo("María López Ramírez");
        assertThat(respuesta.telefono()).isNull();
        assertThat(respuesta.fechaNacimiento()).isNull();
        assertThat(respuesta.sexo()).isNull();
        assertThat(respuesta.email()).isNull();
        assertThat(respuesta.notas()).isNull();
        assertThat(paciente.getTelefono()).isNull();
        assertThat(paciente.getFechaNacimiento()).isNull();
        assertThat(paciente.getSexo()).isNull();
        assertThat(paciente.getEmail()).isNull();
        assertThat(paciente.getNotas()).isNull();
    }

    // ------------------------------------------------------------------
    // Ficha administrativa y unicidad de la CURP (S2, S3, S5)
    // ------------------------------------------------------------------

    @Test
    @DisplayName("crear sin CURP guarda al paciente con la ficha vacía y no consulta la unicidad")
    void crear_shouldSaveWithoutCurp_whenTheRequestDoesNotBringIt() {
        var organizacionId = UUID.randomUUID();
        var organizacion = organizacionConId(organizacionId);
        when(organizacionRepository.findById(organizacionId)).thenReturn(Optional.of(organizacion));
        when(pacienteRepository.save(any(Paciente.class))).thenAnswer(invocacion -> pacienteGuardado(invocacion.getArgument(0)));

        var respuesta = pacienteService.crear(organizacionId, actorDe(organizacionId), requestSinCurp());

        assertThat(respuesta.curp())
                .as("registrar a alguien sin CURP —urgencia, menor, extranjero— es normal")
                .isNull();
        assertThat(respuesta.ocupacion()).isEqualTo("Comerciante");
        assertThat(respuesta.nombreResponsable()).isEqualTo("Rosa Ramírez Silva");
        verify(pacienteRepository, never()).buscarPorOrganizacionYCurp(any(), any());
        verify(pacienteRepository).save(any(Paciente.class));
    }

    @Test
    @DisplayName("crear con la CURP en minúsculas la guarda canónica, en mayúsculas y sin espacios")
    void crear_shouldStoreTheCanonicalCurp_whenTheRequestBringsItInLowercase() {
        var organizacionId = UUID.randomUUID();
        var organizacion = organizacionConId(organizacionId);
        when(organizacionRepository.findById(organizacionId)).thenReturn(Optional.of(organizacion));
        when(pacienteRepository.buscarPorOrganizacionYCurp(organizacionId, CURP))
                .thenReturn(Optional.empty());
        when(pacienteRepository.save(any(Paciente.class))).thenAnswer(invocacion -> pacienteGuardado(invocacion.getArgument(0)));

        var respuesta = pacienteService.crear(organizacionId, actorDe(organizacionId),
                requestConCurp("  sasc850101mdfrrn01 "));

        assertThat(respuesta.curp())
                .as("la respuesta devuelve la forma canónica, no lo que escribió el cliente")
                .isEqualTo(CURP);
        var captor = ArgumentCaptor.forClass(Paciente.class);
        verify(pacienteRepository).save(captor.capture());
        assertThat(captor.getValue().getCurp())
                .as("la columna guarda una sola forma: sin ella, la unicidad no protegería nada")
                .isEqualTo(CURP);
    }

    @Test
    @DisplayName("crear con una CURP ya usada en la organización lanza conflicto y no persiste")
    void crear_shouldThrowCurpDuplicadaAndNotSave_whenTheCurpIsAlreadyUsedInTheOrganization() {
        var organizacionId = UUID.randomUUID();
        // Entidades transitorias a propósito: en el alta, el servicio solo necesita saber que la
        // organización existe y que la consulta de unicidad encontró una fila. La identidad de esa
        // fila no se consulta —la exclusión del propio paciente solo aplica al actualizar—, así que
        // simular identificadores aquí sería código que nadie lee.
        var organizacion = organizacionTransitoria();
        var existente = pacienteTransitorio(organizacion, "Paciente Ya Registrado");
        when(organizacionRepository.findById(organizacionId)).thenReturn(Optional.of(organizacion));
        when(pacienteRepository.buscarPorOrganizacionYCurp(organizacionId, CURP))
                .thenReturn(Optional.of(existente));

        assertThatThrownBy(() -> pacienteService.crear(organizacionId, actorDe(organizacionId), requestConCurp(CURP)))
                .as("la petición está bien formada: lo que la impide es el estado de la organización")
                .isInstanceOf(CurpDuplicadaEnOrganizacionException.class)
                .hasMessageContaining(CURP)
                .hasMessageContaining("organización");
        verify(pacienteRepository, never()).save(any(Paciente.class));
    }

    @Test
    @DisplayName("crear con la misma CURP de otra organización se acepta: son dos registros independientes")
    void crear_shouldAcceptTheSameCurp_whenItBelongsToAnotherOrganization() {
        var otraOrganizacionId = UUID.randomUUID();
        var otraOrganizacion = organizacionConId(otraOrganizacionId);
        when(organizacionRepository.findById(otraOrganizacionId)).thenReturn(Optional.of(otraOrganizacion));
        when(pacienteRepository.buscarPorOrganizacionYCurp(otraOrganizacionId, CURP))
                .thenReturn(Optional.empty());
        when(pacienteRepository.save(any(Paciente.class))).thenAnswer(invocacion -> pacienteGuardado(invocacion.getArgument(0)));

        var respuesta = pacienteService.crear(otraOrganizacionId, actorDe(otraOrganizacionId), requestConCurp(CURP));

        assertThat(respuesta.curp()).isEqualTo(CURP);
        assertThat(respuesta.organizacionId()).isEqualTo(otraOrganizacionId);
        // La comprobación se acota a la organización: nunca entre organizaciones.
        verify(pacienteRepository).buscarPorOrganizacionYCurp(otraOrganizacionId, CURP);
        verify(pacienteRepository).save(any(Paciente.class));
    }

    @Test
    @DisplayName("actualizar hacia una CURP que usa otro paciente de la organización lanza conflicto")
    void actualizar_shouldThrowCurpDuplicada_whenAnotherPatientUsesTheCurp() {
        var organizacionId = UUID.randomUUID();
        var organizacion = organizacionConId(organizacionId);
        var paciente = pacientePersistido(organizacion);
        var otro = pacientePersistidoConNombre(organizacion, "Otro Paciente");
        when(pacienteRepository.buscarPorIdYOrganizacion(paciente.getId(), organizacionId)).thenReturn(Optional.of(paciente));
        when(pacienteRepository.buscarPorOrganizacionYCurp(organizacionId, CURP))
                .thenReturn(Optional.of(otro));

        assertThatThrownBy(() -> pacienteService.actualizar(paciente.getId(), actorDe(organizacionId),
                requestConCurp(CURP)))
                .as("actualizar hacia una CURP ocupada es el mismo conflicto que registrarla dos veces")
                .isInstanceOf(CurpDuplicadaEnOrganizacionException.class)
                .hasMessageContaining(CURP);
        verify(pacienteRepository, never()).save(any(Paciente.class));
        assertThat(paciente.getCurp()).isNull();
    }

    @Test
    @DisplayName("actualizar conservando la propia CURP no es un duplicado")
    void actualizar_shouldAcceptTheOwnCurp_whenItIsNotChanging() {
        var organizacionId = UUID.randomUUID();
        var organizacion = organizacionConId(organizacionId);
        var paciente = pacientePersistido(organizacion);
        paciente.registrarFicha(CURP, null, null, null, null, null);
        when(pacienteRepository.buscarPorIdYOrganizacion(paciente.getId(), organizacionId)).thenReturn(Optional.of(paciente));
        when(pacienteRepository.buscarPorOrganizacionYCurp(organizacionId, CURP))
                .thenReturn(Optional.of(paciente));
        when(pacienteRepository.save(any(Paciente.class))).thenAnswer(invocacion -> invocacion.getArgument(0));

        var respuesta = pacienteService.actualizar(paciente.getId(), actorDe(organizacionId),
                requestConCurp(CURP));

        assertThat(respuesta.curp())
                .as("editar el teléfono de un paciente no puede chocar con su propia CURP")
                .isEqualTo(CURP);
        verify(pacienteRepository).save(any(Paciente.class));
    }

    @Test
    @DisplayName("actualizar con la ficha vacía la borra: el PUT es un reemplazo")
    void actualizar_shouldClearTheFicha_whenTheRequestSendsItEmpty() {
        var organizacionId = UUID.randomUUID();
        var organizacion = organizacionConId(organizacionId);
        var paciente = pacientePersistido(organizacion);
        paciente.registrarFicha(CURP, "Comerciante", "Av. Reforma 123, Col. Centro",
                "Rosa Ramírez Silva", "+52 55 5555 8765", "Madre");
        when(pacienteRepository.buscarPorIdYOrganizacion(paciente.getId(), organizacionId)).thenReturn(Optional.of(paciente));
        when(pacienteRepository.save(any(Paciente.class))).thenAnswer(invocacion -> invocacion.getArgument(0));

        var respuesta = pacienteService.actualizar(paciente.getId(), actorDe(organizacionId), requestCompleto());

        assertThat(respuesta.curp()).isNull();
        assertThat(respuesta.ocupacion()).isNull();
        assertThat(respuesta.domicilio()).isNull();
        assertThat(respuesta.nombreResponsable()).isNull();
        assertThat(respuesta.telefonoResponsable()).isNull();
        assertThat(respuesta.parentesco()).isNull();
        verify(pacienteRepository, never()).buscarPorOrganizacionYCurp(any(), any());
    }

    /**
     * Request completo y válido con los seis campos editables poblados y la ficha vacía.
     */
    private static PacienteRequest requestCompleto() {
        return new PacienteRequest("María López Ramírez", "+52 55 5555 4321",
                LocalDate.of(1985, 3, 14), "F", "maria.lopez@example.com", "Alergia a la penicilina",
                null, null, null, null, null, null);
    }

    /**
     * Request con la ficha llena, para las pruebas de la CURP.
     *
     * @param curp CURP tal como la envía el cliente, posiblemente en minúsculas
     * @return el request completo con la CURP indicada
     */
    private static PacienteRequest requestConCurp(String curp) {
        return new PacienteRequest("María López Ramírez", "+52 55 5555 4321",
                LocalDate.of(1985, 3, 14), "F", "maria.lopez@example.com", "Alergia a la penicilina",
                curp, "Comerciante", "Av. Reforma 123, Col. Centro", "Rosa Ramírez Silva",
                "+52 55 5555 8765", "Madre");
    }

    /**
     * Request con el resto de la ficha y sin CURP, para el alta de urgencia.
     *
     * @return el request con la CURP en nulo
     */
    private static PacienteRequest requestSinCurp() {
        return new PacienteRequest("María López Ramírez", "+52 55 5555 4321",
                LocalDate.of(1985, 3, 14), "F", "maria.lopez@example.com", "Alergia a la penicilina",
                null, "Comerciante", "Av. Reforma 123, Col. Centro", "Rosa Ramírez Silva",
                "+52 55 5555 8765", "Madre");
    }

    @Test
    @DisplayName("buscarPorId consulta con el tenant del token y no filtra la organización en memoria")
    void buscarPorId_shouldQueryTheRepositoryWithTheTenant() {
        var organizacionId = UUID.randomUUID();
        var id = UUID.randomUUID();
        when(pacienteRepository.buscarPorIdYOrganizacion(id, organizacionId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> pacienteService.buscarPorId(id, actorDe(organizacionId)))
                .isInstanceOf(ResourceNotFoundException.class);

        verify(pacienteRepository).buscarPorIdYOrganizacion(id, organizacionId);
        verify(pacienteRepository, never()).findById(any(UUID.class));
    }

    /**
     * Actor de una petición simulada: un usuario fijo y el tenant indicado.
     *
     * <p>Las pruebas que fijan el acotamiento por tenant necesitan que el usuario sea distinto del
     * tenant para que un intercambio de los dos identificadores no pase inadvertido.</p>
     *
     * @param organizacionId organización del token, es decir el tenant de la petición
     * @return el actor de la petición
     */
    private static ActorDeLaPeticion actorDe(UUID organizacionId) {
        return new ActorDeLaPeticion(USUARIO_ID, organizacionId);
    }

    /**
     * Organización transitoria sin identidad, suficiente cuando el mapeo no lee su id.
     */
    private static Organizacion organizacionTransitoria() {
        return new Organizacion("Clínica Demo", PlanTipo.CLINICA, null);
    }

    /**
     * Organización con identidad simulada. Se usa un espía en vez de reflexión para
     * respetar la prohibición de poblar entidades por reflexión.
     *
     * <p>La simulación de {@code getId()} es {@code lenient} a propósito: el acotamiento por
     * organización viaja en el {@code WHERE} de la consulta, así que las pruebas cuyo desenlace no
     * depende del identificador de la organización no lo leen. Fallar por una simulación sin uso
     * sería fallar por un motivo que la prueba no está midiendo.</p>
     */
    private static Organizacion organizacionConId(UUID id) {
        var organizacion = spy(organizacionTransitoria());
        lenient().doReturn(id).when(organizacion).getId();
        return organizacion;
    }

    /**
     * Paciente transitorio con todos los campos poblables asignados.
     */
    private static Paciente pacienteTransitorio(Organizacion organizacion, String nombre) {
        return new Paciente(organizacion, nombre, "+52 55 5555 4321", LocalDate.of(1985, 3, 14), "F",
                "maria.lopez@example.com", "Alergia a la penicilina");
    }

    /**
     * Paciente con aspecto de registro persistido: id simulado con un espía que conserva
     * el comportamiento real del dominio.
     */
    private static Paciente pacientePersistido(Organizacion organizacion) {
        var paciente = spy(pacienteTransitorio(organizacion, "María López Ramírez"));
        doReturn(UUID.randomUUID()).when(paciente).getId();
        return paciente;
    }

    /**
     * Lo que devuelve {@code save} en una prueba: la misma entidad con el id ya asignado.
     *
     * <p>Hibernate asigna el UUID al persistir, y el alta audita el id del paciente guardado: un
     * {@code save} simulado que devolviera la entidad sin id no representaría una fila persistida.
     *</p>
     *
     * @param paciente entidad transitoria que el mapper acaba de construir
     * @return la misma entidad con un id simulado
     */
    private static Paciente pacienteGuardado(Paciente paciente) {
        var guardado = spy(paciente);
        doReturn(UUID.randomUUID()).when(guardado).getId();
        return guardado;
    }

    /**
     * Paciente persistido con nombre explícito, usado en los listados ordenados.
     */
    private static Paciente pacientePersistidoConNombre(Organizacion organizacion, String nombre) {
        var paciente = spy(pacienteTransitorio(organizacion, nombre));
        doReturn(UUID.randomUUID()).when(paciente).getId();
        return paciente;
    }
}
