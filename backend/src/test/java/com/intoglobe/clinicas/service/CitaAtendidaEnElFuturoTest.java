package com.intoglobe.clinicas.service;

import java.lang.reflect.Modifier;
import java.time.OffsetDateTime;
import java.util.Arrays;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.intoglobe.clinicas.exception.CitaAtendidaEnElFuturoException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pruebas del rechazo que impide declarar atendida una cita que todavía no empezó.
 *
 * <p>El mensaje es el único dato que el cliente recibe, así que se fija aquí: dice qué pasó y cómo salir, y
 * no transporta ningún dato clínico que el cliente no haya enviado. La factoría solo recibe el instante de
 * inicio, que es lo que hace imposible colar el nombre de la persona o el motivo de la consulta.</p>
 */
class CitaAtendidaEnElFuturoTest {

    @Test
    @DisplayName("el mensaje nombra el inicio de la cita y el camino de salida")
    void elMensajeNombraElInicioYElCaminoDeSalida() {
        var inicio = OffsetDateTime.parse("2030-05-20T09:00:00-06:00");

        var excepcion = CitaAtendidaEnElFuturoException.porNoHaberEmpezado(inicio);

        assertThat(excepcion.getMessage())
                .contains(inicio.toString())
                .contains("todavía no ha empezado")
                .contains("hora de inicio");
    }

    @Test
    @DisplayName("la excepción solo se construye por su factoría y solo con el instante de inicio")
    void laExcepcionSoloSeConstruyePorSuFactoriaYConElInstanteDeInicio() {
        assertThat(CitaAtendidaEnElFuturoException.class.getDeclaredConstructors())
                .as("un constructor público dejaría construir el rechazo sin mensaje seguro")
                .allMatch(constructor -> Modifier.isPrivate(constructor.getModifiers()));
        assertThat(Arrays.stream(CitaAtendidaEnElFuturoException.class.getDeclaredMethods())
                .filter(metodo -> Modifier.isStatic(metodo.getModifiers()))
                .filter(metodo -> metodo.getReturnType()
                        .equals(CitaAtendidaEnElFuturoException.class)))
                .allMatch(metodo -> Arrays.equals(metodo.getParameterTypes(),
                        new Class<?>[] {OffsetDateTime.class}));
    }
}
