package com.intoglobe.clinicas.mapper;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.intoglobe.clinicas.model.Cita;
import com.intoglobe.clinicas.model.Consultorio;
import com.intoglobe.clinicas.model.Medico;
import com.intoglobe.clinicas.model.NotaConsulta;
import com.intoglobe.clinicas.model.Organizacion;
import com.intoglobe.clinicas.model.Paciente;
import com.intoglobe.clinicas.model.PlanTipo;
import com.intoglobe.clinicas.model.RolUsuario;
import com.intoglobe.clinicas.model.Usuario;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.spy;

/**
 * Prueba {@link NotaConsultaMapper#aResponse} en el punto que motivó el campo {@code autorNombre}: qué
 * nombre elige cuando el de la cuenta y el del médico vinculado no coinciden.
 */
class NotaConsultaMapperTest {

    private static final BigDecimal TARIFA = new BigDecimal("600.00");

    @Test
    @DisplayName("autorNombre prefiere el nombre del médico vinculado sobre el de la cuenta")
    void aResponse_prefiereElNombreDelMedicoSobreElDeLaCuenta() {
        var organizacion = new Organizacion("Clínica de pruebas", PlanTipo.SOLO, null);
        var consultorio = new Consultorio(organizacion, "Consultorio de pruebas", null, null);
        var medico = new Medico(organizacion, consultorio, "Dr. Juan Fernández", null, null, null, TARIFA);
        var cuenta = spy(new Usuario(organizacion, medico, "cuenta sin nombre de pantalla", null,
                "juan.fernandez@prueba.test", RolUsuario.MEDICO, UUID.randomUUID()));
        lenient().doReturn(UUID.randomUUID()).when(cuenta).getId();
        var paciente = spy(new Paciente(organizacion, "Paciente de pruebas", null, null, null, null, null));
        doReturn(UUID.randomUUID()).when(paciente).getId();
        var cita = spy(new Cita(organizacion, paciente, medico, consultorio, OffsetDateTime.now(),
                (short) 30, "Consulta"));
        doReturn(UUID.randomUUID()).when(cita).getId();
        cita.marcarAtendida();
        var nota = spy(new NotaConsulta(cita, cuenta, "Contenido de la nota", null, null, null,
                null, null, null, null, null, "Diagnóstico", "Tratamiento"));
        doReturn(UUID.randomUUID()).when(nota).getId();

        var respuesta = NotaConsultaMapper.aResponse(nota);

        assertThat(respuesta.autorNombre())
                .as("el nombre profesional del médico es el que el resto de la app ya muestra")
                .isEqualTo("Dr. Juan Fernández");
    }

    @Test
    @DisplayName("autorNombre cae al nombre de la cuenta cuando no tiene médico vinculado")
    void aResponse_caeAlNombreDeLaCuentaSinMedicoVinculado() {
        var organizacion = new Organizacion("Clínica de pruebas", PlanTipo.SOLO, null);
        var consultorio = new Consultorio(organizacion, "Consultorio de pruebas", null, null);
        var medicoDeLaCita = new Medico(organizacion, consultorio, "Dr. Juan Fernández", null, null, null,
                TARIFA);
        var cuenta = spy(new Usuario(organizacion, null, "Recepción Ruiz", null,
                "recepcion@prueba.test", RolUsuario.RECEPCIONISTA, UUID.randomUUID()));
        lenient().doReturn(UUID.randomUUID()).when(cuenta).getId();
        var paciente = spy(new Paciente(organizacion, "Paciente de pruebas", null, null, null, null, null));
        doReturn(UUID.randomUUID()).when(paciente).getId();
        var cita = spy(new Cita(organizacion, paciente, medicoDeLaCita, consultorio, OffsetDateTime.now(),
                (short) 30, "Consulta"));
        doReturn(UUID.randomUUID()).when(cita).getId();
        cita.marcarAtendida();
        var nota = spy(new NotaConsulta(cita, cuenta, "Contenido de la nota", null, null, null,
                null, null, null, null, null, "Diagnóstico", "Tratamiento"));
        doReturn(UUID.randomUUID()).when(nota).getId();

        var respuesta = NotaConsultaMapper.aResponse(nota);

        assertThat(respuesta.autorNombre()).isEqualTo("Recepción Ruiz");
    }
}
