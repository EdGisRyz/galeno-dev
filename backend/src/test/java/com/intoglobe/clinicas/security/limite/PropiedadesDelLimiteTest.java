package com.intoglobe.clinicas.security.limite;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import com.intoglobe.clinicas.security.limite.PropiedadesDelLimite;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Lectura de las cinco propiedades del límite y el arranque que falla cerrado (H7, ADR-018).
 *
 * <p>Una errata no puede caer en un valor por descarte: {@code intentos-por-minuto=ninguno} o
 * {@code -1} abortan el arranque nombrando la propiedad, igual que {@code auth.integracion.modo}
 * (ADR-009). Un límite en cero o negativo no es «desactivado», es una configuración que nadie quiso y
 * que dejaría el registro público sin protección o bloqueado para siempre.</p>
 *
 * <p><strong>Presente y en blanco también aborta.</strong> La línea base versionada da un valor a
 * todas las propiedades, así que un blanco solo aparece cuando algo se resolvió vacío —una variable de
 * entorno sin valor, una copia local incompleta—: en ese caso callar y usar el default esconde la
 * avería, y el límite se quedaría con un valor que nadie eligió. La propiedad ausente sí toma el valor
 * por omisión documentado, que es el caso de un perfil que no la declara.</p>
 */
class PropiedadesDelLimiteTest {

    private final MockEnvironment entorno = new MockEnvironment();

    @Test
    @DisplayName("sin las propiedades toma los valores por omisión documentados, y NO confía en el proxy")
    void sinPropiedadesUsaLosValoresPorOmision() {
        PropiedadesDelLimite propiedades = PropiedadesDelLimite.desdeEntorno(entorno);

        assertThat(propiedades.intentosPorMinuto()).isEqualTo(PropiedadesDelLimite.POR_MINUTO_POR_OMISION);
        assertThat(propiedades.intentosPorDia()).isEqualTo(PropiedadesDelLimite.POR_DIA_POR_OMISION);
        assertThat(propiedades.cuotaDeAltasPorDia())
                .as("hay un techo global de altas, no solo límites por IP")
                .isEqualTo(PropiedadesDelLimite.CUOTA_DE_ALTAS_POR_DIA_POR_OMISION);
        assertThat(propiedades.maximoDeIps()).isEqualTo(PropiedadesDelLimite.MAXIMO_DE_IPS_POR_OMISION);
        assertThat(propiedades.confiarEnProxy())
                .as("confiar en X-Forwarded-For sin proxy delante permite falsear la IP")
                .isFalse();
    }

    @Test
    @DisplayName("lee las cinco propiedades cuando están declaradas")
    void leeLasCincoPropiedades() {
        entorno.setProperty(PropiedadesDelLimite.PROPIEDAD_INTENTOS_POR_MINUTO, "7");
        entorno.setProperty(PropiedadesDelLimite.PROPIEDAD_INTENTOS_POR_DIA, "31");
        entorno.setProperty(PropiedadesDelLimite.PROPIEDAD_CUOTA_DE_ALTAS_POR_DIA, "140");
        entorno.setProperty(PropiedadesDelLimite.PROPIEDAD_MAXIMO_DE_IPS, "500");
        entorno.setProperty(PropiedadesDelLimite.PROPIEDAD_CONFIAR_EN_PROXY, "true");

        PropiedadesDelLimite propiedades = PropiedadesDelLimite.desdeEntorno(entorno);

        assertThat(propiedades.intentosPorMinuto()).isEqualTo(7);
        assertThat(propiedades.intentosPorDia()).isEqualTo(31);
        assertThat(propiedades.cuotaDeAltasPorDia()).isEqualTo(140);
        assertThat(propiedades.maximoDeIps()).isEqualTo(500);
        assertThat(propiedades.confiarEnProxy()).isTrue();
    }

    @Test
    @DisplayName("una propiedad en blanco aborta el arranque en vez de tomar el valor por omisión")
    void unaPropiedadEnBlancoAbortaElArranque() {
        entorno.setProperty(PropiedadesDelLimite.PROPIEDAD_INTENTOS_POR_MINUTO, "  ");

        assertThatThrownBy(() -> PropiedadesDelLimite.desdeEntorno(entorno))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(PropiedadesDelLimite.PROPIEDAD_INTENTOS_POR_MINUTO);
    }

    @Test
    @DisplayName("un límite que no es un entero positivo aborta el arranque nombrando la propiedad")
    void unLimiteInvalidoAbortaElArranque() {
        for (String invalido : new String[] {"muchos", "0", "-1"}) {
            entorno.setProperty(PropiedadesDelLimite.PROPIEDAD_INTENTOS_POR_MINUTO, invalido);

            assertThatThrownBy(() -> PropiedadesDelLimite.desdeEntorno(entorno))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining(PropiedadesDelLimite.PROPIEDAD_INTENTOS_POR_MINUTO);
        }
    }

    @Test
    @DisplayName("una cuota diaria por IP inválida también aborta, y su mensaje nombra la suya")
    void unaCuotaDiariaInvalidaAbortaElArranque() {
        entorno.setProperty(PropiedadesDelLimite.PROPIEDAD_INTENTOS_POR_DIA, "0");

        assertThatThrownBy(() -> PropiedadesDelLimite.desdeEntorno(entorno))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(PropiedadesDelLimite.PROPIEDAD_INTENTOS_POR_DIA);
    }

    @Test
    @DisplayName("una cuota global de altas inválida aborta el arranque: no se puede dejar el techo en cero")
    void unaCuotaGlobalInvalidaAbortaElArranque() {
        entorno.setProperty(PropiedadesDelLimite.PROPIEDAD_CUOTA_DE_ALTAS_POR_DIA, "0");

        assertThatThrownBy(() -> PropiedadesDelLimite.desdeEntorno(entorno))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(PropiedadesDelLimite.PROPIEDAD_CUOTA_DE_ALTAS_POR_DIA);
    }

    @Test
    @DisplayName("un techo de IP inválido aborta el arranque: el techo no puede quedar abierto")
    void unTechoDeIpsInvalidoAbortaElArranque() {
        entorno.setProperty(PropiedadesDelLimite.PROPIEDAD_MAXIMO_DE_IPS, "muchas");

        assertThatThrownBy(() -> PropiedadesDelLimite.desdeEntorno(entorno))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(PropiedadesDelLimite.PROPIEDAD_MAXIMO_DE_IPS);
    }

    @Test
    @DisplayName("confiar-en-proxy acepta solo true o false; cualquier otra cosa aborta")
    void confiarEnProxySoloAceptaBooleanos() {
        entorno.setProperty(PropiedadesDelLimite.PROPIEDAD_CONFIAR_EN_PROXY, "si");

        assertThatThrownBy(() -> PropiedadesDelLimite.desdeEntorno(entorno))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(PropiedadesDelLimite.PROPIEDAD_CONFIAR_EN_PROXY);

        entorno.setProperty(PropiedadesDelLimite.PROPIEDAD_CONFIAR_EN_PROXY, " ");
        assertThatThrownBy(() -> PropiedadesDelLimite.desdeEntorno(entorno))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(PropiedadesDelLimite.PROPIEDAD_CONFIAR_EN_PROXY);
    }
}
