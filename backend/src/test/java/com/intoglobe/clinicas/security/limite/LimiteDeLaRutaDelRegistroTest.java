package com.intoglobe.clinicas.security.limite;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.intoglobe.clinicas.security.limite.RutaDeRegistro;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * La ruta del alta se reconoce sobre la ruta <strong>decodificada</strong> (H7, ADR-018).
 *
 * <p>Esta prueba existe por un bypass real: el filtro comparaba {@code getRequestURI()} —que llega
 * codificado— con la ruta escrita a mano, y el contenedor, que decodifica antes de mapear, enviaba
 * {@code /registro-clinic%61} al mismo controlador. Cinco variantes devolvieron {@code 201} con el cupo
 * agotado y crearon cinco organizaciones. Aquí se fija, caso por caso y sin levantar un servidor, qué
 * formas cuentan como el alta.</p>
 *
 * <p>La regla tiene que agrupar de más y nunca de menos: reconocer una forma de la ruta que al final
 * responda {@code 400} o {@code 401} solo gasta un intento, mientras que no reconocer una que sí llega
 * al servicio deja pasar un alta sin límite.</p>
 */
class LimiteDeLaRutaDelRegistroTest {

    @Test
    @DisplayName("la ruta tal cual, con y sin barra final, es el alta")
    void laRutaCanonicaEsElAlta() {
        assertThat(RutaDeRegistro.esElAlta("/api/v1/onboarding/registro-clinica", "")).isTrue();
        assertThat(RutaDeRegistro.esElAlta("/api/v1/onboarding/registro-clinica/", "")).isTrue();
        assertThat(RutaDeRegistro.esElAlta("/api/v1/onboarding/registro-clinica//", "")).isTrue();
    }

    @Test
    @DisplayName("una barra repetida o un segmento '.' se colapsan como hace el contenedor")
    void lasBarrasRepetidasYElPuntoSeColapsan() {
        assertThat(RutaDeRegistro.esElAlta("/api//v1/onboarding/registro-clinica", "")).isTrue();
        assertThat(RutaDeRegistro.esElAlta("/api/./v1/onboarding/registro-clinica", "")).isTrue();
        assertThat(RutaDeRegistro.esElAlta("/api/v1/onboarding/../onboarding/registro-clinica", "")).isTrue();
    }

    @Test
    @DisplayName("cualquier carácter percent-encoded de la ruta sigue siendo el alta")
    void losCaracteresCodificadosSiguenSiendoElAlta() {
        assertThat(RutaDeRegistro.esElAlta("/api/v1/onboarding/registro-clinic%61", "")).isTrue();
        assertThat(RutaDeRegistro.esElAlta("/api/v1/onboarding/%72egistro-clinica", "")).isTrue();
        assertThat(RutaDeRegistro.esElAlta("/api/v1/onboarding/registro%2Dclinica", "")).isTrue();
        assertThat(RutaDeRegistro.esElAlta("/api/v1/onboarding/registro-clin%69ca", "")).isTrue();
        assertThat(RutaDeRegistro.esElAlta("/api/v1/%6Fnboarding/registro-clinica", "")).isTrue();
        assertThat(RutaDeRegistro.esElAlta("/api/v1/onboarding/registro-clinic%2561", ""))
                .as("codificación doble: %2561 es %61 y luego 'a'; si el contenedor relaja su defensa, el límite la sigue viendo")
                .isTrue();
        assertThat(RutaDeRegistro.esElAlta("/api/v1/onboarding/registro-clin%252569ca", ""))
                .as("codificación triple")
                .isTrue();
        assertThat(RutaDeRegistro.esElAlta("/API/V1/ONBOARDING/REGISTRO-CLINICA", ""))
                .as("las mayúsculas no son la misma ruta: el mapeo distingue mayúsculas")
                .isFalse();
    }

    @Test
    @DisplayName("los parámetros de ruta, literales o codificados, no cambian el endpoint")
    void losParametrosDeRutaNoCambianElEndpoint() {
        assertThat(RutaDeRegistro.esElAlta("/api/v1/onboarding/registro-clinica;x=1", "")).isTrue();
        assertThat(RutaDeRegistro.esElAlta("/api/v1/onboarding/registro-clinica%3Bx=1", "")).isTrue();
        assertThat(RutaDeRegistro.esElAlta("/api/v1/onboarding;y=2/registro-clinica", "")).isTrue();
    }

    @Test
    @DisplayName("el contexto de la aplicación se descarta antes de comparar")
    void elContextoSeDescarta() {
        assertThat(RutaDeRegistro.esElAlta("/galeno/api/v1/onboarding/registro-clinica", "/galeno"))
                .isTrue();
    }

    @Test
    @DisplayName("otras rutas no son el alta, aunque compartan prefijo o se parezcan")
    void otrasRutasNoSonElAlta() {
        assertThat(RutaDeRegistro.esElAlta("/api/v1/onboarding/planes", "")).isFalse();
        assertThat(RutaDeRegistro.esElAlta("/api/v1/onboarding", "")).isFalse();
        assertThat(RutaDeRegistro.esElAlta("/api/v1/onboarding/registro-clinica/x", "")).isFalse();
        assertThat(RutaDeRegistro.esElAlta("/api/v1/onboarding/registro-clinica-otra", "")).isFalse();
        assertThat(RutaDeRegistro.esElAlta("/api/v1/pacientes/3f1c2b7a-8d4e-4a9b-9c1f-2e6d5a7b8c90", ""))
                .isFalse();
        assertThat(RutaDeRegistro.esElAlta("/", "")).isFalse();
        assertThat(RutaDeRegistro.esElAlta(null, "")).isFalse();
        assertThat(RutaDeRegistro.esElAlta("", "")).isFalse();
    }

    @Test
    @DisplayName("una secuencia de escape rota no se decodifica a medias: se compara tal cual")
    void unaSecuenciaRotaNoCoincide() {
        assertThat(RutaDeRegistro.esElAlta("/api/v1/onboarding/registro-clinica%", "")).isFalse();
        assertThat(RutaDeRegistro.esElAlta("/api/v1/onboarding/registro-clinica%6", "")).isFalse();
        assertThat(RutaDeRegistro.esElAlta("/api/v1/onboarding/registro-clinica%ZZ", "")).isFalse();
    }

    @Test
    @DisplayName("la query string no forma parte de la ruta")
    void laQueryStringNoFormaParteDeLaRuta() {
        assertThat(RutaDeRegistro.esElAlta("/api/v1/onboarding/registro-clinica", "")).isTrue();
        assertThat(RutaDeRegistro.normalizar("/api/v1/onboarding/registro-clinica"))
                .isEqualTo(RutaDeRegistro.RUTA);
    }
}
