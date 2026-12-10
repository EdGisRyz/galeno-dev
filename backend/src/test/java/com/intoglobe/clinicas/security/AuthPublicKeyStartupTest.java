package com.intoglobe.clinicas.security;

import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.Signature;
import java.util.Base64;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ConfigurableApplicationContext;

import com.intoglobe.clinicas.BackendApplication;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifica el arranque fail-fast de la clave pública: el contexto no puede levantarse
 * sin una clave pública RSA válida, en PEM o en Base64 DER (SPKI).
 *
 * <p>Se usa un contexto mínimo ({@link ApplicationContextRunner}) para probar las
 * variantes de valor inválido sin pagar un arranque completo. Además hay dos pruebas que
 * arrancan la aplicación real (sin servidor web, puerto efímero) con el perfil
 * {@code test} activo: una comprueba que la clave en blanco sigue abortando el arranque
 * aunque el perfil {@code test} esté activo, y la otra que el valor no secreto de
 * {@code application-test.properties} prevalece sobre el placeholder
 * {@code ${AUTH_PUBLIC_KEY}} de {@code application.properties} y deja arrancar.</p>
 *
 * <p><strong>Las dos formas del contrato (H14).</strong> La plataforma entrega la clave en PEM,
 * mientras que el formato que ya estaba documentado era el Base64 DER en una línea. Aquí se fija que
 * el backend acepta las dos <em>y produce la misma clave utilizable</em>: no basta con que el PEM no
 * falle, tiene que verificar la misma firma. También se fija que una clave privada se rechaza con un
 * mensaje propio: pegarla por error es el accidente probable —el archivo que se genera primero es el
 * privado— y el error debe decir qué pasó, no «formato inválido».</p>
 */
class AuthPublicKeyStartupTest {

    private static final String MENSAJE_BASE64_DER_SPKI = "Base64 DER (SPKI)";

    private static final String CABECERA_PUBLICA = "-----BEGIN PUBLIC KEY-----";
    private static final String PIE_PUBLICA = "-----END PUBLIC KEY-----";

    private final ApplicationContextRunner contexto = new ApplicationContextRunner()
            .withUserConfiguration(AuthKeyStartupConfig.class);

    @Test
    @DisplayName("Sin la propiedad auth.public.key el contexto falla al arrancar")
    void sinPropiedadElContextoNoArranca() {
        contexto.run(aplicacion -> esperarArranqueFallido(aplicacion));
    }

    @Test
    @DisplayName("Con auth.public.key en blanco el contexto falla al arrancar")
    void conPropiedadEnBlancoElContextoNoArranca() {
        contexto.withPropertyValues("auth.public.key=   ")
                .run(aplicacion -> esperarArranqueFallido(aplicacion));
    }

    @Test
    @DisplayName("Con un valor que no es Base64 el contexto falla al arrancar")
    void conValorQueNoEsBase64ElContextoNoArranca() {
        contexto.withPropertyValues("auth.public.key=esto-no-es-base64-der")
                .run(aplicacion -> esperarArranqueFallido(aplicacion));
    }

    @Test
    @DisplayName("Con la clave pública de otro algoritmo el contexto falla al arrancar")
    void conClaveQueNoEsRsaElContextoNoArranca() {
        contexto.withPropertyValues("auth.public.key=" + clavePublicaEcEnBase64())
                .run(aplicacion -> esperarArranqueFallido(aplicacion));
    }

    @Test
    @DisplayName("Con una clave pública RSA válida el contexto arranca")
    void conClaveRsaValidaElContextoArranca() {
        contexto.withPropertyValues("auth.public.key=" + ClaveRsaDePrueba.CLAVE_PUBLICA_BASE64)
                .run(aplicacion -> assertThat(aplicacion).hasNotFailed());
    }

    // ─────────────────────────────────────────
    // H14 · las dos formas de la clave pública
    // ─────────────────────────────────────────

    @Test
    @DisplayName("H14: un PEM con saltos de línea reales se acepta y produce la misma clave que el Base64 DER")
    void pemConSaltosRealesProduceLaMismaClaveQueElBase64Der() {
        var desdePem = AuthPublicKey.desdeBase64(pemConSaltosReales());
        var desdeBase64 = AuthPublicKey.desdeBase64(ClaveRsaDePrueba.CLAVE_PUBLICA_BASE64);

        assertThat(desdePem.getModulus()).as("el módulo es el mismo").isEqualTo(desdeBase64.getModulus());
        assertThat(desdePem.getPublicExponent()).isEqualTo(desdeBase64.getPublicExponent());
    }

    @Test
    @DisplayName("H14: un PEM con los saltos escapados como \\n se acepta igual")
    void pemConSaltosEscapadosSeAcepta() {
        String escapado = pemConSaltosReales().replace("\n", "\\n");

        var desdeEscapado = AuthPublicKey.desdeBase64(escapado);

        assertThat(desdeEscapado.getModulus())
                .as("es la forma en que el PEM llega por chat o por una variable de entorno")
                .isEqualTo(AuthPublicKey.desdeBase64(ClaveRsaDePrueba.CLAVE_PUBLICA_BASE64).getModulus());
    }

    @Test
    @DisplayName("H14: un PEM con espacios e indentación se acepta igual")
    void pemConEspaciosEIndentacionSeAcepta() {
        String indentado = CABECERA_PUBLICA + "\n"
                + Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII))
                        .encodeToString(ClaveRsaDePrueba.PAR.getPublic().getEncoded())
                        .replace("\n", "\n    ")
                + "\n" + PIE_PUBLICA;

        assertThat(AuthPublicKey.desdeBase64("\n\t  " + indentado + "  \n").getModulus())
                .as("el texto pegado arrastra indentación y espacios de los extremos")
                .isEqualTo(AuthPublicKey.desdeBase64(ClaveRsaDePrueba.CLAVE_PUBLICA_BASE64).getModulus());
    }

    @Test
    @DisplayName("H14: el Base64 DER en una línea se sigue aceptando")
    void base64DerEnUnaLineaSeSigueAceptando() {
        assertThat(AuthPublicKey.desdeBase64(ClaveRsaDePrueba.CLAVE_PUBLICA_BASE64).getModulus().bitLength())
                .isEqualTo(2048);
    }

    @Test
    @DisplayName("H14: las dos formas producen una clave que verifica la misma firma")
    void lasDosFormasVerificanLaMismaFirma() throws Exception {
        byte[] mensaje = "token de prueba".getBytes(StandardCharsets.UTF_8);
        Signature firmante = Signature.getInstance("SHA256withRSA");
        firmante.initSign(ClaveRsaDePrueba.PAR.getPrivate());
        firmante.update(mensaje);
        byte[] firma = firmante.sign();

        assertThat(verifica(AuthPublicKey.desdeBase64(pemConSaltosReales()), mensaje, firma))
                .as("la clave derivada del PEM sirve para lo único que se pide: verificar firmas")
                .isTrue();
        assertThat(verifica(AuthPublicKey.desdeBase64(ClaveRsaDePrueba.CLAVE_PUBLICA_BASE64), mensaje, firma))
                .as("y la derivada del Base64 DER verifica exactamente la misma")
                .isTrue();
    }

    @Test
    @DisplayName("H14: el contexto arranca con la clave en PEM")
    void elContextoArrancaConLaClaveEnPem() {
        contexto.withPropertyValues("auth.public.key=" + pemConSaltosReales())
                .run(aplicacion -> assertThat(aplicacion).hasNotFailed());
    }

    @Test
    @DisplayName("H14: una clave privada PEM se rechaza con un mensaje propio")
    void unaClavePrivadaPemSeRechazaConSuPropioMensaje() {
        assertThatThrownBy(() -> AuthPublicKey.desdeBase64(pemPrivado("PRIVATE KEY")))
                .as("el archivo que se genera primero es el privado: pegarlo es el error probable")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("privada")
                .hasMessageContaining("AUTH_PUBLIC_KEY");
        assertThatThrownBy(() -> AuthPublicKey.desdeBase64(pemPrivado("RSA PRIVATE KEY")))
                .as("el PKCS#1 clásico se rechaza igual")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("privada");
    }

    @Test
    @DisplayName("H14: el contexto no arranca con una clave privada PEM configurada")
    void elContextoNoArrancaConUnaClavePrivadaPem() {
        contexto.withPropertyValues("auth.public.key=" + pemPrivado("PRIVATE KEY"))
                .run(aplicacion -> {
                    assertThat(aplicacion).hasFailed();
                    assertThat(aplicacion).getFailure()
                            .hasStackTraceContaining(IllegalStateException.class.getName())
                            .hasStackTraceContaining("privada");
                });
    }

    @Test
    @DisplayName("H14: un texto que no es ninguna de las dos formas se rechaza con el mensaje de ambas")
    void basuraSeRechazaConElMensajeDeLasDosFormas() {
        assertThatThrownBy(() -> AuthPublicKey.desdeBase64("esto-no-es-base64-der"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("AUTH_PUBLIC_KEY")
                .hasMessageContaining(MENSAJE_BASE64_DER_SPKI)
                .hasMessageContaining("PEM");
        assertThatThrownBy(() -> AuthPublicKey.desdeBase64(CABECERA_PUBLICA + "\nno-es-base64\n" + PIE_PUBLICA))
                .as("una cabecera PEM no convierte en válido el cuerpo")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(MENSAJE_BASE64_DER_SPKI);
        assertThatThrownBy(() -> AuthPublicKey.desdeBase64(CABECERA_PUBLICA + "\n"
                + Base64.getEncoder().encodeToString(ClaveRsaDePrueba.PAR.getPublic().getEncoded())))
                .as("un PEM sin su línea de cierre está truncado y no se adivina")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(MENSAJE_BASE64_DER_SPKI);
    }

    /**
     * Compone un PEM con saltos de línea reales a partir de la clave pública de prueba.
     *
     * @return el PEM completo, con el cuerpo partido en líneas de 64 caracteres
     */
    private static String pemConSaltosReales() {
        String cuerpo = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII))
                .encodeToString(ClaveRsaDePrueba.PAR.getPublic().getEncoded());
        return CABECERA_PUBLICA + "\n" + cuerpo + "\n" + PIE_PUBLICA;
    }

    /**
     * Compone un PEM con la clave <em>privada</em> de prueba, que el backend nunca debe aceptar.
     *
     * @param tipo texto que sigue a {@code BEGIN}: {@code PRIVATE KEY} o {@code RSA PRIVATE KEY}
     * @return el PEM completo
     */
    private static String pemPrivado(String tipo) {
        String cuerpo = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII))
                .encodeToString(ClaveRsaDePrueba.PAR.getPrivate().getEncoded());
        return "-----BEGIN " + tipo + "-----\n" + cuerpo + "\n-----END " + tipo + "-----";
    }

    private static boolean verifica(java.security.PublicKey clave, byte[] mensaje, byte[] firma) throws Exception {
        Signature verificador = Signature.getInstance("SHA256withRSA");
        verificador.initVerify(clave);
        verificador.update(mensaje);
        return verificador.verify(firma);
    }

    @Test
    @DisplayName("Con el perfil test activo y auth.public.key en blanco la aplicación real NO arranca")
    void conPerfilTestYClaveEnBlancoElArranqueFalla() {
        assertThatThrownBy(() -> arrancarAplicacion("--auth.public.key="))
                .as("el perfil test no puede desactivar el fail-fast de la clave pública")
                .hasStackTraceContaining(IllegalStateException.class.getName())
                .hasStackTraceContaining("auth.public.key")
                .hasStackTraceContaining("AUTH_PUBLIC_KEY")
                .hasStackTraceContaining(MENSAJE_BASE64_DER_SPKI);
    }

    @Test
    @DisplayName("Con el perfil test activo la clave de application-test.properties prevalece y la aplicación arranca")
    void conPerfilTestLaClaveDelPerfilPrevaleceYElContextoArranca() {
        try (ConfigurableApplicationContext aplicacion = arrancarAplicacion()) {
            assertThat(AuthPublicKey.desdeEntorno(aplicacion.getEnvironment()).getModulus().bitLength())
                    .as("la clave pública del perfil test es una RSA 2048 utilizable")
                    .isEqualTo(2048);
        }
    }

    /**
     * Arranca la aplicación real con el perfil {@code test}.
     *
     * <p>El puerto es efímero para no chocar con nada y, en el caso que falla, el servidor
     * web se cierra cuando el contexto aborta. Los argumentos se pasan por línea de
     * comandos, que es la fuente de mayor precedencia: así {@code --auth.public.key=}
     * gana sobre {@code application-test.properties}, que es exactamente el bypass que se
     * quiere descartar.</p>
     *
     * @param argumentos argumentos de línea de comandos adicionales
     * @return el contexto ya arrancado (el llamador lo cierra)
     */
    private static ConfigurableApplicationContext arrancarAplicacion(String... argumentos) {
        String[] todos = new String[argumentos.length + 1];
        todos[0] = "--server.port=0";
        System.arraycopy(argumentos, 0, todos, 1, argumentos.length);
        return new SpringApplicationBuilder(BackendApplication.class)
                .profiles("test")
                .run(todos);
    }

    private static void esperarArranqueFallido(AssertableApplicationContext aplicacion) {
        assertThat(aplicacion).hasFailed();
        assertThat(aplicacion).getFailure()
                .hasStackTraceContaining(IllegalStateException.class.getName())
                .hasStackTraceContaining("AUTH_PUBLIC_KEY")
                .hasStackTraceContaining("auth.public.key")
                .hasStackTraceContaining(MENSAJE_BASE64_DER_SPKI);
    }

    private static String clavePublicaEcEnBase64() {
        try {
            KeyPairGenerator generador = KeyPairGenerator.getInstance("EC");
            generador.initialize(256);
            return Base64.getEncoder().encodeToString(generador.generateKeyPair().getPublic().getEncoded());
        } catch (NoSuchAlgorithmException excepcion) {
            throw new IllegalStateException("La JVM de pruebas no soporta EC", excepcion);
        }
    }
}
