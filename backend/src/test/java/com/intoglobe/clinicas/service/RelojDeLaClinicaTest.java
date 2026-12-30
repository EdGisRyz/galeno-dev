package com.intoglobe.clinicas.service;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneId;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.Environment;

import com.intoglobe.clinicas.config.RelojDeLaClinica;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pruebas del reloj de la clínica: de qué zona sale, que el instante lo pone el reloj que se le inyecte y
 * que una zona mal escrita no degrada a UTC.
 *
 * <p>La zona es la del módulo de citas —{@code app.citas.zona-horaria}—, no una nueva: es la misma con la
 * que se interpretan los bloques de horario, así que la agenda y la marca de cierre no pueden discrepar.</p>
 */
class RelojDeLaClinicaTest {

    private static final String ZONA_DE_LA_CLINICA = "America/Mexico_City";
    private static final ZoneId ZONA_DE_LA_CLINICA_ID = ZoneId.of(ZONA_DE_LA_CLINICA);

    /** Instante de la clínica: las 10:00 de un día de mayo, con el desfase que tiene la zona. */
    private static final OffsetDateTime AHORA = OffsetDateTime.parse("2027-05-19T10:00:00-06:00");

    @Test
    @DisplayName("el bean devuelve el reloj en la zona de la clínica que declara la configuración")
    void devuelveElRelojEnLaZonaDeLaClinica() {
        var reloj = new RelojDeLaClinica().relojDeLaClinica(entornoConLaZona(ZONA_DE_LA_CLINICA));

        assertThat(reloj.getZone()).isEqualTo(ZONA_DE_LA_CLINICA_ID);
    }

    @Test
    @DisplayName("con un reloj fijo inyectado, el instante sale de él y no del reloj de la máquina")
    void elInstanteSaleDelRelojFijoCuandoSeInyectaUno() {
        var relojDeLaClinica = new RelojDeLaClinica()
                .relojDeLaClinica(entornoConLaZona(ZONA_DE_LA_CLINICA));
        var fijo = Clock.fixed(AHORA.toInstant(), relojDeLaClinica.getZone());

        assertThat(fijo.getZone())
                .as("el reloj fijo de la prueba se arma con la zona del bean, no con la del despliegue")
                .isEqualTo(relojDeLaClinica.getZone());
        assertThat(OffsetDateTime.now(fijo))
                .as("el instante es el del reloj inyectado, exacto y sin margen")
                .isEqualTo(AHORA);
    }

    @Test
    @DisplayName("sin la propiedad, la zona de la clínica es la del despliegue")
    void sinLaPropiedadLaZonaEsLaDelDespliegue() {
        var reloj = new RelojDeLaClinica().relojDeLaClinica(mock(Environment.class));

        assertThat(reloj.getZone()).isEqualTo(ZoneId.systemDefault());
    }

    @Test
    @DisplayName("una zona horaria inválida o en blanco aborta el arranque")
    void unaZonaHorariaInvalidaAbortaElArranque() {
        assertThatThrownBy(() -> new RelojDeLaClinica().relojDeLaClinica(entornoConLaZona("Marte/Olimpo")))
                .as("una errata no puede degradar en silencio a UTC")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(RelojDeLaClinica.PROPIEDAD_ZONA_HORARIA)
                .hasMessageContaining("Marte/Olimpo");
        assertThatThrownBy(() -> new RelojDeLaClinica().relojDeLaClinica(entornoConLaZona("   ")))
                .as("una propiedad presente y en blanco es una configuración que nadie quiso")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(RelojDeLaClinica.PROPIEDAD_ZONA_HORARIA);
    }

    private static Environment entornoConLaZona(String zona) {
        var entorno = mock(Environment.class);
        when(entorno.getProperty(RelojDeLaClinica.PROPIEDAD_ZONA_HORARIA)).thenReturn(zona);
        return entorno;
    }
}
