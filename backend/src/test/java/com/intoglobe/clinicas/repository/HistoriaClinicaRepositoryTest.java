package com.intoglobe.clinicas.repository;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import org.assertj.core.groups.Tuple;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import com.intoglobe.clinicas.model.Consultorio;
import com.intoglobe.clinicas.model.HistoriaClinica;
import com.intoglobe.clinicas.model.Medico;
import com.intoglobe.clinicas.model.Organizacion;
import com.intoglobe.clinicas.model.Paciente;
import com.intoglobe.clinicas.model.PlanTipo;
import com.intoglobe.clinicas.model.RolUsuario;
import com.intoglobe.clinicas.model.Usuario;

import jakarta.persistence.EntityManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

/**
 * Pruebas de integración de {@link HistoriaClinicaRepository} y del mapeo de {@link HistoriaClinica}
 * contra la tabla realmente migrada: el perfil {@code test} mantiene H2 en modo PostgreSQL y Flyway
 * activo, así que el contexto no arranca si la entidad declara una columna que la V14 no creó.
 *
 * <p>La unicidad por paciente y la ausencia de borrado en cascada se comprueban aquí porque ninguna
 * prueba de servicio puede demostrarlas: la regla vive en el esquema.</p>
 */
@DataJpaTest
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class HistoriaClinicaRepositoryTest {

    private static final String HEREDOFAMILIARES = "Madre con diabetes mellitus tipo 2";
    private static final String PATOLOGICOS = "Apendicectomía en 2018";
    private static final String NO_PATOLOGICOS = "Alérgico a la penicilina";
    private static final String NUEVOS_PATOLOGICOS = "Apendicectomía en 2018; fractura de radio en 2021";

    @Autowired
    private HistoriaClinicaRepository historiaClinicaRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void save_shouldPersistTheAntecedentesWithItsPacienteAndAutor() {
        var escenario = persistirEscenario("Clínica Antecedentes");
        var historia = persistirHistoria(new HistoriaClinica(escenario.paciente(), escenario.autor()));
        UUID id = historia.getId();
        entityManager.clear();

        var encontrada = historiaClinicaRepository.findById(id).orElseThrow();

        assertThat(encontrada.getPaciente().getId()).isEqualTo(escenario.paciente().getId());
        assertThat(encontrada.getAutor().getId()).isEqualTo(escenario.autor().getId());
        assertThat(encontrada.getAntecedentesHeredofamiliares())
                .as("la fila nace sin antecedentes: se llenan con actualizarAntecedentes")
                .isNull();
        assertThat(encontrada.getAntecedentesPersonalesPatologicos()).isNull();
        assertThat(encontrada.getAntecedentesPersonalesNoPatologicos()).isNull();
        assertThat(encontrada.getCreatedAt()).isNotNull();
        assertThat(encontrada.getUpdatedAt()).isNotNull();
    }

    @Test
    @DisplayName("dos filas para el mismo paciente violan uq_historia_clinica_paciente")
    void save_shouldRejectASecondRowForTheSamePaciente() {
        var escenario = persistirEscenario("Clínica Única Antecedentes");
        persistirHistoria(new HistoriaClinica(escenario.paciente(), escenario.autor()));

        var segunda = new HistoriaClinica(escenario.paciente(), escenario.autor());

        assertThatThrownBy(() -> historiaClinicaRepository.saveAndFlush(segunda))
                .as("una sola historia clínica por paciente: la unicidad la impone la base")
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void actualizarAntecedentes_shouldOverwriteTheThreeFieldsAndTheAutor() {
        var escenario = persistirEscenario("Clínica Edición Antecedentes");
        var historia = persistirHistoria(new HistoriaClinica(escenario.paciente(), escenario.autor()));
        historia.actualizarAntecedentes(escenario.autor(), HEREDOFAMILIARES, PATOLOGICOS,
                NO_PATOLOGICOS);
        historiaClinicaRepository.saveAndFlush(historia);
        var otroMedico = persistirOtraCuenta(escenario, "Dr. Segunda Firma");
        UUID id = historia.getId();
        entityManager.clear();

        var primeraEdicion = historiaClinicaRepository.findById(id).orElseThrow();
        primeraEdicion.actualizarAntecedentes(otroMedico, HEREDOFAMILIARES, NUEVOS_PATOLOGICOS,
                NO_PATOLOGICOS);
        historiaClinicaRepository.saveAndFlush(primeraEdicion);
        entityManager.clear();

        var segundaEdicion = historiaClinicaRepository.findById(id).orElseThrow();
        assertThat(segundaEdicion.getAntecedentesPersonalesPatologicos()).isEqualTo(NUEVOS_PATOLOGICOS);
        assertThat(segundaEdicion.getAutor().getId())
                .as("la edición reescribe quién firma, no solo el contenido")
                .isEqualTo(otroMedico.getId());
    }

    @Test
    void buscarPorPacienteYOrganizacion_shouldScopeTheTenant() {
        var propia = persistirEscenario("Clínica Propia Antecedentes");
        var ajena = persistirEscenario("Clínica Ajena Antecedentes");
        var historia = persistirHistoria(new HistoriaClinica(propia.paciente(), propia.autor()));
        persistirHistoria(new HistoriaClinica(ajena.paciente(), ajena.autor()));
        UUID organizacionPropia = propia.organizacion().getId();
        UUID pacientePropio = propia.paciente().getId();
        UUID pacienteAjeno = ajena.paciente().getId();
        entityManager.clear();

        assertThat(historiaClinicaRepository.buscarPorPacienteYOrganizacion(pacientePropio,
                organizacionPropia))
                .as("la historia se encuentra por la organización de su paciente")
                .isPresent()
                .get()
                .extracting(HistoriaClinica::getId)
                .isEqualTo(historia.getId());
        assertThat(historiaClinicaRepository.buscarPorPacienteYOrganizacion(pacienteAjeno,
                organizacionPropia))
                .as("un paciente de otra organización no tiene historia clínica en este tenant")
                .isEmpty();
        assertThat(historiaClinicaRepository.buscarPorPacienteYOrganizacion(UUID.randomUUID(),
                organizacionPropia))
                .isEmpty();
    }

    @Test
    @DisplayName("sin edición todavía, el paciente no tiene fila: la búsqueda no inventa una vacía")
    void buscarPorPacienteYOrganizacion_shouldReturnEmptyBeforeTheFirstEdit() {
        var escenario = persistirEscenario("Clínica Sin Antecedentes");
        entityManager.clear();

        assertThat(historiaClinicaRepository.buscarPorPacienteYOrganizacion(escenario.paciente().getId(),
                escenario.organizacion().getId()))
                .as("la fila nace en la primera edición, no con el paciente")
                .isEmpty();
    }

    /**
     * El mapper de la respuesta solo puede llamar {@code getId()} sobre las asociaciones: si tocara otra
     * propiedad, inicializaría el proxy y dispararía un N+1.
     */
    @Test
    void findById_shouldKeepPacienteAndAutorLazy() {
        var escenario = persistirEscenario("Clínica Laziness Antecedentes");
        var historia = persistirHistoria(new HistoriaClinica(escenario.paciente(), escenario.autor()));
        UUID id = historia.getId();
        UUID pacienteId = escenario.paciente().getId();
        UUID autorId = escenario.autor().getId();
        entityManager.clear();

        var encontrada = historiaClinicaRepository.findById(id).orElseThrow();

        assertThat(encontrada.getPaciente().getId()).isEqualTo(pacienteId);
        assertThat(Hibernate.isInitialized(encontrada.getPaciente())).isFalse();
        assertThat(encontrada.getAutor().getId()).isEqualTo(autorId);
        assertThat(Hibernate.isInitialized(encontrada.getAutor())).isFalse();
    }

    @Test
    @DisplayName("la V14 deja la tabla con su única por paciente, las dos claves foráneas y los tres "
            + "antecedentes nullable")
    void migracion_shouldLeaveTheHistoriaClinicaTable() {
        assertThat(versionesDeFlyway())
                .as("la migración de la historia clínica tiene que estar aplicada por Flyway")
                .contains("14");

        assertThat(columnasDeLaRestriccionUnica("uq_historia_clinica_paciente"))
                .containsExactly("paciente_id");

        assertThat(reglasDeBorradoDeLasClavesForaneas())
                .as("ninguna clave borra en cascada: la historia clínica no desaparece con el paciente")
                .containsExactly(
                        tuple("historia_clinica_autor_id_fkey", "NO ACTION"),
                        tuple("historia_clinica_paciente_id_fkey", "NO ACTION"));

        assertThat(nulabilidadDe("paciente_id")).isEqualTo("NO");
        assertThat(nulabilidadDe("autor_id")).isEqualTo("NO");
        assertThat(nulabilidadDe("antecedentes_heredofamiliares")).isEqualTo("YES");
        assertThat(nulabilidadDe("antecedentes_personales_patologicos")).isEqualTo("YES");
        assertThat(nulabilidadDe("antecedentes_personales_no_patologicos")).isEqualTo("YES");
        assertThat(nulabilidadDe("created_at")).isEqualTo("NO");
        assertThat(nulabilidadDe("updated_at")).isEqualTo("NO");
    }

    // ─────────────────────────────────────────
    // Auxiliares
    // ─────────────────────────────────────────

    /** Organización, consultorio, médico, paciente y cuenta de una prueba, ya persistidos. */
    private record Escenario(Organizacion organizacion, Consultorio consultorio, Medico medico,
            Paciente paciente, Usuario autor) {
    }

    private Escenario persistirEscenario(String nombreOrganizacion) {
        var organizacion = new Organizacion(nombreOrganizacion, PlanTipo.SOLO, null);
        entityManager.persist(organizacion);
        var consultorio = new Consultorio(organizacion, "Consultorio " + nombreOrganizacion, null,
                null);
        entityManager.persist(consultorio);
        var medico = new Medico(organizacion, consultorio, "Dr. " + nombreOrganizacion, null, null,
                null, new BigDecimal("600.00"));
        entityManager.persist(medico);
        var paciente = new Paciente(organizacion, "Paciente de " + nombreOrganizacion, null, null,
                null, null, null);
        entityManager.persist(paciente);
        var autor = new Usuario(organizacion, medico, "Dra. " + nombreOrganizacion, null,
                "medica-" + UUID.randomUUID() + "@prueba.test", RolUsuario.MEDICO,
                UUID.randomUUID());
        entityManager.persist(autor);
        entityManager.flush();
        return new Escenario(organizacion, consultorio, medico, paciente, autor);
    }

    private Usuario persistirOtraCuenta(Escenario escenario, String nombre) {
        var cuenta = new Usuario(escenario.organizacion(), escenario.medico(), nombre, null,
                "cuenta-" + UUID.randomUUID() + "@prueba.test", RolUsuario.MEDICO, UUID.randomUUID());
        entityManager.persist(cuenta);
        entityManager.flush();
        return cuenta;
    }

    private HistoriaClinica persistirHistoria(HistoriaClinica historia) {
        return historiaClinicaRepository.saveAndFlush(historia);
    }

    private List<String> versionesDeFlyway() {
        return jdbcTemplate.queryForList(
                "SELECT version FROM flyway_schema_history WHERE success = true", String.class);
    }

    private List<String> columnasDeLaRestriccionUnica(String restriccion) {
        return jdbcTemplate.queryForList(
                "SELECT column_name FROM information_schema.key_column_usage"
                        + " WHERE lower(constraint_name) = lower(?) AND lower(table_name) = 'historia_clinica'"
                        + " ORDER BY ordinal_position",
                String.class, restriccion);
    }

    private List<Tuple> reglasDeBorradoDeLasClavesForaneas() {
        return jdbcTemplate.query(
                "SELECT lower(constraint_name), delete_rule"
                        + " FROM information_schema.referential_constraints"
                        + " WHERE lower(constraint_name) LIKE 'historia_clinica%_fkey'"
                        + " ORDER BY lower(constraint_name)",
                (fila, numero) -> tuple(fila.getString(1), fila.getString(2)));
    }

    private String nulabilidadDe(String columna) {
        return jdbcTemplate.queryForObject(
                "SELECT is_nullable FROM information_schema.columns"
                        + " WHERE lower(table_name) = 'historia_clinica' AND lower(column_name) = lower(?)",
                String.class, columna);
    }
}
