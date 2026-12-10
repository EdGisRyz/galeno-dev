package com.intoglobe.clinicas.security.limite;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.intoglobe.clinicas.security.limite.DireccionDeOrigen;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * De dónde sale la IP del cliente, y por qué la cabecera no se cree por omisión (H7).
 *
 * <p>El límite por IP vale lo que vale la IP. Si el backend creyera {@code X-Forwarded-For} sin
 * comprobar que hay un proxy delante, cualquiera escribiría una IP distinta en cada petición y
 * tendría intentos infinitos: el límite sería decorativo. Por eso la cabecera se ignora salvo que
 * {@code app.seguridad.confiar-en-proxy} diga que hay un proxy de confianza, y ese valor por omisión
 * es {@code false}.</p>
 *
 * <p>La función es pura —recibe la dirección de la conexión y la cabecera, devuelve la IP— para que
 * estos casos no necesiten levantar un servidor. Un valor que no es una dirección no se acepta: cae
 * en la dirección de la conexión, que agrupa de más en vez de repartir de menos.</p>
 */
class LimiteDeLaDireccionDeOrigenTest {

    private static final String CONEXION = "10.1.2.3";

    @Test
    @DisplayName("sin proxy de confianza la cabecera X-Forwarded-For se ignora y manda la conexión")
    void sinProxyLaCabeceraSeIgnora() {
        assertThat(DireccionDeOrigen.resolver(CONEXION, "203.0.113.7", false))
                .isEqualTo(CONEXION);
    }

    @Test
    @DisplayName("con proxy de confianza se usa la primera dirección de la cabecera")
    void conProxySeUsaLaPrimeraDireccionDeLaCabecera() {
        assertThat(DireccionDeOrigen.resolver(CONEXION, "203.0.113.7, 10.9.9.9, 10.8.8.8", true))
                .as("el proxy agrega su propia IP al final; el cliente es el primero")
                .isEqualTo("203.0.113.7");
    }

    @Test
    @DisplayName("con proxy de confianza una cabecera vacía o que no es una dirección cae en la conexión")
    void conProxyUnaCabeceraInvalidaCaeEnLaConexion() {
        assertThat(DireccionDeOrigen.resolver(CONEXION, "  ", true)).isEqualTo(CONEXION);
        assertThat(DireccionDeOrigen.resolver(CONEXION, "desconocido", true)).isEqualTo(CONEXION);
        assertThat(DireccionDeOrigen.resolver(CONEXION, "203.0.113.7, basura", true))
                .isEqualTo("203.0.113.7");
        assertThat(DireccionDeOrigen.resolver(CONEXION, null, true)).isEqualTo(CONEXION);
    }

    @Test
    @DisplayName("también se reconoce una dirección IPv6, que es lo que trae la conexión en algunas redes")
    void reconoceUnaDireccionIpv6() {
        assertThat(DireccionDeOrigen.resolver("2001:db8::1", null, false)).isEqualTo("2001:db8::1");
        assertThat(DireccionDeOrigen.resolver(CONEXION, "2001:db8::7", true)).isEqualTo("2001:db8::7");
    }

    @Test
    @DisplayName("sin conexión identificable y sin cabecera la clave es una sola: agrupa, no reparte")
    void sinDireccionNiCabeceraDevuelveDesconocida() {
        assertThat(DireccionDeOrigen.resolver(null, null, false))
                .isEqualTo(DireccionDeOrigen.DESCONOCIDA);
        assertThat(DireccionDeOrigen.resolver("   ", null, false))
                .isEqualTo(DireccionDeOrigen.DESCONOCIDA);
    }
}
