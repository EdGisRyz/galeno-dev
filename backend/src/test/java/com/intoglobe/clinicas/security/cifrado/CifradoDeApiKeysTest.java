package com.intoglobe.clinicas.security.cifrado;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Cifrado de las API keys de tenant (H4, ADR-017).
 *
 * <p>Fija el contrato del dato guardado y no solo el ida y vuelta: si el formato dejara de ser
 * autodescriptivo, o si un dato alterado se devolviera como basura, la prueba tiene que fallar. Por
 * eso se mira la forma {@code v1:<base64>}, el tamaño del cuerpo, que dos cifrados del mismo texto
 * difieran y que el texto cifrado no contenga el original.</p>
 *
 * <p>Los rechazos se comprueban por mensaje, no solo por tipo: un fallo cerrado que no dice qué
 * pasó obliga a leer el código a las tres de la mañana.</p>
 */
class CifradoDeApiKeysTest {

    private static final String TEXTO = "sk-vitalix-notif-8f3a9c1d";

    private final CifradoDeApiKeys cifrado = CifradoDeApiKeys.desdeTexto(LlaveMaestraDePrueba.VALOR);

    // ─────────────────────────────────────────
    // Ida y vuelta y forma del dato
    // ─────────────────────────────────────────

    @Test
    @DisplayName("Cifrar y descifrar devuelve el valor original")
    void idaYVueltaDevuelveElValorOriginal() {
        String guardado = cifrado.cifrar(TEXTO);

        assertThat(cifrado.descifrar(guardado)).isEqualTo(TEXTO);
    }

    @Test
    @DisplayName("El dato guardado es autodescriptivo: v1:<base64 de iv||texto cifrado||tag>")
    void elDatoGuardadoLlevaVersionIviYTag() {
        String guardado = cifrado.cifrar(TEXTO);

        assertThat(guardado).startsWith("v1:");
        byte[] cuerpo = Base64.getDecoder().decode(guardado.substring("v1:".length()));
        assertThat(cuerpo)
                .as("el cuerpo es iv de 12 bytes + texto cifrado + tag de 16 bytes")
                .hasSize(CifradoDeApiKeys.BYTES_MINIMOS_DE_CUERPO - 1 + TEXTO.getBytes(StandardCharsets.UTF_8).length);
        assertThat(guardado)
                .as("el texto cifrado no puede contener el original")
                .doesNotContain(TEXTO)
                .doesNotContain("vitalix");
    }

    @Test
    @DisplayName("Dos cifrados del mismo texto producen textos distintos (IV aleatorio) y los dos descifran")
    void dosCifradosDelMismoTextoDifierenYAmbosDescifran() {
        String primero = cifrado.cifrar(TEXTO);
        String segundo = cifrado.cifrar(TEXTO);

        assertThat(primero).isNotEqualTo(segundo);
        assertThat(ivDe(primero)).as("el IV es aleatorio por operación").isNotEqualTo(ivDe(segundo));
        assertThat(cifrado.descifrar(primero)).isEqualTo(TEXTO);
        assertThat(cifrado.descifrar(segundo)).isEqualTo(TEXTO);
    }

    @Test
    @DisplayName("Un texto vacío y un nulo se preservan sin cifrar")
    void nuloYVacioSePreservan() {
        assertThat(cifrado.cifrar(null)).isNull();
        assertThat(cifrado.cifrar("")).isEmpty();
        assertThat(cifrado.descifrar(null)).isNull();
        assertThat(cifrado.descifrar("")).isEmpty();
    }

    // ─────────────────────────────────────────
    // Fallos cerrados: llave equivocada, dato alterado, versión
    // ─────────────────────────────────────────

    @Test
    @DisplayName("Una llave maestra distinta no descifra y el mensaje lo dice")
    void unaLlaveDistintaNoDescifra() {
        String guardado = cifrado.cifrar(TEXTO);
        CifradoDeApiKeys otra = CifradoDeApiKeys.desdeTexto(LlaveMaestraDePrueba.OTRA);

        assertThatThrownBy(() -> otra.descifrar(guardado))
                .as("la llave equivocada no puede devolver algo que parezca un texto")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(CifradoDeApiKeys.MENSAJE_AUTENTICACION_FALLIDA)
                .hasMessageContaining("v1")
                .hasMessageNotContaining(TEXTO);
    }

    @Test
    @DisplayName("Alterar un byte del texto cifrado falla en vez de devolver basura")
    void unByteAlteradoDelTextoCifradoFalla() {
        byte[] cuerpo = cuerpoDe(cifrado.cifrar(TEXTO));
        cuerpo[CifradoDeApiKeys.BYTES_DE_IV] ^= 0x01;

        assertThatThrownBy(() -> cifrado.descifrar("v1:" + Base64.getEncoder().encodeToString(cuerpo)))
                .as("AES-GCM autentica; el byte alterado se detecta en el tag")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(CifradoDeApiKeys.MENSAJE_AUTENTICACION_FALLIDA);
    }

    @Test
    @DisplayName("Alterar un byte del tag falla en vez de devolver basura")
    void unByteAlteradoDelTagFalla() {
        byte[] cuerpo = cuerpoDe(cifrado.cifrar(TEXTO));
        cuerpo[cuerpo.length - 1] ^= 0x01;

        assertThatThrownBy(() -> cifrado.descifrar("v1:" + Base64.getEncoder().encodeToString(cuerpo)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(CifradoDeApiKeys.MENSAJE_AUTENTICACION_FALLIDA);
    }

    @Test
    @DisplayName("Una versión desconocida falla cerrado y el mensaje la nombra")
    void unaVersionDesconocidaFallaCerrado() {
        String cuerpo = Base64.getEncoder().encodeToString(cuerpoDe(cifrado.cifrar(TEXTO)));

        assertThatThrownBy(() -> cifrado.descifrar("v9:" + cuerpo))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(CifradoDeApiKeys.MENSAJE_VERSION_DESCONOCIDA)
                .hasMessageContaining("v9")
                .hasMessageContaining("v1");
    }

    @Test
    @DisplayName("Un valor sin prefijo de versión falla cerrado en vez de leerse como texto en claro")
    void unValorSinPrefijoFallaCerrado() {
        String cuerpo = Base64.getEncoder().encodeToString(cuerpoDe(cifrado.cifrar(TEXTO)));

        assertThatThrownBy(() -> cifrado.descifrar(TEXTO))
                .as("un texto en claro guardado sin versión es un dato ilegible, no un valor válido")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(CifradoDeApiKeys.MENSAJE_SIN_VERSION)
                .hasMessageContaining("v1:");
        assertThatThrownBy(() -> cifrado.descifrar(cuerpo))
                .as("un base64 pelado tampoco dice con qué llave se cifró")
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(CifradoDeApiKeys.MENSAJE_SIN_VERSION);
    }

    @Test
    @DisplayName("Un base64 corrupto falla cerrado y el mensaje lo dice")
    void unBase64CorruptoFallaCerrado() {
        assertThatThrownBy(() -> cifrado.descifrar("v1:esto-no-es-base64!!"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(CifradoDeApiKeys.MENSAJE_BASE64_INVALIDO);
    }

    @Test
    @DisplayName("Un cuerpo más corto que iv + tag + 1 byte falla cerrado")
    void unCuerpoDemasiadoCortoFallaCerrado() {
        assertThatThrownBy(() -> cifrado.descifrar("v1:" + Base64.getEncoder().encodeToString(new byte[12])))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(CifradoDeApiKeys.MENSAJE_CUERPO_INCOMPLETO)
                .hasMessageContaining(String.valueOf(CifradoDeApiKeys.BYTES_MINIMOS_DE_CUERPO));
    }

    @Test
    @DisplayName("Con dos versiones registradas, el dato se descifra con la llave que nombra su versión")
    void elDatoSeDescifraConLaLlaveDeSuVersion() {
        Map<String, byte[]> llaves = new LinkedHashMap<>();
        llaves.put("v1", LlaveMaestraDePrueba.bytes(LlaveMaestraDePrueba.VALOR));
        llaves.put("v2", LlaveMaestraDePrueba.bytes(LlaveMaestraDePrueba.OTRA));
        CifradoDeApiKeys conDosVersiones = CifradoDeApiKeys.conVersiones(llaves);

        assertThat(conDosVersiones.descifrar(cifrado.cifrar(TEXTO)))
                .as("el dato en v1 se descifra con la llave de v1 aunque exista una v2")
                .isEqualTo(TEXTO);
        assertThat(conDosVersiones.cifrar(TEXTO))
                .as("lo nuevo se cifra con la versión actual")
                .startsWith("v1:");
    }

    // ─────────────────────────────────────────
    // La llave maestra
    // ─────────────────────────────────────────

    @Test
    @DisplayName("La llave maestra se acepta solo si son 32 bytes en base64")
    void laLlaveMaestraSeValida() {
        assertThat(CifradoDeApiKeys.desdeTexto(LlaveMaestraDePrueba.VALOR)).isNotNull();
        assertThat(CifradoDeApiKeys.desdeTexto("  " + LlaveMaestraDePrueba.VALOR + "\n"))
                .as("los espacios de un pegado no cambian la llave")
                .isNotNull();

        for (String invalida : new String[] {
                null,
                "",
                "   ",
                "esto-no-es-base64",
                LlaveMaestraDePrueba.DE_QUINCE_BYTES,
                LlaveMaestraDePrueba.DE_DIEZ_Y_SEIS_BYTES }) {
            assertThatThrownBy(() -> CifradoDeApiKeys.desdeTexto(invalida))
                    .as("una llave ausente, vacía, mal codificada o de otro largo no puede cifrar nada")
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining(CifradoDeApiKeys.MENSAJE_LLAVE_INVALIDA)
                    .hasMessageContaining(CifradoDeApiKeys.PROPIEDAD)
                    .hasMessageContaining(CifradoDeApiKeys.VARIABLE_DE_ENTORNO)
                    .hasMessageContaining("openssl rand -base64 32")
                    .hasMessageContaining("ADR-017");
        }
    }

    @Test
    @DisplayName("El mensaje de largo dice cuántos bytes mide el valor configurado")
    void elMensajeDeLargoDiceCuantosBytesMide() {
        assertThatThrownBy(() -> CifradoDeApiKeys.desdeTexto(LlaveMaestraDePrueba.DE_DIEZ_Y_SEIS_BYTES))
                .hasMessageContaining("mide 16 bytes");
    }

    private static byte[] cuerpoDe(String guardado) {
        return Base64.getDecoder().decode(guardado.substring("v1:".length()));
    }

    private static byte[] ivDe(String guardado) {
        byte[] cuerpo = cuerpoDe(guardado);
        byte[] iv = new byte[CifradoDeApiKeys.BYTES_DE_IV];
        System.arraycopy(cuerpo, 0, iv, 0, iv.length);
        return iv;
    }
}
