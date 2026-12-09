package com.intoglobe.clinicas.security;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PublicKey;
import java.security.Signature;
import java.util.Base64;
import java.util.Date;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import io.jsonwebtoken.Jwts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Límites del parser de la clave pública (H14): PEM, Base64 DER, rechazos y arranque cerrado. */
class AuthPublicKeyPemLimitesTest {

    static final KeyPair PAR;
    static {
        try {
            KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
            g.initialize(2048);
            PAR = g.generateKeyPair();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static String b64(byte[] der) { return Base64.getEncoder().encodeToString(der); }

    static String cuerpoPem(byte[] der) {
        String b = b64(der);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < b.length(); i += 64) sb.append(b, i, Math.min(b.length(), i + 64)).append('\n');
        return sb.toString();
    }

    static String pem(String etiqueta, byte[] der) {
        return "-----BEGIN " + etiqueta + "-----\n" + cuerpoPem(der) + "-----END " + etiqueta + "-----\n";
    }

    static String pemPublica() { return pem("PUBLIC KEY", PAR.getPublic().getEncoded()); }

    static void traza(String caso, String resultado) { System.out.println("H14|" + caso + "|" + resultado); }

    static String mensajeDe(Runnable r) {
        try { r.run(); return "SIN-EXCEPCION"; }
        catch (IllegalStateException e) { return "IllegalStateException: " + e.getMessage(); }
    }

    @Test
    @DisplayName("PROBE: las cuatro formas válidas producen la MISMA clave y verifican un RS256 real")
    void formasValidas() throws Exception {
        String base64 = b64(PAR.getPublic().getEncoded());
        String[] formas = {
                pemPublica(),
                pemPublica().replace("\n", "\\n"),
                "  \n\t" + pemPublica().replace("\n", "\n    ") + "  \n\t",
                base64,
                base64.replaceAll("(.{40})", "$1\n"),
                "-----BEGIN PUBLIC KEY-----\r\n" + cuerpoPem(PAR.getPublic().getEncoded()).replace("\n", "\r\n")
                        + "-----END PUBLIC KEY-----\r\n",
        };
        var referencia = AuthPublicKey.desdeBase64(base64);
        for (int i = 0; i < formas.length; i++) {
            var k = AuthPublicKey.desdeBase64(formas[i]);
            assertThat(k.getModulus()).as("forma " + i).isEqualTo(referencia.getModulus());
            traza("forma-" + i, "OK misma clave");
        }
        // JWT RS256 real, verificado por la misma ruta que producción (jjwt verifyWith)
        String jwt = Jwts.builder().subject("9f0d2c4a-1b2e-4c7d-9a11-5b7f3e2d1a01")
                .claim("tenantId", "3f1c2b7a-8d4e-4a9b-9c1f-2e6d5a7b8c90")
                .issuedAt(new Date()).expiration(new Date(System.currentTimeMillis() + 60000))
                .signWith(PAR.getPrivate(), Jwts.SIG.RS256).compact();
        for (int i : new int[]{0, 1, 2, 4}) {
            var claims = Jwts.parser().verifyWith(AuthPublicKey.desdeBase64(formas[i])).build()
                    .parseSignedClaims(jwt).getPayload();
            traza("jwt-rs256-forma-" + i, "subject=" + claims.getSubject());
        }
        // firma cruda SHA256withRSA == RS256
        byte[] msg = "x".getBytes(StandardCharsets.UTF_8);
        Signature s = Signature.getInstance("SHA256withRSA");
        s.initSign(PAR.getPrivate()); s.update(msg); byte[] sig = s.sign();
        Signature v = Signature.getInstance("SHA256withRSA");
        v.initVerify(AuthPublicKey.desdeBase64(pemPublica())); v.update(msg);
        assertThat(v.verify(sig)).as("la clave derivada verifica la firma").isTrue();
        traza("firma-cruda-RS256", "verifica=true");
        // firma de otro par NO debe verificar
        KeyPairGenerator g2 = KeyPairGenerator.getInstance("RSA"); g2.initialize(2048);
        KeyPair otro = g2.generateKeyPair();
        Signature v2 = Signature.getInstance("SHA256withRSA");
        v2.initVerify(AuthPublicKey.desdeBase64(otro.getPublic().getEncoded() == null ? "" : b64(otro.getPublic().getEncoded())));
        v2.update(msg);
        assertThat(v2.verify(sig)).as("otro par no valida la firma").isFalse();
        traza("firma-de-otro-par", "verifica=false");
    }

    @Test
    @DisplayName("PROBE: casos límite de rechazo, uno por uno")
    void rechazos() throws Exception {
        String base64Publica = b64(PAR.getPublic().getEncoded());
        String privadaPkcs8 = pem("PRIVATE KEY", PAR.getPrivate().getEncoded());
        String[] casos = {
                "null", "   \n\t  ", "-----BEGIN PUBLIC KEY-----\n-----END PUBLIC KEY-----",
                "no-es-una-clave", "-----BEGIN PRIVATE KEY-----\nAAAA\n-----END PRIVATE KEY-----",
                "-----BEGIN RSA PRIVATE KEY-----\nAAAA\n-----END RSA PRIVATE KEY-----",
                "-----BEGIN PUBLIC KEY-----\n!!!no&es*base64!!!\n-----END PUBLIC KEY-----",
                "-----BEGIN PUBLIC KEY-----\n" + cuerpoPem(PAR.getPublic().getEncoded()),
                "-----BEGIN PUBLIC KEY-----\n" + cuerpoPem(PAR.getPrivate().getEncoded()) + "-----END PUBLIC KEY-----\n",
                "-----BEGIN CERTIFICATE-----\nAAAA\n-----END CERTIFICATE-----",
                b64("no-der".getBytes(StandardCharsets.UTF_8)),
                base64Publica.substring(0, base64Publica.length() - 8),
                privadaPkcs8,
                privadaPkcs8.replace("\n", "\\n"),
        };
        for (int i = 0; i < casos.length; i++) {
            String valor = casos[i];
            String m = mensajeDe(() -> AuthPublicKey.desdeBase64(valor));
            traza("rechazo-" + i + " [" + (valor == null ? "null" : valor.substring(0, Math.min(28, valor.length())).replace("\n", "\\n")) + "]", m);
            assertThat(m).as("caso " + i).startsWith("IllegalStateException");
        }
        // clave de otro algoritmo: EC publica
        KeyPairGenerator ec = KeyPairGenerator.getInstance("EC");
        ec.initialize(256);
        PublicKey ecPub = ec.generateKeyPair().getPublic();
        String mEc = mensajeDe(() -> AuthPublicKey.desdeBase64(pem("PUBLIC KEY", ecPub.getEncoded())));
        traza("rechazo-EC-pem", mEc);
        String mEcB64 = mensajeDe(() -> AuthPublicKey.desdeBase64(b64(ecPub.getEncoded())));
        traza("rechazo-EC-base64", mEcB64);
        KeyPairGenerator ed = KeyPairGenerator.getInstance("Ed25519");
        String mEd = mensajeDe(() -> AuthPublicKey.desdeBase64(b64(ed.generateKeyPair().getPublic().getEncoded())));
        traza("rechazo-Ed25519-base64", mEd);
        // mensajes exactos
        assertThat(mensajeDe(() -> AuthPublicKey.desdeBase64(""))).isEqualTo(
                "IllegalStateException: " + AuthPublicKey.MENSAJE_CLAVE_INVALIDA);
        assertThat(mensajeDe(() -> AuthPublicKey.desdeBase64(privadaPkcs8))).isEqualTo(
                "IllegalStateException: " + AuthPublicKey.MENSAJE_CLAVE_PRIVADA);
        traza("mensaje-vacio", "== MENSAJE_CLAVE_INVALIDA");
        traza("mensaje-privada", "== MENSAJE_CLAVE_PRIVADA");
    }

    @Test
    @DisplayName("PROBE: el arranque sigue fallando cerrado con clave privada, PEM truncado y basura")
    void arranqueFallandoCerrado() {
        var contexto = new ApplicationContextRunner().withUserConfiguration(AuthKeyStartupConfig.class);
        String[] malos = {"", "   ", "basura",
                "-----BEGIN PRIVATE KEY-----\nAAAA\n-----END PRIVATE KEY-----",
                "-----BEGIN PUBLIC KEY-----\n" + cuerpoPem(PAR.getPublic().getEncoded())};
        for (String malo : malos) {
            contexto.withPropertyValues("auth.public.key=" + malo).run(app -> {
                assertThat(app).as("valor invalido debe abortar: " + malo).hasFailed();
                traza("arranque-falla", app.getStartupFailure().getMessage());
            });
        }
        contexto.withPropertyValues("auth.public.key=" + pemPublica().replace("\n", "\\n"))
                .run(app -> {
                    assertThat(app).hasNotFailed();
                    traza("arranque-PEM-ok", "no falla");
                });
    }

    @Test
    @DisplayName("PROBE: path traversal del cuerpo PEM (footer duplicado / texto tras el PIE)")
    void casosRaros() {
        String b = b64(PAR.getPublic().getEncoded());
        String conPrefijo = "ignorar esto\n-----BEGIN PUBLIC KEY-----\n" + b + "\n-----END PUBLIC KEY-----\ntrailing";
        traza("prefijo+trailing", mensajeDe(() -> AuthPublicKey.desdeBase64(conPrefijo)));
        String dosBloques = pemPublica() + pemPublica();
        traza("dos-bloques", mensajeDe(() -> AuthPublicKey.desdeBase64(dosBloques)));
        // PEM de clave privada + publica dentro del cuerpo (no debe colarse)
        String mezcla = "-----BEGIN PUBLIC KEY-----\n" + cuerpoPem(PAR.getPrivate().getEncoded())
                + "-----END PUBLIC KEY-----\n";
        traza("cuerpo-PKCS8-en-PEM-publica", mensajeDe(() -> AuthPublicKey.desdeBase64(mezcla)));
        // Base64 DER con un caracter de mas al principio
        traza("b64-con-prefijo-letra", mensajeDe(() -> AuthPublicKey.desdeBase64("A" + b)));
    }
}
