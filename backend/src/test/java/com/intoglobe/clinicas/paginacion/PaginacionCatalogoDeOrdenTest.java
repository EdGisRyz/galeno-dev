package com.intoglobe.clinicas.paginacion;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Sort;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Pruebas de {@link CatalogoDeOrden}: la lista blanca de campos ordenables de un listado.
 *
 * <p>El catálogo es la única puerta por la que un {@code sort} del cliente llega a la consulta.
 * Un campo que no esté en la lista no se ignora en silencio ni se pasa a Spring Data: se rechaza
 * con {@link PeticionDePaginaInvalidaException}, que el traductor publica como {@code 400}. Estas
 * pruebas fijan las dos mitades: lo permitido ordena, y lo no permitido no llega nunca a una
 * consulta.</p>
 */
class PaginacionCatalogoDeOrdenTest {

    private static final CatalogoDeOrden PACIENTES = CatalogoDeOrden.de(
            Sort.Direction.ASC, "nombre", "nombre", "curp", "id", "createdAt");

    @Test
    @DisplayName("sin criterios se aplica el orden por omisión y el desempate estable por id")
    void sinCriterios_shouldUseTheDefaultOrder() {
        Sort orden = PACIENTES.orden(List.of());

        assertThat(orden).extracting(Sort.Order::getProperty).containsExactly("nombre", "id");
        assertThat(orden).extracting(Sort.Order::getDirection)
                .containsExactly(Sort.Direction.ASC, Sort.Direction.ASC);
    }

    @Test
    @DisplayName("un criterio con dirección descendente se respeta y conserva el desempate")
    void criterioDescendente_shouldBeKept() {
        Sort orden = PACIENTES.orden(List.of("nombre,desc"));

        assertThat(orden).extracting(Sort.Order::getProperty).containsExactly("nombre", "id");
        assertThat(orden).extracting(Sort.Order::getDirection)
                .containsExactly(Sort.Direction.DESC, Sort.Direction.ASC);
    }

    @Test
    @DisplayName("la dirección se acepta en mayúsculas: sort=curp,DESC")
    void laDireccion_shouldBeCaseInsensitive() {
        Sort orden = PACIENTES.orden(List.of("curp,DESC"));

        assertThat(orden).extracting(Sort.Order::getProperty).first().isEqualTo("curp");
        assertThat(orden).extracting(Sort.Order::getDirection).first().isEqualTo(Sort.Direction.DESC);
    }

    @Test
    @DisplayName("un criterio sin dirección se ordena ascendente")
    void criterioSinDireccion_shouldBeAscending() {
        Sort orden = PACIENTES.orden(List.of("curp"));

        assertThat(orden).extracting(Sort.Order::getProperty).first().isEqualTo("curp");
        assertThat(orden).extracting(Sort.Order::getDirection).first().isEqualTo(Sort.Direction.ASC);
    }

    @Test
    @DisplayName("varios criterios se aplican en el orden pedido y el id cierra el desempate")
    void variosCriterios_shouldBeAppliedInOrder() {
        Sort orden = PACIENTES.orden(List.of("curp,desc", "nombre,asc"));

        assertThat(orden).extracting(Sort.Order::getProperty)
                .containsExactly("curp", "nombre", "id");
        assertThat(orden).extracting(Sort.Order::getDirection)
                .containsExactly(Sort.Direction.DESC, Sort.Direction.ASC, Sort.Direction.ASC);
    }

    @Test
    @DisplayName("pedir el id como criterio no duplica el desempate")
    void pedirElId_shouldNotDuplicateTheTiebreaker() {
        Sort orden = PACIENTES.orden(List.of("id,desc"));

        assertThat(orden).extracting(Sort.Order::getProperty).containsExactly("id");
        assertThat(orden).extracting(Sort.Order::getDirection).containsExactly(Sort.Direction.DESC);
    }

    @Test
    @DisplayName("un campo fuera de la lista blanca responde 400 y nombra los permitidos")
    void campoNoPermitido_shouldBeRejected() {
        assertThatThrownBy(() -> PACIENTES.orden(List.of("password,asc")))
                .isInstanceOf(PeticionDePaginaInvalidaException.class)
                .hasMessage("El parámetro 'sort' no admite el campo 'password'. "
                        + "Los campos ordenables son: nombre, curp, id, createdAt");
    }

    @Test
    @DisplayName("un intento de inyectar una consulta en sort es un campo desconocido, no una consulta")
    void intentoDeInyeccion_shouldBeRejectedAsAnUnknownField() {
        assertThatThrownBy(() -> PACIENTES.orden(List.of("nombre; DROP TABLE paciente")))
                .isInstanceOf(PeticionDePaginaInvalidaException.class)
                .hasMessageContaining("no admite el campo 'nombre; DROP TABLE paciente'");
    }

    @Test
    @DisplayName("el campo se compara sensible a mayúsculas: 'Nombre' no está en la lista blanca")
    void campoConMayusculas_shouldBeRejected() {
        assertThatThrownBy(() -> PACIENTES.orden(List.of("Nombre")))
                .isInstanceOf(PeticionDePaginaInvalidaException.class)
                .hasMessageContaining("'Nombre'");
    }

    @Test
    @DisplayName("una dirección que no es asc ni desc responde 400")
    void direccionInvalida_shouldBeRejected() {
        assertThatThrownBy(() -> PACIENTES.orden(List.of("nombre,up")))
                .isInstanceOf(PeticionDePaginaInvalidaException.class)
                .hasMessage("El parámetro 'sort' solo admite las direcciones 'asc' y 'desc' "
                        + "(por ejemplo, sort=nombre,desc)");
    }

    @Test
    @DisplayName("un criterio con más de dos partes responde 400 en vez de leer solo las primeras")
    void criterioConDemasiadasPartes_shouldBeRejected() {
        assertThatThrownBy(() -> PACIENTES.orden(List.of("nombre,asc,desc")))
                .isInstanceOf(PeticionDePaginaInvalidaException.class)
                .hasMessage("El parámetro 'sort' no admite más de dos partes: use 'campo' o "
                        + "'campo,asc|desc', por ejemplo sort=nombre,desc");
    }

    @Test
    @DisplayName("un criterio vacío responde 400 con la forma esperada")
    void criterioVacio_shouldBeRejected() {
        assertThatThrownBy(() -> PACIENTES.orden(List.of(" ")))
                .isInstanceOf(PeticionDePaginaInvalidaException.class)
                .hasMessage("El parámetro 'sort' no admite un criterio vacío: use 'campo' o "
                        + "'campo,asc|desc', por ejemplo sort=nombre,desc");
    }

    @Test
    @DisplayName("el catálogo exige que el campo de desempate sea ordenable")
    void elCatalogo_shouldRequireTheTiebreakerField() {
        assertThatThrownBy(() -> CatalogoDeOrden.de(Sort.Direction.ASC, "nombre", "nombre"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("id");
    }
}
