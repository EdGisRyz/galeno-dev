package com.intoglobe.clinicas.service;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import com.intoglobe.clinicas.integracion.audit.AccionAuditada;
import com.intoglobe.clinicas.integracion.audit.EmisorDeAuditoria;
import com.intoglobe.clinicas.integracion.audit.ObjetoAuditado;
import com.intoglobe.clinicas.integracion.audit.RecursoAuditado;
import com.intoglobe.clinicas.repository.NotaConsultaRepository;
import com.intoglobe.clinicas.repository.PacienteConUltimaActividad;
import com.intoglobe.clinicas.security.AuthenticatedUser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Pruebas unitarias de {@link RetencionService}: solo {@code ADMIN} consulta, sin contexto de
 * Spring.
 */
@ExtendWith(MockitoExtension.class)
class RetencionServiceTest {

    private static final UUID ORGANIZACION_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID USUARIO_ID = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID PACIENTE_ID = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final List<String> ROLES_SIN_ACCESO = List.of("MEDICO", "RECEPCIONISTA",
            "PACIENTE");

    @Mock
    private NotaConsultaRepository notaConsultaRepository;

    @Mock
    private EmisorDeAuditoria emisorDeAuditoria;

    private RetencionService retencionService;

    private void construirElServicio() {
        retencionService = new RetencionService(notaConsultaRepository, emisorDeAuditoria);
    }

    @Test
    @DisplayName("ADMIN recibe los candidatos a purga, y el listado queda auditado por su conteo")
    void candidatosAPurga_devuelveLaListaYAuditaPorConteo() {
        construirElServicio();
        var fila = candidatoDePrueba();
        when(notaConsultaRepository.listarPacientesConExpedienteVencido(eq(ORGANIZACION_ID), any()))
                .thenReturn(List.of(fila));

        var candidatos = retencionService.candidatosAPurga(actor("ADMIN"));

        assertThat(candidatos).hasSize(1);
        assertThat(candidatos.get(0).pacienteId()).isEqualTo(PACIENTE_ID);
        assertThat(candidatos.get(0).nombrePaciente()).isEqualTo(fila.getNombrePaciente());
        assertThat(candidatos.get(0).ultimaActividad()).isEqualTo(fila.getUltimaActividad());

        var captor = ArgumentCaptor.forClass(ObjetoAuditado.class);
        verify(emisorDeAuditoria).emitir(any(), eq(AccionAuditada.LISTADO_DE_CANDIDATOS_A_PURGA),
                eq(RecursoAuditado.RETENCION), captor.capture());
        assertThat(captor.getValue())
                .as("se audita por conteo, no por los pacientes de la lista: es una consulta masiva")
                .isEqualTo(new ObjetoAuditado.ConjuntoDeRegistros(1));
    }

    @Test
    @DisplayName("el piso de retención que se pasa al repositorio son cinco años atrás de hoy")
    void candidatosAPurga_calculaElPisoDeCincoAnios() {
        construirElServicio();
        when(notaConsultaRepository.listarPacientesConExpedienteVencido(any(), any()))
                .thenReturn(List.of());

        var antesDeLaLlamada = OffsetDateTime.now().minusYears(5);
        retencionService.candidatosAPurga(actor("ADMIN"));
        var despuesDeLaLlamada = OffsetDateTime.now().minusYears(5);

        var captor = ArgumentCaptor.forClass(OffsetDateTime.class);
        verify(notaConsultaRepository).listarPacientesConExpedienteVencido(eq(ORGANIZACION_ID),
                captor.capture());
        assertThat(captor.getValue()).isBetween(antesDeLaLlamada.minusSeconds(5), despuesDeLaLlamada);
    }

    @Test
    @DisplayName("quien no es ADMIN no consulta la retención, y nada se audita")
    void candidatosAPurga_rechazaALosRolesSinAcceso() {
        construirElServicio();
        for (String rol : ROLES_SIN_ACCESO) {
            assertThatThrownBy(() -> retencionService.candidatosAPurga(actor(rol)))
                    .as("%s no decide qué hacer con un expediente vencido", rol)
                    .isInstanceOf(AccessDeniedException.class);
        }
        verifyNoInteractions(notaConsultaRepository, emisorDeAuditoria);
    }

    private static AuthenticatedUser actor(String rol) {
        return new AuthenticatedUser(USUARIO_ID, "admin@prueba.test", rol, ORGANIZACION_ID, null);
    }

    private static PacienteConUltimaActividad candidatoDePrueba() {
        return new PacienteConUltimaActividad() {
            @Override
            public String getPacienteId() {
                return PACIENTE_ID.toString();
            }

            @Override
            public String getNombrePaciente() {
                return "Paciente con expediente vencido";
            }

            @Override
            public OffsetDateTime getUltimaActividad() {
                return OffsetDateTime.parse("2019-12-15T11:20:00-06:00");
            }
        };
    }
}
