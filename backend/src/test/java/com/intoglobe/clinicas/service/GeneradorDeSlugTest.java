package com.intoglobe.clinicas.service;

import java.util.Locale;
import java.util.regex.Pattern;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * El slug de una organización derivado de su nombre (S4).
 *
 * <p>Es la clave con la que el servicio de identidad identifica a la clínica, así que tiene que ser
 * un texto estable, en minúsculas y sin nada que una URL o un claim no admitan: sin acentos, sin
 * espacios y sin signos. Dos clínicas pueden llamarse igual, y por eso el generador también sabe
 * componer la variante con sufijo sin pasarse nunca de los 60 caracteres de la columna.</p>
 *
 * <p>Prueba unitaria pura: no hay base de datos ni Spring. La búsqueda de un slug libre —la que
 * consulta la tabla— vive en {@code OrganizacionService} y se ejercita en las pruebas de la API.</p>
 */
class GeneradorDeSlugTest {

    /**
     * Forma canónica de UUID: es la que {@code JwtAuthenticationFilter.tenantDe} interpreta como
     * identificador directo de organización, sin consultar la tabla. Un slug con esta forma sería
     * indistinguible del tenant y por eso el generador no puede emitirla.
     */
    private static final Pattern FORMA_DE_UUID = Pattern.compile(
            "^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$");

    private static final String NOMBRE_CON_FORMA_DE_UUID = "3f1c2b7a-8d4e-4a9b-9c1f-2e6d5a7b8c90";

    @Test
    @DisplayName("deriva un slug en minúsculas, sin acentos ni espacios")
    void derivaMinusculasSinAcentosNiEspacios() {
        assertThat(GeneradorDeSlug.aPartirDe("Clínica San Rafael")).isEqualTo("clinica-san-rafael");
        assertThat(GeneradorDeSlug.aPartirDe("CONSULTORIO MÉDICO ÁNGEL")).isEqualTo("consultorio-medico-angel");
    }

    @Test
    @DisplayName("admite dígitos y colapsa los separadores en un solo guion")
    void admiteDigitosYColapsaSeparadores() {
        assertThat(GeneradorDeSlug.aPartirDe("  Clínica   2  "))
                .as("los espacios de los extremos y los repetidos no llegan al slug")
                .isEqualTo("clinica-2");
        assertThat(GeneradorDeSlug.aPartirDe("Clínica del Valle - Sede 3"))
                .isEqualTo("clinica-del-valle-sede-3");
        assertThat(GeneradorDeSlug.aPartirDe("A.B.C."))
                .as("los puntos y el guion final no quedan pegados al slug")
                .isEqualTo("a-b-c");
    }

    @Test
    @DisplayName("cae en un slug utilizable cuando el nombre no aporta letras latinas")
    void caeEnUnSlugUtilizableCuandoNoHayLetrasLatinas() {
        assertThat(GeneradorDeSlug.aPartirDe("日本語")).isEqualTo("clinica");
        assertThat(GeneradorDeSlug.aPartirDe("---")).isEqualTo("clinica");
        assertThat(GeneradorDeSlug.aPartirDe(null)).isEqualTo("clinica");
    }

    @Test
    @DisplayName("nunca supera los 60 caracteres de la columna")
    void nuncaSuperaLaLongitudDeLaColumna() {
        String largo = "Clínica ".repeat(30);

        String slug = GeneradorDeSlug.aPartirDe(largo);

        assertThat(slug).hasSize(GeneradorDeSlug.LONGITUD_MAXIMA);
        assertThat(slug).doesNotEndWith("-");
    }

    @Test
    @DisplayName("un nombre con forma de UUID no produce un slug con forma de UUID")
    void unNombreConFormaDeUuidNoProduceUnSlugConFormaDeUuid() {
        String slug = GeneradorDeSlug.aPartirDe(NOMBRE_CON_FORMA_DE_UUID);

        assertThat(slug)
                .as("un slug con forma de UUID se leería como el id de la organización y el nombre de "
                        + "la clínica quedaría inalcanzable por su slug")
                .doesNotMatch(FORMA_DE_UUID);
        assertThat(slug)
                .as("el sufijo es determinista: el mismo nombre produce siempre el mismo slug")
                .isEqualTo(NOMBRE_CON_FORMA_DE_UUID + "-clinica");
        assertThat(GeneradorDeSlug.aPartirDe(NOMBRE_CON_FORMA_DE_UUID))
                .as("componerlo dos veces no cambia el resultado")
                .isEqualTo(slug);
        assertThat(GeneradorDeSlug.aPartirDe(NOMBRE_CON_FORMA_DE_UUID.toUpperCase(Locale.ROOT)))
                .as("en mayúsculas el nombre normaliza al mismo texto, así que recibe el mismo sufijo")
                .isEqualTo(slug);
        assertThat(slug).hasSizeLessThanOrEqualTo(GeneradorDeSlug.LONGITUD_MAXIMA);
    }

    @Test
    @DisplayName("un slug normal no cambia: la regla solo actúa sobre la forma exacta de UUID")
    void unSlugNormalNoCambia() {
        assertThat(GeneradorDeSlug.aPartirDe("Clínica San Rafael")).isEqualTo("clinica-san-rafael");
        assertThat(GeneradorDeSlug.aPartirDe("Clínica " + NOMBRE_CON_FORMA_DE_UUID))
                .as("un texto que contiene un UUID pero no es solo eso se queda como estaba")
                .isEqualTo("clinica-" + NOMBRE_CON_FORMA_DE_UUID);
        assertThat(GeneradorDeSlug.aPartirDe("Clínica 3f1c2b7a"))
                .as("los dígitos y guiones de un nombre corriente siguen su camino")
                .isEqualTo("clinica-3f1c2b7a");
    }

    @Test
    @DisplayName("el sufijo distingue dos clínicas con el mismo nombre sin romper el máximo")
    void elSufijoDistingueSinRomperElMaximo() {
        assertThat(GeneradorDeSlug.conSufijo("clinica-san-rafael", 2)).isEqualTo("clinica-san-rafael-2");
        assertThat(GeneradorDeSlug.conSufijo("clinica-san-rafael", 12)).isEqualTo("clinica-san-rafael-12");

        String baseLarga = "c".repeat(GeneradorDeSlug.LONGITUD_MAXIMA);
        String conSufijo = GeneradorDeSlug.conSufijo(baseLarga, 2);

        assertThat(conSufijo).hasSize(GeneradorDeSlug.LONGITUD_MAXIMA);
        assertThat(conSufijo).endsWith("-2");
        assertThat(conSufijo).doesNotContain("--");
    }
}
