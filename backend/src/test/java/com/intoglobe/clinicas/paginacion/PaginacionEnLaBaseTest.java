package com.intoglobe.clinicas.paginacion;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.ActiveProfiles;

import com.intoglobe.clinicas.model.Organizacion;
import com.intoglobe.clinicas.model.Paciente;
import com.intoglobe.clinicas.model.PlanTipo;
import com.intoglobe.clinicas.repository.PacienteRepository;

import jakarta.persistence.EntityManager;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * La paginación se resuelve en la base, no recortando una lista en memoria.
 *
 * <p>Es la mitad que un doble no puede demostrar: aquí hay H2 en modo PostgreSQL con el esquema
 * migrado por Flyway, así que el {@code LIMIT}/{@code OFFSET} y el {@code ORDER BY} los ejecuta el
 * motor. Cada caso afirma las tres cosas que un recorte en memoria falsearía: el contenido de la
 * ventana, el desplazamiento real de una página que no es la primera y un total que cuenta el
 * filtro completo y no la página.</p>
 *
 * <p>El orden se pasa como {@link Sort} por la misma razón que el resto del cambio: Spring Data lo
 * traduce a {@code ORDER BY} dentro de la consulta. Que el orden por omisión sea
 * {@code nombre} ascendente lo fija la prueba, no la costumbre.</p>
 */
@DataJpaTest
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class PaginacionEnLaBaseTest {

    private static final List<String> NOMBRES = List.of(
            "Ana Alfa", "Beto Beta", "Carla Gamma", "Diego Delta", "Eva Epsilon");

    @Autowired
    private PacienteRepository pacienteRepository;

    @Autowired
    private EntityManager entityManager;

    @Test
    @DisplayName("la ventana la aplica la base: contenido, desplazamiento real y total del filtro")
    void laVentanaSeAplicaEnLaConsulta() {
        var organizacion = persistirOrganizacionConPacientes();

        var primera = pacienteRepository.paginarActivosPorOrganizacion(organizacion.getId(),
                PageRequest.of(0, 2, Sort.by(Sort.Order.asc("nombre"), Sort.Order.asc("id"))));

        assertThat(primera.getContent()).extracting(Paciente::getNombre)
                .containsExactly("Ana Alfa", "Beto Beta");
        assertThat(primera.getTotalElements())
                .as("el total es el del filtro, no el de la página")
                .isEqualTo(5);
        assertThat(primera.getTotalPages()).isEqualTo(3);
        assertThat(primera.getNumber()).isZero();

        var tercera = pacienteRepository.paginarActivosPorOrganizacion(organizacion.getId(),
                PageRequest.of(2, 2, Sort.by(Sort.Order.asc("nombre"), Sort.Order.asc("id"))));

        assertThat(tercera.getContent()).extracting(Paciente::getNombre)
                .as("una página que no es la primera exige un desplazamiento real: si la consulta "
                        + "trajera siempre el principio, aquí aparecerían Ana y Beto")
                .containsExactly("Eva Epsilon");
        assertThat(tercera.getNumber()).isEqualTo(2);
        assertThat(tercera.getTotalElements()).isEqualTo(5);

        var fueraDeRango = pacienteRepository.paginarActivosPorOrganizacion(organizacion.getId(),
                PageRequest.of(9, 2, Sort.by(Sort.Order.asc("nombre"))));

        assertThat(fueraDeRango.getContent()).isEmpty();
        assertThat(fueraDeRango.getTotalElements())
                .as("una página fuera de rango no es un error: no hay filas y el total sigue siendo real")
                .isEqualTo(5);
    }

    @Test
    @DisplayName("el orden lo resuelve Spring Data en las dos direcciones y por cualquier campo del catálogo")
    void elOrdenLoResuelveLaConsulta() {
        var organizacion = persistirOrganizacionConPacientes();

        var descendente = pacienteRepository.paginarActivosPorOrganizacion(organizacion.getId(),
                PageRequest.of(0, 3, Sort.by(Sort.Order.desc("nombre"), Sort.Order.asc("id"))));

        assertThat(descendente.getContent()).extracting(Paciente::getNombre)
                .containsExactly("Eva Epsilon", "Diego Delta", "Carla Gamma");

        var porCurp = pacienteRepository.paginarActivosPorOrganizacion(organizacion.getId(),
                PageRequest.of(0, 5, Sort.by(Sort.Order.asc("curp"), Sort.Order.asc("id"))));

        assertThat(porCurp.getContent()).extracting(Paciente::getCurp)
                .containsExactly("PEA000000000000000", "PEA000000000000001", "PEA000000000000002",
                        "PEA000000000000003", "PEA000000000000004");
    }

    @Test
    @DisplayName("la consulta con inactivos incluye a los dados de baja y el total refleja el filtro")
    void laConsultaConInactivos_shouldCountTheFilter() {
        var organizacion = persistirOrganizacionConPacientes();
        var inactivo = new Paciente(organizacion, "Zoe Inactiva", null, null, null, null, null);
        inactivo.desactivar();
        entityManager.persist(inactivo);
        entityManager.flush();
        entityManager.clear();

        var soloActivos = pacienteRepository.paginarActivosPorOrganizacion(organizacion.getId(),
                PageRequest.of(0, 10, Sort.by(Sort.Order.asc("nombre"), Sort.Order.asc("id"))));
        var conInactivos = pacienteRepository.paginarPorOrganizacion(organizacion.getId(),
                PageRequest.of(0, 10, Sort.by(Sort.Order.asc("nombre"), Sort.Order.asc("id"))));

        assertThat(soloActivos.getTotalElements()).isEqualTo(5);
        assertThat(conInactivos.getTotalElements())
                .as("el total de la consulta con inactivos cuenta a los dados de baja")
                .isEqualTo(6);
        assertThat(conInactivos.getContent()).extracting(Paciente::getNombre)
                .last().isEqualTo("Zoe Inactiva");
    }

    @Test
    @DisplayName("sin ventana la consulta devuelve la colección completa y ordenada")
    void sinVentana_seDevuelveTodoOrdenado() {
        var organizacion = persistirOrganizacionConPacientes();

        var completa = pacienteRepository.paginarActivosPorOrganizacion(organizacion.getId(),
                Pageable.unpaged(Sort.by(Sort.Order.asc("nombre"))));

        assertThat(completa.getContent()).extracting(Paciente::getNombre).containsExactlyElementsOf(NOMBRES);
        assertThat(completa.getTotalElements()).isEqualTo(5);
    }

    /**
     * Persiste una organización con cinco pacientes activos, cada uno con CURP distinta y con los
     * nombres ya ordenados alfabéticamente.
     */
    private Organizacion persistirOrganizacionConPacientes() {
        var organizacion = new Organizacion("Clínica Paginación " + UUID.randomUUID(), PlanTipo.CLINICA,
                "sub-" + UUID.randomUUID());
        entityManager.persist(organizacion);
        for (int indice = 0; indice < NOMBRES.size(); indice++) {
            var paciente = new Paciente(organizacion, NOMBRES.get(indice), null, null, null, null, null);
            paciente.registrarFicha(String.format("PEA%015d", indice), null, null, null, null, null);
            entityManager.persist(paciente);
        }
        entityManager.flush();
        entityManager.clear();
        return organizacion;
    }
}
