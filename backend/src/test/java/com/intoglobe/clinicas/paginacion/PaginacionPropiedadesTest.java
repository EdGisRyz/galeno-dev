package com.intoglobe.clinicas.paginacion;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Pruebas de {@link PropiedadesDePaginacion}: los dos valores versionados de la paginación.
 *
 * <p>Siguen la regla de la casa para la configuración (R-SEG-09, ADR-018): un valor presente y en
 * blanco, que no sea un entero positivo o que deje el máximo por debajo del tamaño por omisión
 * detiene el arranque nombrando la propiedad. La propiedad ausente sí toma su valor por omisión,
 * que es el caso de un perfil que no la declara.</p>
 */
class PaginacionPropiedadesTest {

    private static final String TAMANO_POR_OMISION = "app.paginacion.tamano-por-omision";
    private static final String TAMANO_MAXIMO = "app.paginacion.tamano-maximo";

    @Test
    @DisplayName("sin propiedades declaradas se usan los valores por omisión")
    void sinPropiedades_shouldUseTheDefaults() {
        var propiedades = PropiedadesDePaginacion.desdeEntorno(new MockEnvironment());

        assertThat(propiedades.tamanoPorOmision()).isEqualTo(50);
        assertThat(propiedades.tamanoMaximo()).isEqualTo(200);
    }

    @Test
    @DisplayName("las propiedades declaradas se leen del entorno")
    void propiedadesDeclaradas_shouldBeRead() {
        var entorno = new MockEnvironment()
                .withProperty(TAMANO_POR_OMISION, "10")
                .withProperty(TAMANO_MAXIMO, "40");

        var propiedades = PropiedadesDePaginacion.desdeEntorno(entorno);

        assertThat(propiedades.tamanoPorOmision()).isEqualTo(10);
        assertThat(propiedades.tamanoMaximo()).isEqualTo(40);
    }

    @Test
    @DisplayName("una propiedad en blanco aborta el arranque y la nombra")
    void propiedadEnBlanco_shouldAbort() {
        var entorno = new MockEnvironment().withProperty(TAMANO_MAXIMO, " ");

        assertThatThrownBy(() -> PropiedadesDePaginacion.desdeEntorno(entorno))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(TAMANO_MAXIMO)
                .hasMessageContaining("Ver ADR-019");
    }

    @Test
    @DisplayName("una propiedad que no es un número aborta el arranque y la nombra")
    void propiedadNoNumerica_shouldAbort() {
        var entorno = new MockEnvironment().withProperty(TAMANO_POR_OMISION, "cincuenta");

        assertThatThrownBy(() -> PropiedadesDePaginacion.desdeEntorno(entorno))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(TAMANO_POR_OMISION);
    }

    @Test
    @DisplayName("un cero no es «sin límite»: aborta el arranque")
    void valorCero_shouldAbort() {
        var entorno = new MockEnvironment().withProperty(TAMANO_MAXIMO, "0");

        assertThatThrownBy(() -> PropiedadesDePaginacion.desdeEntorno(entorno))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(TAMANO_MAXIMO);
    }

    @Test
    @DisplayName("un máximo menor que el tamaño por omisión aborta el arranque")
    void maximoMenorQueElTamanoPorOmision_shouldAbort() {
        var entorno = new MockEnvironment()
                .withProperty(TAMANO_POR_OMISION, "100")
                .withProperty(TAMANO_MAXIMO, "10");

        assertThatThrownBy(() -> PropiedadesDePaginacion.desdeEntorno(entorno))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(TAMANO_MAXIMO);
    }
}
