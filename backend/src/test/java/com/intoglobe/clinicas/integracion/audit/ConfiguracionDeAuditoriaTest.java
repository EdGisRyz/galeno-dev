package com.intoglobe.clinicas.integracion.audit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * El modo del registro de auditoría (H2): local por omisión y {@code plataforma} cerrado a
 * propósito.
 *
 * <p>Se usa un contexto mínimo ({@link ApplicationContextRunner}) porque lo que se prueba es una
 * decisión de configuración, no la aplicación. La prueba del modo {@code plataforma} es la
 * importante: mientras el contrato HTTP del servicio de auditoría no esté publicado, el arranque
 * tiene que <strong>fallar</strong> y el mensaje tiene que nombrar la limitación y el documento
 * que falta. Un arranque silencioso haría creer que los accesos a pacientes ya se envían a la
 * plataforma, cuando en realidad se quedarían en el log —o en nada, si nadie lo recoge—.</p>
 */
class ConfiguracionDeAuditoriaTest {

    private final ApplicationContextRunner contexto = new ApplicationContextRunner()
            .withUserConfiguration(ConfiguracionDeAuditoria.class);

    @Test
    @DisplayName("sin la propiedad, el modo por omisión es local")
    void sinLaPropiedadElModoPorOmisionEsLocal() {
        contexto.run(aplicacion -> {
            assertThat(aplicacion).hasNotFailed();
            assertThat(aplicacion).getBean(RegistroDeAuditoria.class)
                    .as("el desarrollo y la suite auditan al log sin configurar nada")
                    .isInstanceOf(AuditoriaLocal.class);
        });
    }

    @Test
    @DisplayName("con audit.integracion.modo=local se usa el registro local")
    void conModoLocalSeUsaElRegistroLocal() {
        contexto.withPropertyValues("audit.integracion.modo=local")
                .run(aplicacion -> {
                    assertThat(aplicacion).hasNotFailed();
                    assertThat(aplicacion).getBean(RegistroDeAuditoria.class)
                            .isInstanceOf(AuditoriaLocal.class);
                });
    }

    @Test
    @DisplayName("audit.integracion.modo=plataforma falla el arranque y nombra la limitación y el documento que falta")
    void conModoPlataformaElArranqueFallaConLaLimitacion() {
        contexto.withPropertyValues("audit.integracion.modo=plataforma")
                .run(aplicacion -> {
                    assertThat(aplicacion).hasFailed();
                    assertThat(aplicacion).getFailure()
                            .hasStackTraceContaining(IllegalStateException.class.getName())
                            .hasStackTraceContaining("audit.integracion.modo")
                            .hasStackTraceContaining("contrato")
                            .hasStackTraceContaining("services/audit/docs/INTEGRACION.md");
                });
    }

    @Test
    @DisplayName("un modo desconocido no cae en local por descarte: el arranque falla")
    void conModoDesconocidoElArranqueFalla() {
        contexto.withPropertyValues("audit.integracion.modo=produccion")
                .run(aplicacion -> {
                    assertThat(aplicacion).hasFailed();
                    assertThat(aplicacion).getFailure()
                            .hasStackTraceContaining(IllegalStateException.class.getName())
                            .hasStackTraceContaining("solo admite local o plataforma");
                });
    }
}
