package com.intoglobe.clinicas.repository;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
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

import com.intoglobe.clinicas.model.Cita;
import com.intoglobe.clinicas.model.Consultorio;
import com.intoglobe.clinicas.model.Medico;
import com.intoglobe.clinicas.model.NotaConsulta;
import com.intoglobe.clinicas.model.Organizacion;
import com.intoglobe.clinicas.model.Paciente;
import com.intoglobe.clinicas.model.PlanTipo;
import com.intoglobe.clinicas.model.Prescripcion;
import com.intoglobe.clinicas.model.RolUsuario;
import com.intoglobe.clinicas.model.Usuario;

import jakarta.persistence.EntityManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

/**
 * Pruebas de integración de {@link PrescripcionRepository} y del mapeo de {@link Prescripcion} contra
 * la tabla realmente migrada: el perfil {@code test} mantiene H2 en modo PostgreSQL y Flyway activo,
 * así que el contexto no arranca si la entidad declara una columna que la V15 no creó.
 */
@DataJpaTest
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class PrescripcionRepositoryTest {

    private static final OffsetDateTime PRIMERA_HORA =
            OffsetDateTime.of(2027, 3, 1, 9, 0, 0, 0, ZoneOffset.UTC);
    private static final short TREINTA_MINUTOS = 30;
    private static final String MOTIVO = "Cita de control";
    private static final String CONTENIDO = "Paciente con dolor lumbar de dos semanas";
    private static final String DIAGNOSTICO = "Lumbalgia mecánica";
    private static final String TRATAMIENTO = "Naproxeno 250 mg vía oral cada 12 horas por 5 días";
    private static final String MEDICAMENTO = "Naproxeno";
    private static final String NOMBRE_COMERCIAL = "Flanax";
    private static final String DOSIS = "250 mg";
    private static final String VIA = "Oral";
    private static final String FRECUENCIA = "Cada 12 horas";
    private static final String DURACION = "5 días";
    private static final String INSTRUCCIONES = "Tomar con alimentos";

    @Autowired
    private PrescripcionRepository prescripcionRepository;

    @Autowired
    private NotaConsultaRepository notaConsultaRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void save_shouldPersistTheMedicamentoWithItsNotaAndActivoByDefault() {
        var escenario = persistirEscenario("Clínica Prescripción");
        var nota = persistirNota(escenario);
        var prescripcion = persistirPrescripcion(medicamento(nota));
        UUID id = prescripcion.getId();
        entityManager.clear();

        var encontrada = prescripcionRepository.findById(id).orElseThrow();

        assertThat(encontrada.getNotaConsulta().getId()).isEqualTo(nota.getId());
        assertThat(encontrada.getMedicamento()).isEqualTo(MEDICAMENTO);
        assertThat(encontrada.getNombreComercial()).isEqualTo(NOMBRE_COMERCIAL);
        assertThat(encontrada.getDosis()).isEqualTo(DOSIS);
        assertThat(encontrada.getViaAdministracion()).isEqualTo(VIA);
        assertThat(encontrada.getFrecuencia()).isEqualTo(FRECUENCIA);
        assertThat(encontrada.getDuracion()).isEqualTo(DURACION);
        assertThat(encontrada.getInstrucciones()).isEqualTo(INSTRUCCIONES);
        assertThat(encontrada.isActivo()).as("nace activa").isTrue();
        assertThat(encontrada.getCreatedAt()).isNotNull();
    }

    @Test
    void suspender_shouldPersistTheInactiveState() {
        var escenario = persistirEscenario("Clínica Suspensión");
        var nota = persistirNota(escenario);
        var prescripcion = persistirPrescripcion(medicamento(nota));
        prescripcion.suspender();
        prescripcionRepository.saveAndFlush(prescripcion);
        UUID id = prescripcion.getId();
        entityManager.clear();

        assertThat(prescripcionRepository.findById(id).orElseThrow().isActivo()).isFalse();
    }

    @Test
    void listarPorNota_shouldScopeTheTenantAndOrderByCreation() {
        var propia = persistirEscenario("Clínica Propia Receta");
        var ajena = persistirEscenario("Clínica Ajena Receta");
        var notaPropia = persistirNota(propia);
        var notaAjena = persistirNota(ajena);
        var primero = persistirPrescripcion(medicamento(notaPropia));
        var segundo = persistirPrescripcion(new Prescripcion(notaPropia, "Paracetamol", null,
                "500 mg", null, "Cada 8 horas", "3 días", null));
        persistirPrescripcion(medicamento(notaAjena));
        fijarCreatedAt(primero.getId(), PRIMERA_HORA);
        fijarCreatedAt(segundo.getId(), PRIMERA_HORA.plusMinutes(5));
        UUID organizacionPropia = propia.organizacion().getId();
        entityManager.clear();

        var lista = prescripcionRepository.listarPorNota(notaPropia.getId(), organizacionPropia);

        assertThat(lista).extracting(Prescripcion::getId)
                .as("solo los medicamentos de esa nota, en orden de alta")
                .containsExactly(primero.getId(), segundo.getId());
    }

    @Test
    @DisplayName("un medicamento de otra organización no se encuentra por id acotado al tenant")
    void buscarPorIdYOrganizacion_shouldScopeTheTenant() {
        var propia = persistirEscenario("Clínica Propia Id");
        var ajena = persistirEscenario("Clínica Ajena Id");
        var notaAjena = persistirNota(ajena);
        var deOtraOrganizacion = persistirPrescripcion(medicamento(notaAjena));
        UUID organizacionPropia = propia.organizacion().getId();
        entityManager.clear();

        assertThat(prescripcionRepository.buscarPorIdYOrganizacion(deOtraOrganizacion.getId(),
                organizacionPropia))
                .as("un 403 confirmaría que ese medicamento existe en otra clínica")
                .isEmpty();
    }

    @Test
    @DisplayName("ninguna clave borra en cascada: el medicamento no desaparece con la nota")
    void migracion_shouldLeaveThePrescripcionTable() {
        assertThat(versionesDeFlyway())
                .as("la migración de la receta estructurada tiene que estar aplicada por Flyway")
                .contains("15");

        assertThat(reglasDeBorradoDeLasClavesForaneas())
                .containsExactly(tuple("prescripcion_nota_consulta_id_fkey", "NO ACTION"));

        assertThat(nulabilidadDe("nota_consulta_id")).isEqualTo("NO");
        assertThat(nulabilidadDe("medicamento")).isEqualTo("NO");
        assertThat(nulabilidadDe("nombre_comercial")).isEqualTo("YES");
        assertThat(nulabilidadDe("dosis")).isEqualTo("NO");
        assertThat(nulabilidadDe("via_administracion")).isEqualTo("YES");
        assertThat(nulabilidadDe("frecuencia")).isEqualTo("NO");
        assertThat(nulabilidadDe("duracion")).isEqualTo("NO");
        assertThat(nulabilidadDe("instrucciones")).isEqualTo("YES");
        assertThat(nulabilidadDe("activo")).isEqualTo("NO");
        assertThat(nulabilidadDe("created_at")).isEqualTo("NO");
    }

    /** El mapper de la respuesta solo puede llamar {@code getId()} sobre la nota: otra propiedad la inicializaría. */
    @Test
    void findById_shouldKeepNotaConsultaLazy() {
        var escenario = persistirEscenario("Clínica Laziness Receta");
        var nota = persistirNota(escenario);
        var prescripcion = persistirPrescripcion(medicamento(nota));
        UUID id = prescripcion.getId();
        UUID notaId = nota.getId();
        entityManager.clear();

        var encontrada = prescripcionRepository.findById(id).orElseThrow();

        assertThat(encontrada.getNotaConsulta().getId()).isEqualTo(notaId);
        assertThat(Hibernate.isInitialized(encontrada.getNotaConsulta())).isFalse();
    }

    // ─────────────────────────────────────────
    // Auxiliares
    // ─────────────────────────────────────────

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

    private NotaConsulta persistirNota(Escenario escenario) {
        var cita = new Cita(escenario.organizacion(), escenario.paciente(), escenario.medico(),
                escenario.consultorio(), PRIMERA_HORA, TREINTA_MINUTOS, MOTIVO);
        entityManager.persist(cita);
        entityManager.flush();
        var nota = new NotaConsulta(cita, escenario.autor(), CONTENIDO, null, null, null, null, null,
                null, null, null, DIAGNOSTICO, TRATAMIENTO);
        return notaConsultaRepository.saveAndFlush(nota);
    }

    private static Prescripcion medicamento(NotaConsulta nota) {
        return new Prescripcion(nota, MEDICAMENTO, NOMBRE_COMERCIAL, DOSIS, VIA, FRECUENCIA, DURACION,
                INSTRUCCIONES);
    }

    private Prescripcion persistirPrescripcion(Prescripcion prescripcion) {
        return prescripcionRepository.saveAndFlush(prescripcion);
    }

    private void fijarCreatedAt(UUID id, OffsetDateTime instante) {
        jdbcTemplate.update("UPDATE prescripcion SET created_at = ? WHERE id = ?", instante, id);
    }

    private List<String> versionesDeFlyway() {
        return jdbcTemplate.queryForList(
                "SELECT version FROM flyway_schema_history WHERE success = true", String.class);
    }

    private List<Tuple> reglasDeBorradoDeLasClavesForaneas() {
        return jdbcTemplate.query(
                "SELECT lower(constraint_name), delete_rule"
                        + " FROM information_schema.referential_constraints"
                        + " WHERE lower(constraint_name) LIKE 'prescripcion%_fkey'"
                        + " ORDER BY lower(constraint_name)",
                (fila, numero) -> tuple(fila.getString(1), fila.getString(2)));
    }

    private String nulabilidadDe(String columna) {
        return jdbcTemplate.queryForObject(
                "SELECT is_nullable FROM information_schema.columns"
                        + " WHERE lower(table_name) = 'prescripcion' AND lower(column_name) = lower(?)",
                String.class, columna);
    }
}
