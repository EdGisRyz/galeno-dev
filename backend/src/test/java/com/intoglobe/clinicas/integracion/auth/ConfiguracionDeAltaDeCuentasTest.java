package com.intoglobe.clinicas.integracion.auth;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import com.intoglobe.clinicas.model.RolUsuario;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * El modo de alta de identidad (H1): local por omisión y {@code plataforma} cerrado a propósito.
 *
 * <p>Se usa un contexto mínimo ({@link ApplicationContextRunner}) para no pagar un arranque completo:
 * lo que se prueba es la decisión de configuración, no la aplicación. La prueba del modo
 * {@code plataforma} es la importante: mientras el contrato de alta del AuthService no exista, el
 * arranque tiene que <strong>fallar</strong> y el mensaje tiene que nombrar la limitación y el
 * documento que falta, porque un arranque silencioso haría creer que contra staging las cuentas
 * reales ya se crean.</p>
 */
class ConfiguracionDeAltaDeCuentasTest {

    private final ApplicationContextRunner contexto = new ApplicationContextRunner()
            .withUserConfiguration(ConfiguracionDeAltaDeCuentas.class);

    @Test
    @DisplayName("sin la propiedad, el modo por omisión es local")
    void sinLaPropiedadElModoPorOmisionEsLocal() {
        contexto.run(aplicacion -> {
            assertThat(aplicacion).hasNotFailed();
            assertThat(aplicacion).getBean(RegistroDeCuentasDeIdentidad.class)
                    .as("el desarrollo y la suite arrancan sin configurar nada")
                    .isInstanceOf(RegistroLocalDeCuentas.class);
        });
    }

    @Test
    @DisplayName("con auth.integracion.modo=local se usa la implementación local")
    void conModoLocalSeUsaLaImplementacionLocal() {
        contexto.withPropertyValues("auth.integracion.modo=local")
                .run(aplicacion -> {
                    assertThat(aplicacion).hasNotFailed();
                    assertThat(aplicacion).getBean(RegistroDeCuentasDeIdentidad.class)
                            .isInstanceOf(RegistroLocalDeCuentas.class);
                });
    }

    @Test
    @DisplayName("H1: con auth.integracion.modo=plataforma el arranque falla y nombra la limitación y el documento")
    void conModoPlataformaElArranqueFallaConLaLimitacion() {
        contexto.withPropertyValues("auth.integracion.modo=plataforma")
                .run(aplicacion -> {
                    assertThat(aplicacion).hasFailed();
                    assertThat(aplicacion).getFailure()
                            .hasStackTraceContaining(IllegalStateException.class.getName())
                            .hasStackTraceContaining("auth.integracion.modo")
                            .hasStackTraceContaining("contrato")
                            .hasStackTraceContaining("docs/limitacion-alta-de-cuentas-auth.md");
                });
    }

    @Test
    @DisplayName("H1: un modo desconocido no cae en local por descarte: el arranque falla")
    void conModoDesconocidoElArranqueFalla() {
        contexto.withPropertyValues("auth.integracion.modo=produccion")
                .run(aplicacion -> {
                    assertThat(aplicacion).hasFailed();
                    assertThat(aplicacion).getFailure()
                            .hasStackTraceContaining(IllegalStateException.class.getName())
                            .hasStackTraceContaining("solo admite local o plataforma");
                });
    }

    @Test
    @DisplayName("la implementación local devuelve un identificador nuevo, no nulo y distinto por cuenta")
    void laImplementacionLocalDevuelveUnIdentificadorNuevoPorCuenta() {
        var local = new RegistroLocalDeCuentas();
        var alta = new AltaDeCuenta("persona@example.com", "Persona Demo", RolUsuario.ADMIN,
                UUID.randomUUID(), "clinica-demo");

        var primera = local.registrar(alta);
        var segunda = local.registrar(alta);

        assertThat(primera).isNotNull();
        assertThat(segunda)
                .as("dos altas no pueden compartir identidad: es lo que la columna única impide")
                .isNotEqualTo(primera);
        assertThat(primera.version()).as("es un UUID v4 generado en el proceso").isEqualTo(4);
    }
}
