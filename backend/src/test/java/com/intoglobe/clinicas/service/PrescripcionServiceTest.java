package com.intoglobe.clinicas.service;

import java.math.BigDecimal;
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
import org.springframework.security.access.AccessDeniedException;

import com.intoglobe.clinicas.dto.request.PrescripcionRequest;
import com.intoglobe.clinicas.exception.NotaDeOtroMedicoException;
import com.intoglobe.clinicas.exception.PrescripcionSobreNotaNoEditableException;
import com.intoglobe.clinicas.exception.ResourceNotFoundException;
import com.intoglobe.clinicas.integracion.audit.EmisorDeAuditoria;
import com.intoglobe.clinicas.model.Cita;
import com.intoglobe.clinicas.model.Consultorio;
import com.intoglobe.clinicas.model.EstadoCita;
import com.intoglobe.clinicas.model.Medico;
import com.intoglobe.clinicas.model.NotaConsulta;
import com.intoglobe.clinicas.model.Organizacion;
import com.intoglobe.clinicas.model.Paciente;
import com.intoglobe.clinicas.model.PlanTipo;
import com.intoglobe.clinicas.model.Prescripcion;
import com.intoglobe.clinicas.model.RolUsuario;
import com.intoglobe.clinicas.model.Usuario;
import com.intoglobe.clinicas.repository.NotaConsultaRepository;
import com.intoglobe.clinicas.repository.PrescripcionRepository;
import com.intoglobe.clinicas.repository.UsuarioRepository;
import com.intoglobe.clinicas.security.AuthenticatedUser;
import com.intoglobe.clinicas.security.MedicoDelActor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Pruebas unitarias de {@link PrescripcionService}: el alta solo sobre una nota original en borrador y
 * propiedad de la cita, lectura y cambio de estado sin límite de autor, y la idempotencia de
 * suspender/reactivar, sin contexto de Spring.
 */
@ExtendWith(MockitoExtension.class)
class PrescripcionServiceTest {

    private static final UUID ORGANIZACION_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID PACIENTE_ID = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID USUARIO_ID = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final UUID CITA_ID = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final UUID MEDICO_ID = UUID.fromString("66666666-6666-4666-8666-666666666666");
    private static final UUID NOTA_ID = UUID.fromString("88888888-8888-4888-8888-888888888888");
    private static final UUID PRESCRIPCION_ID =
            UUID.fromString("cccccccc-cccc-4ccc-8ccc-cccccccccccc");

    /** Colega de la misma organización: su cita es la que un médico no puede recetar. */
    private static final UUID OTRO_MEDICO_ID = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");

    private static final OffsetDateTime FECHA_DE_LA_CITA =
            OffsetDateTime.of(2027, 3, 1, 9, 0, 0, 0, ZoneOffset.UTC);
    private static final OffsetDateTime CIERRE =
            OffsetDateTime.of(2027, 3, 1, 18, 0, 0, 0, ZoneOffset.UTC);

    private static final short DURACION_MIN = 30;
    private static final String MOTIVO = "Cita de control";
    private static final String CONTENIDO = "Paciente con dolor lumbar de dos semanas";
    private static final String DIAGNOSTICO = "Lumbalgia mecánica";
    private static final String TRATAMIENTO = "Naproxeno 250 mg vía oral cada 12 horas por 5 días";
    private static final String MEDICO_ROLE = "MEDICO";
    private static final String MEDICAMENTO = "Naproxeno";
    private static final String DOSIS = "250 mg";
    private static final String FRECUENCIA = "Cada 12 horas";
    private static final String DURACION = "5 días";

    private static final List<String> ROLES_SIN_ESCRITURA = List.of("ADMIN", "RECEPCIONISTA",
            "PACIENTE");

    @Mock
    private PrescripcionRepository prescripcionRepository;

    @Mock
    private NotaConsultaRepository notaConsultaRepository;

    @Mock
    private UsuarioRepository usuarioRepository;

    @Mock
    private EmisorDeAuditoria emisorDeAuditoria;

    private PrescripcionService prescripcionService;

    @BeforeEach
    void construirElServicio() {
        prescripcionService = new PrescripcionService(prescripcionRepository, notaConsultaRepository,
                new MedicoDelActor(usuarioRepository), emisorDeAuditoria);
    }

    // ─────────────────────────────────────────
    // Alta
    // ─────────────────────────────────────────

    @Test
    @DisplayName("el alta agrega el medicamento a la nota propia en borrador")
    void crear_agregaElMedicamentoALaNotaPropiaEnBorrador() {
        var escenario = escenario(MEDICO_ID);
        var borrador = nota(NOTA_ID, escenario, CONTENIDO);
        alojarLaNota(NOTA_ID, borrador);
        alojarElVinculoDelMedico();
        alojarElAlta();

        var creada = prescripcionService.crear(NOTA_ID, actor(), request());

        assertThat(creada.notaConsultaId()).isEqualTo(NOTA_ID);
        assertThat(creada.medicamento()).isEqualTo(MEDICAMENTO);
        assertThat(creada.dosis()).isEqualTo(DOSIS);
        assertThat(creada.activo()).isTrue();
        var guardada = capturarElAlta();
        assertThat(guardada.getNotaConsulta()).isSameAs(borrador);
    }

    @Test
    @DisplayName("el alta rechaza la nota de otro médico, sin guardar")
    void crear_rechazaLaNotaDeOtroMedicoSinGuardar() {
        var escenario = escenario(OTRO_MEDICO_ID);
        var borrador = nota(NOTA_ID, escenario, CONTENIDO);
        alojarLaNota(NOTA_ID, borrador);
        alojarElVinculoDelMedico();

        assertThatThrownBy(() -> prescripcionService.crear(NOTA_ID, actor(), request()))
                .as("la receta pertenece al expediente, pero la escribe el médico de esa cita")
                .isInstanceOf(NotaDeOtroMedicoException.class);
        verifyNoInteractions(prescripcionRepository);
    }

    @Test
    @DisplayName("el alta rechaza una nota cerrada, sin guardar")
    void crear_rechazaUnaNotaCerradaSinGuardar() {
        var escenario = escenario(MEDICO_ID);
        var cerrada = notaCerrada(NOTA_ID, escenario, CONTENIDO);
        alojarLaNota(NOTA_ID, cerrada);

        assertThatThrownBy(() -> prescripcionService.crear(NOTA_ID, actor(), request()))
                .as("la nota cerrada ya es registro clínico")
                .isInstanceOf(PrescripcionSobreNotaNoEditableException.class)
                .hasMessageContaining("cerrada");
        verifyNoInteractions(prescripcionRepository);
    }

    @Test
    @DisplayName("el alta rechaza una corrección, sin guardar")
    void crear_rechazaUnaCorreccionSinGuardar() {
        var escenario = escenario(MEDICO_ID);
        var original = notaCerrada(NOTA_ID, escenario, CONTENIDO);
        var correccion = correccion(escenario, original);
        alojarLaNota(NOTA_ID, correccion);

        assertThatThrownBy(() -> prescripcionService.crear(NOTA_ID, actor(), request()))
                .as("una corrección no tiene receta propia")
                .isInstanceOf(PrescripcionSobreNotaNoEditableException.class)
                .hasMessageContaining("corrección");
        verifyNoInteractions(prescripcionRepository);
    }

    @Test
    @DisplayName("el alta responde como inexistente la nota de otra organización, sin guardar")
    void crear_rechazaUnaNotaDeOtraOrganizacionSinGuardar() {
        when(notaConsultaRepository.buscarPorIdYOrganizacion(NOTA_ID, ORGANIZACION_ID))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> prescripcionService.crear(NOTA_ID, actor(), request()))
                .as("un 403 confirmaría que esa nota existe en otra clínica")
                .isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(prescripcionRepository);
    }

    @Test
    @DisplayName("quien no es médico no agrega medicamentos: ni administración, ni recepción, ni paciente")
    void crear_rechazaLosRolesQueNoEscriben() {
        for (String rol : ROLES_SIN_ESCRITURA) {
            assertThatThrownBy(() -> prescripcionService.crear(NOTA_ID, actor(rol), request()))
                    .as("la receta es dato clínico y %s no la escribe", rol)
                    .isInstanceOf(AccessDeniedException.class);
        }
        verifyNoInteractions(prescripcionRepository, notaConsultaRepository);
    }

    // ─────────────────────────────────────────
    // Lectura
    // ─────────────────────────────────────────

    @Test
    @DisplayName("la lectura no se limita por autor: cualquier médico de la organización lee la receta")
    void listarPorNota_noSeLimitaPorAutor() {
        var escenario = escenario(OTRO_MEDICO_ID);
        var borrador = nota(NOTA_ID, escenario, CONTENIDO);
        alojarLaNota(NOTA_ID, borrador);
        var prescripcion = prescripcion(borrador);
        when(prescripcionRepository.listarPorNota(NOTA_ID, ORGANIZACION_ID))
                .thenReturn(List.of(prescripcion));

        var lista = prescripcionService.listarPorNota(NOTA_ID, actor());

        assertThat(lista).hasSize(1);
        assertThat(lista.get(0).medicamento()).isEqualTo(MEDICAMENTO);
    }

    @Test
    @DisplayName("la lectura responde como inexistente la nota de otra organización")
    void listarPorNota_rechazaUnaNotaDeOtraOrganizacion() {
        when(notaConsultaRepository.buscarPorIdYOrganizacion(NOTA_ID, ORGANIZACION_ID))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> prescripcionService.listarPorNota(NOTA_ID, actor()))
                .isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(prescripcionRepository);
    }

    // ─────────────────────────────────────────
    // Suspender / reactivar
    // ─────────────────────────────────────────

    @Test
    @DisplayName("suspender marca el medicamento como inactivo")
    void suspender_marcaElMedicamentoComoInactivo() {
        var escenario = escenario(OTRO_MEDICO_ID);
        var borrador = nota(NOTA_ID, escenario, CONTENIDO);
        var prescripcion = prescripcion(borrador);
        alojarLaPrescripcion(prescripcion);
        when(prescripcionRepository.save(any(Prescripcion.class)))
                .thenAnswer(invocacion -> invocacion.getArgument(0));

        prescripcionService.suspender(PRESCRIPCION_ID, actor());

        assertThat(prescripcion.isActivo()).isFalse();
    }

    @Test
    @DisplayName("suspender es idempotente: la segunda vez no vuelve a guardar un cambio ni a auditar")
    void suspender_esIdempotente() {
        var escenario = escenario(OTRO_MEDICO_ID);
        var borrador = nota(NOTA_ID, escenario, CONTENIDO);
        var prescripcion = prescripcion(borrador);
        prescripcion.suspender();
        alojarLaPrescripcion(prescripcion);
        when(prescripcionRepository.save(any(Prescripcion.class)))
                .thenAnswer(invocacion -> invocacion.getArgument(0));

        prescripcionService.suspender(PRESCRIPCION_ID, actor());

        assertThat(prescripcion.isActivo()).isFalse();
        verifyNoInteractions(emisorDeAuditoria);
    }

    @Test
    @DisplayName("reactivar marca el medicamento como activo")
    void reactivar_marcaElMedicamentoComoActivo() {
        var escenario = escenario(OTRO_MEDICO_ID);
        var borrador = nota(NOTA_ID, escenario, CONTENIDO);
        var prescripcion = prescripcion(borrador);
        prescripcion.suspender();
        alojarLaPrescripcion(prescripcion);
        when(prescripcionRepository.save(any(Prescripcion.class)))
                .thenAnswer(invocacion -> invocacion.getArgument(0));

        prescripcionService.reactivar(PRESCRIPCION_ID, actor());

        assertThat(prescripcion.isActivo()).isTrue();
    }

    @Test
    @DisplayName("reactivar es idempotente: la segunda vez no vuelve a guardar un cambio ni a auditar")
    void reactivar_esIdempotente() {
        var escenario = escenario(OTRO_MEDICO_ID);
        var borrador = nota(NOTA_ID, escenario, CONTENIDO);
        var prescripcion = prescripcion(borrador);
        alojarLaPrescripcion(prescripcion);
        when(prescripcionRepository.save(any(Prescripcion.class)))
                .thenAnswer(invocacion -> invocacion.getArgument(0));

        prescripcionService.reactivar(PRESCRIPCION_ID, actor());

        assertThat(prescripcion.isActivo()).isTrue();
        verifyNoInteractions(emisorDeAuditoria);
    }

    @Test
    @DisplayName("quien no es médico no suspende ni reactiva medicamentos")
    void suspenderYReactivar_rechazanLosRolesQueNoEscriben() {
        for (String rol : ROLES_SIN_ESCRITURA) {
            assertThatThrownBy(() -> prescripcionService.suspender(PRESCRIPCION_ID, actor(rol)))
                    .isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> prescripcionService.reactivar(PRESCRIPCION_ID, actor(rol)))
                    .isInstanceOf(AccessDeniedException.class);
        }
        verifyNoInteractions(prescripcionRepository);
    }

    @Test
    @DisplayName("suspender responde como inexistente la prescripción de otra organización")
    void suspender_rechazaUnaPrescripcionDeOtraOrganizacion() {
        when(prescripcionRepository.buscarPorIdYOrganizacion(PRESCRIPCION_ID, ORGANIZACION_ID))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> prescripcionService.suspender(PRESCRIPCION_ID, actor()))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    // ─────────────────────────────────────────
    // Auxiliares
    // ─────────────────────────────────────────

    /** Cita y cuenta de una prueba: la cita deriva el paciente que la nota no repite. */
    private record Escenario(Cita cita, Usuario cuentaDelToken) {
    }

    private static Escenario escenario(UUID medicoId) {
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
        cita.marcarAtendida();
        var cuenta = spy(new Usuario(organizacion, medico, "Dra. de pruebas", null,
                "medica@prueba.test", RolUsuario.MEDICO, USUARIO_ID));
        return new Escenario(cita, cuenta);
    }

    private static NotaConsulta nota(UUID id, Escenario escenario, String contenido) {
        var nota = spy(new NotaConsulta(escenario.cita(), escenario.cuentaDelToken(), contenido,
                null, null, null, null, null, null, null, null, DIAGNOSTICO, TRATAMIENTO));
        lenient().doReturn(id).when(nota).getId();
        return nota;
    }

    private static NotaConsulta notaCerrada(UUID id, Escenario escenario, String contenido) {
        var nota = nota(id, escenario, contenido);
        nota.cerrar(CIERRE);
        return nota;
    }

    private static NotaConsulta correccion(Escenario escenario, NotaConsulta original) {
        return original.corregir(escenario.cuentaDelToken(), "Se corrige la evolución");
    }

    private static Prescripcion prescripcion(NotaConsulta nota) {
        var prescripcion = spy(new Prescripcion(nota, MEDICAMENTO, null, DOSIS, null, FRECUENCIA,
                DURACION, null));
        lenient().doReturn(PRESCRIPCION_ID).when(prescripcion).getId();
        return prescripcion;
    }

    private static PrescripcionRequest request() {
        return new PrescripcionRequest(MEDICAMENTO, null, DOSIS, null, FRECUENCIA, DURACION, null);
    }

    private static AuthenticatedUser actor() {
        return actor(MEDICO_ROLE);
    }

    private static AuthenticatedUser actor(String rol) {
        return new AuthenticatedUser(USUARIO_ID, "medica@prueba.test", rol, ORGANIZACION_ID, null);
    }

    private void alojarLaNota(UUID id, NotaConsulta nota) {
        when(notaConsultaRepository.buscarPorIdYOrganizacion(id, ORGANIZACION_ID))
                .thenReturn(Optional.of(nota));
    }

    private void alojarLaPrescripcion(Prescripcion prescripcion) {
        when(prescripcionRepository.buscarPorIdYOrganizacion(PRESCRIPCION_ID, ORGANIZACION_ID))
                .thenReturn(Optional.of(prescripcion));
    }

    /** La cuenta no trae el claim del médico: la propiedad cae al vínculo de la cuenta, como en producción. */
    private void alojarElVinculoDelMedico() {
        when(usuarioRepository.buscarMedicoIdDeLaCuentaAutenticada(USUARIO_ID, ORGANIZACION_ID))
                .thenReturn(Optional.of(MEDICO_ID));
    }

    private void alojarElAlta() {
        when(prescripcionRepository.save(any(Prescripcion.class)))
                .thenAnswer(invocacion -> persistidaCon(invocacion.getArgument(0)));
    }

    private static Prescripcion persistidaCon(Prescripcion prescripcion) {
        var espia = spy(prescripcion);
        lenient().doReturn(PRESCRIPCION_ID).when(espia).getId();
        return espia;
    }

    private Prescripcion capturarElAlta() {
        var captor = ArgumentCaptor.forClass(Prescripcion.class);
        verify(prescripcionRepository).save(captor.capture());
        return captor.getValue();
    }
}
