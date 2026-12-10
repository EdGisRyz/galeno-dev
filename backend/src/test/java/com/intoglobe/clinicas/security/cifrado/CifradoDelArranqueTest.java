package com.intoglobe.clinicas.security.cifrado;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.StandardEnvironment;

import com.intoglobe.clinicas.BackendApplication;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Arranque fail-closed de la llave maestra de cifrado (H4, ADR-017).
 *
 * <p>Un sistema clínico que arranca sin la llave con la que cifró sus API keys no está degradado:
 * está a punto de no poder leer lo que ya guardó. Por eso la comprobación corre en todos los
 * perfiles —igual que la de {@code auth.public.key} (ADR-009)— y el mensaje nombra la propiedad, la
 * variable de entorno, el comando para generar la llave y el ADR donde está la decisión. Sin esos
 * cuatro datos, el que despliega tiene que buscar; con ellos, arregla el arranque.</p>
 *
 * <p>La variante que arranca la aplicación real prueba que la comprobación está en el contexto de
 * verdad y no solo en una clase suelta. El resto usa un contexto mínimo con un entorno vacío —sin
 * las propiedades del sistema que trae la JVM— para no pagar un arranque completo por cada valor
 * inválido y para que el caso «sin la propiedad» sea de verdad sin ella.</p>
 */
class CifradoDelArranqueTest {

    /** Base H2 propia de este arranque: ver el Javadoc de {@code arrancarAplicacion}. */
    private static final String BASE_DE_ARRANQUE =
            "jdbc:h2:mem:arranque_cifrado;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1";

    @Test
    @DisplayName("Sin la propiedad galeno.cifrado.llave-maestra el contexto no arranca")
    void sinPropiedadElContextoNoArranca() {
        contexto().run(aplicacion -> esperarArranqueFallido(aplicacion));
    }

    @Test
    @DisplayName("Con la llave maestra en blanco el contexto no arranca")
    void conLlaveEnBlancoElContextoNoArranca() {
        contexto().withPropertyValues("galeno.cifrado.llave-maestra=   ")
                .run(aplicacion -> esperarArranqueFallido(aplicacion));
    }

    @Test
    @DisplayName("Con una llave maestra que no es base64 el contexto no arranca")
    void conLlaveQueNoEsBase64ElContextoNoArranca() {
        contexto().withPropertyValues("galeno.cifrado.llave-maestra=esto-no-es-base64")
                .run(aplicacion -> esperarArranqueFallido(aplicacion));
    }

    @Test
    @DisplayName("Con una llave maestra de 16 bytes el contexto no arranca (AES-256 exige 32)")
    void conLlaveDe16BytesElContextoNoArranca() {
        contexto().withPropertyValues("galeno.cifrado.llave-maestra=" + LlaveMaestraDePrueba.DE_DIEZ_Y_SEIS_BYTES)
                .run(aplicacion -> {
                    assertThat(aplicacion).hasFailed();
                    assertThat(aplicacion).getFailure()
                            .hasStackTraceContaining(CifradoDeApiKeys.MENSAJE_LLAVE_INVALIDA)
                            .hasStackTraceContaining("mide 16 bytes");
                });
    }

    @Test
    @DisplayName("Con una llave maestra de 15 bytes el contexto no arranca")
    void conLlaveDe15BytesElContextoNoArranca() {
        contexto().withPropertyValues("galeno.cifrado.llave-maestra=" + LlaveMaestraDePrueba.DE_QUINCE_BYTES)
                .run(aplicacion -> esperarArranqueFallido(aplicacion));
    }

    @Test
    @DisplayName("Con una llave maestra de 32 bytes el contexto arranca y el cifrado queda registrado")
    void conLlaveDe32BytesElContextoArranca() {
        contexto().withPropertyValues("galeno.cifrado.llave-maestra=" + LlaveMaestraDePrueba.VALOR)
                .run(aplicacion -> {
                    assertThat(aplicacion).hasNotFailed();
                    assertThat(LlaveMaestraDeCifrado.actual().descifrar(LlaveMaestraDeCifrado.actual().cifrar("sk-1")))
                            .as("el cifrado que queda en uso es el de la llave configurada")
                            .isEqualTo("sk-1");
                });
    }

    @Test
    @DisplayName("La aplicación real no arranca con la llave maestra en blanco, ni con el perfil test activo")
    void laAplicacionRealNoArrancaConLaLlaveEnBlanco() {
        assertThatThrownBy(() -> arrancarAplicacion("--galeno.cifrado.llave-maestra="))
                .as("el perfil test no puede desactivar el fail-closed de la llave de cifrado")
                .hasStackTraceContaining(IllegalStateException.class.getName())
                .hasStackTraceContaining(CifradoDeApiKeys.PROPIEDAD)
                .hasStackTraceContaining(CifradoDeApiKeys.VARIABLE_DE_ENTORNO)
                .hasStackTraceContaining("openssl rand -base64 32")
                .hasStackTraceContaining("ADR-017");
    }

    /**
     * Crea el contexto mínimo de la comprobación sin las propiedades del sistema de la JVM.
     *
     * <p>Un valor exportado para correr la suite —la llave que necesita el perfil {@code test}—
     * haría pasar el caso «sin la propiedad», que es justo el que tiene que fallar. Quitar las dos
     * fuentes del proceso deja el entorno tan limpio como el de un despliegue sin configuración.</p>
     *
     * @return el runner con la configuración de arranque y sin fuentes del proceso
     */
    private static ApplicationContextRunner contexto() {
        return new ApplicationContextRunner()
                .withInitializer(contexto -> {
                    ConfigurableEnvironment entorno = contexto.getEnvironment();
                    entorno.getPropertySources()
                            .remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
                    entorno.getPropertySources()
                            .remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
                })
                .withUserConfiguration(CifradoStartupConfig.class);
    }

    /**
     * Arranca la aplicación real con el perfil {@code test}.
     *
     * <p>El puerto es efímero para no chocar con nada. Los argumentos se pasan por línea de
     * comandos, que es la fuente de mayor precedencia: así un {@code --galeno.cifrado.llave-maestra=}
     * vacío gana sobre cualquier valor del perfil, que es exactamente el bypass que se quiere
     * descartar.</p>
     *
     * <p><strong>Base de datos propia, no la compartida.</strong> Este arranque llega hasta
     * Flyway antes de morir en la llave (la llave se valida en un bean, y el DataSource se crea
     * antes), así que migra y, al cerrar el contexto, cierra la H2. Si usara la base compartida
     * {@code galeno_test}, el orden de ejecución de la suite decidiría el resultado de otras
     * pruebas —el cierre deja el {@code CHECK} de {@code organizacion} vacío y la siguiente
     * prueba falla por un motivo que no es suyo—. Con una base en memoria por nombre, este
     * arranque no toca nada de nadie.</p>
     *
     * @param argumentos argumentos de línea de comandos adicionales
     * @return el contexto ya arrancado (el llamador lo cierra)
     */
    private static ConfigurableApplicationContext arrancarAplicacion(String... argumentos) {
        String[] todos = new String[argumentos.length + 2];
        todos[0] = "--server.port=0";
        todos[1] = "--spring.datasource.url=" + BASE_DE_ARRANQUE;
        System.arraycopy(argumentos, 0, todos, 2, argumentos.length);
        return new SpringApplicationBuilder(BackendApplication.class)
                .profiles("test")
                .run(todos);
    }

    private static void esperarArranqueFallido(AssertableApplicationContext aplicacion) {
        assertThat(aplicacion).hasFailed();
        assertThat(aplicacion).getFailure()
                .hasStackTraceContaining(IllegalStateException.class.getName())
                .hasStackTraceContaining(CifradoDeApiKeys.MENSAJE_LLAVE_INVALIDA)
                .hasStackTraceContaining(CifradoDeApiKeys.PROPIEDAD)
                .hasStackTraceContaining(CifradoDeApiKeys.VARIABLE_DE_ENTORNO)
                .hasStackTraceContaining("openssl rand -base64 32")
                .hasStackTraceContaining("ADR-017");
    }
}
