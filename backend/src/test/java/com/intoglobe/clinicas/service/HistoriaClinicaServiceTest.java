package com.intoglobe.clinicas.service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import com.intoglobe.clinicas.dto.request.HistoriaClinicaRequest;
import com.intoglobe.clinicas.exception.ResourceNotFoundException;
import com.intoglobe.clinicas.integracion.audit.EmisorDeAuditoria;
import com.intoglobe.clinicas.model.Consultorio;
import com.intoglobe.clinicas.model.HistoriaClinica;
import com.intoglobe.clinicas.model.Medico;
import com.intoglobe.clinicas.model.Organizacion;
import com.intoglobe.clinicas.model.Paciente;
import com.intoglobe.clinicas.model.PlanTipo;
import com.intoglobe.clinicas.model.RolUsuario;
import com.intoglobe.clinicas.model.Usuario;
import com.intoglobe.clinicas.repository.HistoriaClinicaRepository;
import com.intoglobe.clinicas.repository.PacienteRepository;
import com.intoglobe.clinicas.repository.UsuarioRepository;
import com.intoglobe.clinicas.security.AuthenticatedUser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Pruebas unitarias de {@link HistoriaClinicaService}: el mismo criterio que el expediente —solo
 * {@code MEDICO} lee y escribe, aislamiento por organización vía el paciente y alta perezosa en la
 * primera edición— sin contexto de Spring.
 */
@ExtendWith(MockitoExtension.class)
class HistoriaClinicaServiceTest {

    private static final UUID ORGANIZACION_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID PACIENTE_ID = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID USUARIO_ID = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final UUID CUENTA_ID = UUID.fromString("44444444-4444-4444-8444-444444444444");

    private static final String MEDICO_ROLE = "MEDICO";
    private static final List<String> ROLES_SIN_ESCRITURA = List.of("ADMIN", "RECEPCIONISTA",
            "PACIENTE");

    private static final String HEREDOFAMILIARES = "Madre con diabetes mellitus tipo 2";
    private static final String PATOLOGICOS = "Apendicectomía en 2018";
    private static final String NO_PATOLOGICOS = "Alérgico a la penicilina";

    @Mock
    private HistoriaClinicaRepository historiaClinicaRepository;

    @Mock
    private PacienteRepository pacienteRepository;

    @Mock
    private UsuarioRepository usuarioRepository;

    @Mock
    private EmisorDeAuditoria emisorDeAuditoria;

    private HistoriaClinicaService historiaClinicaService;

    private void construirElServicio() {
        historiaClinicaService = new HistoriaClinicaService(historiaClinicaRepository,
                pacienteRepository, usuarioRepository, emisorDeAuditoria);
    }

    // ─────────────────────────────────────────
    // Lectura
    // ─────────────────────────────────────────

    @Test
    @DisplayName("la lectura antes de la primera edición devuelve la respuesta vacía, no un 404")
    void buscarPorPaciente_devuelveVaciaCuandoNoHayFilaTodavia() {
        construirElServicio();
        var paciente = pacienteDePrueba();
        alojarElPaciente(paciente);
        when(historiaClinicaRepository.buscarPorPacienteYOrganizacion(PACIENTE_ID, ORGANIZACION_ID))
                .thenReturn(Optional.empty());

        var respuesta = historiaClinicaService.buscarPorPaciente(PACIENTE_ID, actor());

        assertThat(respuesta.pacienteId()).isEqualTo(PACIENTE_ID);
        assertThat(respuesta.antecedentesHeredofamiliares())
                .as("el paciente existe, pero sus antecedentes no se han registrado")
                .isNull();
        assertThat(respuesta.antecedentesPersonalesPatologicos()).isNull();
        assertThat(respuesta.antecedentesPersonalesNoPatologicos()).isNull();
        assertThat(respuesta.autorId()).isNull();
        assertThat(respuesta.actualizadaEn()).isNull();
    }

    @Test
    @DisplayName("la lectura con una fila existente devuelve sus tres antecedentes y su autor")
    void buscarPorPaciente_devuelveLaFilaExistente() {
        construirElServicio();
        var paciente = pacienteDePrueba();
        alojarElPaciente(paciente);
        var historia = historiaDePrueba(paciente);
        when(historiaClinicaRepository.buscarPorPacienteYOrganizacion(PACIENTE_ID, ORGANIZACION_ID))
                .thenReturn(Optional.of(historia));

        var respuesta = historiaClinicaService.buscarPorPaciente(PACIENTE_ID, actor());

        assertThat(respuesta.pacienteId()).isEqualTo(PACIENTE_ID);
        assertThat(respuesta.antecedentesHeredofamiliares()).isEqualTo(HEREDOFAMILIARES);
        assertThat(respuesta.antecedentesPersonalesPatologicos()).isEqualTo(PATOLOGICOS);
        assertThat(respuesta.antecedentesPersonalesNoPatologicos()).isEqualTo(NO_PATOLOGICOS);
        assertThat(respuesta.autorId()).isEqualTo(CUENTA_ID);
    }

    @Test
    @DisplayName("la lectura de un paciente de otra organización es un inexistente, sin leer la historia")
    void buscarPorPaciente_rechazaElPacienteDeOtraOrganizacion() {
        construirElServicio();
        when(pacienteRepository.buscarPorIdYOrganizacion(PACIENTE_ID, ORGANIZACION_ID))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> historiaClinicaService.buscarPorPaciente(PACIENTE_ID, actor()))
                .as("un 403 confirmaría que ese paciente existe en otra clínica")
                .isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(historiaClinicaRepository);
    }

    // ─────────────────────────────────────────
    // Edición (alta perezosa)
    // ─────────────────────────────────────────

    @Test
    @DisplayName("la primera edición crea la fila con el paciente y el autor del token")
    void actualizar_creaLaFilaEnLaPrimeraEdicion() {
        construirElServicio();
        var paciente = pacienteDePrueba();
        alojarElPaciente(paciente);
        alojarLaCuentaDelToken();
        when(historiaClinicaRepository.buscarPorPacienteYOrganizacion(PACIENTE_ID, ORGANIZACION_ID))
                .thenReturn(Optional.empty());
        when(historiaClinicaRepository.save(any(HistoriaClinica.class)))
                .thenAnswer(invocacion -> invocacion.getArgument(0));

        var respuesta = historiaClinicaService.actualizar(PACIENTE_ID, actor(),
                request(HEREDOFAMILIARES, PATOLOGICOS, NO_PATOLOGICOS));

        assertThat(respuesta.pacienteId()).isEqualTo(PACIENTE_ID);
        assertThat(respuesta.antecedentesHeredofamiliares()).isEqualTo(HEREDOFAMILIARES);
        assertThat(respuesta.antecedentesPersonalesPatologicos()).isEqualTo(PATOLOGICOS);
        assertThat(respuesta.antecedentesPersonalesNoPatologicos()).isEqualTo(NO_PATOLOGICOS);
        assertThat(respuesta.autorId())
                .as("el autor sale del token y nunca del cuerpo de la petición")
                .isEqualTo(CUENTA_ID);
        var guardada = capturarElGuardado();
        assertThat(guardada.getPaciente()).isSameAs(paciente);
    }

    @Test
    @DisplayName("la segunda edición reescribe la misma fila en vez de crear una nueva")
    void actualizar_reescribeLaFilaExistenteEnVezDeCrearOtra() {
        construirElServicio();
        var paciente = pacienteDePrueba();
        alojarElPaciente(paciente);
        alojarLaCuentaDelToken();
        var historia = spy(historiaDePrueba(paciente));
        when(historiaClinicaRepository.buscarPorPacienteYOrganizacion(PACIENTE_ID, ORGANIZACION_ID))
                .thenReturn(Optional.of(historia));
        when(historiaClinicaRepository.save(any(HistoriaClinica.class)))
                .thenAnswer(invocacion -> invocacion.getArgument(0));

        var nuevoHeredofamiliar = "Sin antecedentes heredofamiliares de importancia";
        var respuesta = historiaClinicaService.actualizar(PACIENTE_ID, actor(),
                request(nuevoHeredofamiliar, PATOLOGICOS, NO_PATOLOGICOS));

        assertThat(respuesta.antecedentesHeredofamiliares()).isEqualTo(nuevoHeredofamiliar);
        var guardada = capturarElGuardado();
        assertThat(guardada)
                .as("la segunda edición reescribe la fila que ya existía, no crea otra")
                .isSameAs(historia);
    }

    @Test
    @DisplayName("quien no es médico no escribe los antecedentes: ni administración, ni recepción, ni paciente")
    void actualizar_rechazaLosRolesQueNoEscriben() {
        construirElServicio();
        for (String rol : ROLES_SIN_ESCRITURA) {
            assertThatThrownBy(() -> historiaClinicaService.actualizar(PACIENTE_ID, actor(rol),
                    request(HEREDOFAMILIARES, PATOLOGICOS, NO_PATOLOGICOS)))
                    .as("los antecedentes son dato clínico y %s no los escribe", rol)
                    .isInstanceOf(AccessDeniedException.class);
        }
        verifyNoInteractions(historiaClinicaRepository, pacienteRepository, usuarioRepository);
    }

    @Test
    @DisplayName("la edición de un paciente de otra organización es un inexistente, sin guardar")
    void actualizar_rechazaElPacienteDeOtraOrganizacionSinGuardar() {
        construirElServicio();
        when(pacienteRepository.buscarPorIdYOrganizacion(PACIENTE_ID, ORGANIZACION_ID))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> historiaClinicaService.actualizar(PACIENTE_ID, actor(),
                request(HEREDOFAMILIARES, PATOLOGICOS, NO_PATOLOGICOS)))
                .isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(historiaClinicaRepository);
    }

    @Test
    @DisplayName("una cuenta sin provisionar en la organización no escribe los antecedentes: 403 y no un 404")
    void actualizar_rechazaLaCuentaSinProvisionar() {
        construirElServicio();
        var paciente = pacienteDePrueba();
        alojarElPaciente(paciente);
        when(usuarioRepository.buscarPorAuthUserIdYOrganizacion(USUARIO_ID, ORGANIZACION_ID))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> historiaClinicaService.actualizar(PACIENTE_ID, actor(),
                request(HEREDOFAMILIARES, PATOLOGICOS, NO_PATOLOGICOS)))
                .as("el sub no es el id de ninguna fila de usuario: un 404 nombraría un recurso que "
                        + "nadie pidió, y el 403 de la plataforma sí dice lo que pasa")
                .isInstanceOf(AccessDeniedException.class)
                .hasMessageContaining("provisionada")
                .hasMessageNotContaining(USUARIO_ID.toString());
        verifyNoInteractions(historiaClinicaRepository);
    }

    // ─────────────────────────────────────────
    // Auxiliares
    // ─────────────────────────────────────────

    private static Paciente pacienteDePrueba() {
        var organizacion = new Organizacion("Clínica de pruebas", PlanTipo.SOLO, null);
        var paciente = spy(new Paciente(organizacion, "Paciente de pruebas", null, null, null, null,
                null));
        lenient().doReturn(PACIENTE_ID).when(paciente).getId();
        return paciente;
    }

    private static HistoriaClinica historiaDePrueba(Paciente paciente) {
        var organizacion = paciente.getOrganizacion();
        var consultorio = new Consultorio(organizacion, "Consultorio de pruebas", null, null);
        var medico = new Medico(organizacion, consultorio, "Dra. de pruebas", null, null, null,
                new BigDecimal("600.00"));
        var autor = spy(new Usuario(organizacion, medico, "Dra. de pruebas", null,
                "medica@prueba.test", RolUsuario.MEDICO, USUARIO_ID));
        lenient().doReturn(CUENTA_ID).when(autor).getId();
        var historia = new HistoriaClinica(paciente, autor);
        historia.actualizarAntecedentes(autor, HEREDOFAMILIARES, PATOLOGICOS, NO_PATOLOGICOS);
        return historia;
    }

    private static HistoriaClinicaRequest request(String heredofamiliares, String patologicos,
            String noPatologicos) {
        return new HistoriaClinicaRequest(heredofamiliares, patologicos, noPatologicos);
    }

    private static AuthenticatedUser actor() {
        return actor(MEDICO_ROLE);
    }

    private static AuthenticatedUser actor(String rol) {
        return new AuthenticatedUser(USUARIO_ID, "medica@prueba.test", rol, ORGANIZACION_ID, null);
    }

    private void alojarElPaciente(Paciente paciente) {
        when(pacienteRepository.buscarPorIdYOrganizacion(PACIENTE_ID, ORGANIZACION_ID))
                .thenReturn(Optional.of(paciente));
    }

    private void alojarLaCuentaDelToken() {
        var organizacion = new Organizacion("Clínica de pruebas", PlanTipo.SOLO, null);
        var cuenta = spy(new Usuario(organizacion, null, "Dra. de pruebas", null,
                "medica@prueba.test", RolUsuario.MEDICO, USUARIO_ID));
        lenient().doReturn(CUENTA_ID).when(cuenta).getId();
        when(usuarioRepository.buscarPorAuthUserIdYOrganizacion(USUARIO_ID, ORGANIZACION_ID))
                .thenReturn(Optional.of(cuenta));
    }

    private HistoriaClinica capturarElGuardado() {
        var captor = ArgumentCaptor.forClass(HistoriaClinica.class);
        verify(historiaClinicaRepository).save(captor.capture());
        return captor.getValue();
    }
}
