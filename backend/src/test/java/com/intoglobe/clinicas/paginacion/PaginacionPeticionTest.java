package com.intoglobe.clinicas.paginacion;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Pruebas de {@link PeticionDePagina}: la traducción de {@code ?page&size&sort} a una petición
 * validada.
 *
 * <p>Son unitarias: no hay contexto de Spring. Fijan el contrato aditivo —sin parámetros no hay
 * ventana— y los cuatro rechazos que el endpoint debe publicar como {@code 400} con el
 * {@code ErrorResponse} de la casa. Los mensajes se afirman completos porque son el contrato que
 * el cliente recibe para corregir su petición.</p>
 */
class PaginacionPeticionTest {

    private static final PropiedadesDePaginacion PROPIEDADES = new PropiedadesDePaginacion(50, 200);

    private static final CatalogoDeOrden CATALOGO_DE_PACIENTES = CatalogoDeOrden.de(
            Sort.Direction.ASC, "nombre", "nombre", "curp", "id", "createdAt");

    @Test
    @DisplayName("sin parámetros no hay ventana: es la colección completa, como antes de paginar")
    void sinParametros_shouldNotPaginate() {
        var peticion = PeticionDePagina.desde(null, null, null, PROPIEDADES);

        assertThat(peticion.paginada()).isFalse();
        assertThat(peticion.sinPaginar()).isTrue();
        assertThat(peticion.pagina()).isZero();
        assertThat(peticion.tamano()).isZero();
        assertThat(peticion.orden()).isEmpty();
        assertThat(peticion.aPageable(CATALOGO_DE_PACIENTES).isUnpaged())
                .as("sin ventana, el repositorio no debe recibir límite ni desplazamiento")
                .isTrue();
    }

    @Test
    @DisplayName("con page y size la petición lleva la ventana pedida y su desplazamiento real")
    void conPaginaYTamano_shouldBuildTheRequestedWindow() {
        var peticion = PeticionDePagina.desde("2", "10", null, PROPIEDADES);

        assertThat(peticion.paginada()).isTrue();
        assertThat(peticion.sinPaginar()).isFalse();
        assertThat(peticion.pagina()).isEqualTo(2);
        assertThat(peticion.tamano()).isEqualTo(10);

        Pageable pageable = peticion.aPageable(CATALOGO_DE_PACIENTES);
        assertThat(pageable.getPageNumber()).isEqualTo(2);
        assertThat(pageable.getPageSize()).isEqualTo(10);
        assertThat(pageable.getOffset())
                .as("el desplazamiento es el que la base necesita para la tercera página")
                .isEqualTo(20);
    }

    @Test
    @DisplayName("con solo size la ventana empieza en la primera página")
    void conSoloTamano_shouldStartAtTheFirstPage() {
        var peticion = PeticionDePagina.desde(null, "5", null, PROPIEDADES);

        assertThat(peticion.paginada()).isTrue();
        assertThat(peticion.pagina()).isZero();
        assertThat(peticion.tamano()).isEqualTo(5);
    }

    @Test
    @DisplayName("con solo page la ventana usa el tamaño por omisión configurado")
    void conSoloPagina_shouldUseTheDefaultSize() {
        var peticion = PeticionDePagina.desde("3", null, null, PROPIEDADES);

        assertThat(peticion.paginada()).isTrue();
        assertThat(peticion.pagina()).isEqualTo(3);
        assertThat(peticion.tamano()).isEqualTo(50);
    }

    @Test
    @DisplayName("con solo sort no hay ventana, pero la colección completa sale ordenada")
    void conSoloOrden_shouldKeepTheWholeCollectionAndApplyTheOrder() {
        var peticion = PeticionDePagina.desde(null, null, List.of("nombre,desc"), PROPIEDADES);

        assertThat(peticion.paginada()).isFalse();
        assertThat(peticion.sinPaginar()).isFalse();
        assertThat(peticion.orden()).containsExactly("nombre,desc");

        Pageable pageable = peticion.aPageable(CATALOGO_DE_PACIENTES);
        assertThat(pageable.isUnpaged())
                .as("pedir un orden no debe recortar la lista")
                .isTrue();
        assertThat(pageable.getSort()).extracting(Sort.Order::getProperty)
                .containsExactly("nombre", "id");
    }

    @Test
    @DisplayName("la ventana por omisión se ordena por nombre ascendente y desempata por id")
    void laVentanaPorOmision_shouldSortByNameAscending() {
        var peticion = PeticionDePagina.desde("0", "20", null, PROPIEDADES);

        Sort orden = peticion.aPageable(CATALOGO_DE_PACIENTES).getSort();

        assertThat(orden).extracting(Sort.Order::getProperty).containsExactly("nombre", "id");
        assertThat(orden).extracting(Sort.Order::getDirection)
                .containsExactly(Sort.Direction.ASC, Sort.Direction.ASC);
    }

    @Test
    @DisplayName("un page negativo responde 400 con el mensaje del parámetro")
    void pageNegativo_shouldBeRejected() {
        assertThatThrownBy(() -> PeticionDePagina.desde("-1", "10", null, PROPIEDADES))
                .isInstanceOf(PeticionDePaginaInvalidaException.class)
                .hasMessage("El parámetro 'page' debe ser un número entero mayor o igual a 0");
    }

    @Test
    @DisplayName("un page no numérico responde 400 con el mensaje del parámetro")
    void pageNoNumerico_shouldBeRejected() {
        assertThatThrownBy(() -> PeticionDePagina.desde("dos", "10", null, PROPIEDADES))
                .isInstanceOf(PeticionDePaginaInvalidaException.class)
                .hasMessage("El parámetro 'page' debe ser un número entero mayor o igual a 0");
    }

    @Test
    @DisplayName("un page presente y en blanco responde 400 en vez de caer al valor por omisión")
    void pageEnBlanco_shouldBeRejected() {
        assertThatThrownBy(() -> PeticionDePagina.desde("", "10", null, PROPIEDADES))
                .isInstanceOf(PeticionDePaginaInvalidaException.class)
                .hasMessage("El parámetro 'page' debe ser un número entero mayor o igual a 0");
    }

    @Test
    @DisplayName("size menor que 1 responde 400 con el rango permitido")
    void sizeMenorQueUno_shouldBeRejected() {
        assertThatThrownBy(() -> PeticionDePagina.desde("0", "0", null, PROPIEDADES))
                .isInstanceOf(PeticionDePaginaInvalidaException.class)
                .hasMessage("El parámetro 'size' debe ser un número entero entre 1 y 200");
    }

    @Test
    @DisplayName("size por encima del máximo responde 400 y nombra el máximo: nadie pide un millón")
    void sizePorEncimaDelMaximo_shouldBeRejected() {
        assertThatThrownBy(() -> PeticionDePagina.desde("0", "1000000", null, PROPIEDADES))
                .isInstanceOf(PeticionDePaginaInvalidaException.class)
                .hasMessage("El parámetro 'size' debe ser un número entero entre 1 y 200");
    }

    @Test
    @DisplayName("un size no numérico responde 400 con el mensaje del parámetro")
    void sizeNoNumerico_shouldBeRejected() {
        assertThatThrownBy(() -> PeticionDePagina.desde("0", "muchos", null, PROPIEDADES))
                .isInstanceOf(PeticionDePaginaInvalidaException.class)
                .hasMessage("El parámetro 'size' debe ser un número entero entre 1 y 200");
    }
}
