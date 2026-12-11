package com.intoglobe.clinicas.repository;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.hibernate.Hibernate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import com.intoglobe.clinicas.model.CanceladaPor;
import com.intoglobe.clinicas.model.Cita;
import com.intoglobe.clinicas.model.Consultorio;
import com.intoglobe.clinicas.model.EstadoCita;
import com.intoglobe.clinicas.model.Medico;
import com.intoglobe.clinicas.model.Organizacion;
import com.intoglobe.clinicas.model.Paciente;
import com.intoglobe.clinicas.model.PlanTipo;

import jakarta.persistence.EntityManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Pruebas de integración de {@link CitaRepository} y del mapeo de {@link Cita} contra la tabla
 * realmente migrada: el perfil {@code test} mantiene H2 en modo PostgreSQL y Flyway activo, así que
 * el contexto no arranca si la entidad declara una columna que la migración no creó.
 *
 * <p>Los dos CHECK ampliados y las dos columnas nuevas se comprueban aquí —contra el esquema y
 * contra el rechazo de la base— porque son lo único que ninguna prueba de servicio puede demostrar:
 * la regla vive en el constraint, no en el código.</p>
 */
@DataJpaTest
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class CitaRepositoryTest {

    private static final OffsetDateTime FECHA_HORA =
            OffsetDateTime.of(2027, 3, 1, 9, 0, 0, 0, ZoneOffset.UTC);
    private static final short TREINTA_MINUTOS = 30;
    private static final String MOTIVO = "Revisión de control";
    private static final String MOTIVO_CANCELACION = "La paciente reprogramó por viaje";

    /**
     * UUID todo ceros que los llamadores pasan como {@code idExcluido} al crear: la columna
     * {@code id} nunca es nula, así que el {@code <>} de la consulta no excluye ninguna fila.
     */
    private static final UUID ID_CERO = new UUID(0L, 0L);

    @Autowired
    private CitaRepository citaRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void saveAndLoad_shouldPersistAllColumns() {
        var escenario = persistirEscenario("Clínica Cita Completa");
        var cita = new Cita(escenario.organizacion(), escenario.paciente(), escenario.medico(),
                escenario.consultorio(), FECHA_HORA, TREINTA_MINUTOS, MOTIVO);
        cita.cancelar(MOTIVO_CANCELACION, FECHA_HORA.minusDays(1), CanceladaPor.RECEPCIONISTA);
        citaRepository.saveAndFlush(cita);
        UUID id = cita.getId();
        entityManager.clear();

        var encontrada = citaRepository.findById(id).orElseThrow();

        assertThat(encontrada.getId()).isEqualTo(id);
        assertThat(encontrada.getOrganizacion().getId()).isEqualTo(escenario.organizacion().getId());
        assertThat(encontrada.getPaciente().getId()).isEqualTo(escenario.paciente().getId());
        assertThat(encontrada.getMedico().getId()).isEqualTo(escenario.medico().getId());
        assertThat(encontrada.getConsultorio().getId()).isEqualTo(escenario.consultorio().getId());
        assertThat(encontrada.getFechaHora().toInstant()).isEqualTo(FECHA_HORA.toInstant());
        assertThat(encontrada.getDuracionMin()).isEqualTo(TREINTA_MINUTOS);
        assertThat(encontrada.getEstado()).isEqualTo(EstadoCita.CANCELADA);
        assertThat(encontrada.getMotivo())
                .as("cancelar no puede reescribir el motivo de la consulta")
                .isEqualTo(MOTIVO);
        assertThat(encontrada.getMotivoCancelacion()).isEqualTo(MOTIVO_CANCELACION);
        assertThat(encontrada.getCanceladaEn().toInstant())
                .isEqualTo(FECHA_HORA.minusDays(1).toInstant());
        assertThat(encontrada.getCanceladaPor())
                .as("la columna guarda la categoría del rol que canceló")
                .isEqualTo(CanceladaPor.RECEPCIONISTA);
        assertThat(encontrada.getCreatedAt()).isNotNull();
    }

    @Test
    void save_shouldKeepMotivoCancelacionNullableAndTakeTheInitialStateFromTheColumn() {
        var escenario = persistirEscenario("Clínica Cita Nueva");
        var cita = new Cita(escenario.organizacion(), escenario.paciente(), escenario.medico(),
                escenario.consultorio(), FECHA_HORA, TREINTA_MINUTOS, null);

        assertThat(cita.getEstado()).isEqualTo(EstadoCita.SIN_CONFIRMAR);
        citaRepository.saveAndFlush(cita);
        UUID id = cita.getId();
        entityManager.clear();

        var encontrada = citaRepository.findById(id).orElseThrow();

        assertThat(encontrada.getEstado())
                .as("el estado inicial lo pone el DEFAULT de la columna, no el cliente")
                .isEqualTo(EstadoCita.SIN_CONFIRMAR);
        assertThat(encontrada.getMotivo()).isNull();
        assertThat(encontrada.getMotivoCancelacion()).isNull();
        assertThat(encontrada.getCanceladaEn()).isNull();
        assertThat(encontrada.getCanceladaPor()).isNull();
        assertThat(encontrada.getCitaOrigen())
                .as("en la primera agendación no hay cita reemplazada")
                .isNull();
        assertThat(encontrada.getCreatedAt()).isNotNull();
    }

    @Test
    @DisplayName("el CHECK de estado ampliado admite los seis valores y rechaza uno inventado")
    void elCheckDeEstadoAdmiteLosSeisValoresYRechazaUnoInventado() {
        var escenario = persistirEscenario("Clínica Estados");
        var cita = persistirCita(escenario, FECHA_HORA);
        UUID id = cita.getId();

        for (EstadoCita estado : EstadoCita.values()) {
            jdbcTemplate.update("UPDATE cita SET estado = ? WHERE id = ?", estado.name(), id);
            entityManager.clear();
            assertThat(citaRepository.findById(id).orElseThrow().getEstado())
                    .as("la migración tiene que dejar %s dentro del CHECK", estado)
                    .isEqualTo(estado);
        }

        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE cita SET estado = 'EN_SALA' WHERE id = ?", id))
                .as("un valor fuera del conjunto cerrado lo rechaza la base, no la aplicación")
                .isInstanceOf(DataIntegrityViolationException.class);
        entityManager.clear();
        assertThat(citaRepository.findById(id).orElseThrow().getEstado())
                .as("el rechazo no puede dejar la fila a medio escribir")
                .isEqualTo(EstadoCita.values()[EstadoCita.values().length - 1]);
    }

    @Test
    @DisplayName("el CHECK de cancelada_por ampliado admite las cuatro categorías y rechaza ENFERMERO")
    void elCheckDeCanceladaPorAdmiteLasCuatroCategoriasYRechazaEnfermero() {
        var escenario = persistirEscenario("Clínica Cancelación");
        List<CanceladaPor> categorias = List.of(CanceladaPor.PACIENTE, CanceladaPor.ADMIN,
                CanceladaPor.MEDICO, CanceladaPor.RECEPCIONISTA);

        for (CanceladaPor categoria : categorias) {
            var cita = persistirCita(escenario, FECHA_HORA.plusHours(categorias.indexOf(categoria)));
            UUID id = cita.getId();
            cita.cancelar(MOTIVO_CANCELACION, FECHA_HORA.minusHours(1), categoria);
            citaRepository.saveAndFlush(cita);
            entityManager.clear();

            assertThat(citaRepository.findById(id).orElseThrow().getCanceladaPor())
                    .as("la migración tiene que dejar %s dentro del CHECK", categoria)
                    .isEqualTo(categoria);
        }

        var cancelada = persistirCita(escenario, FECHA_HORA.plusDays(1));
        UUID id = cancelada.getId();

        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE cita SET cancelada_por = 'ENFERMERO' WHERE id = ?", id))
                .as("una quinta categoría sigue estando fuera del contrato de la columna")
                .isInstanceOf(DataIntegrityViolationException.class);
        entityManager.clear();
        assertThat(citaRepository.findById(id).orElseThrow().getCanceladaPor()).isNull();
    }

    @Test
    @DisplayName("el enum cierra el conjunto: no se puede construir una quinta categoría")
    void elEnumDeCanceladaPorNoAdmiteUnaQuintaCategoria() {
        assertThat(CanceladaPor.values())
                .as("el enum espeja exactamente las cuatro categorías del CHECK, en su orden")
                .containsExactly(CanceladaPor.PACIENTE, CanceladaPor.ADMIN, CanceladaPor.MEDICO,
                        CanceladaPor.RECEPCIONISTA);
        assertThatThrownBy(() -> Enum.valueOf(CanceladaPor.class, "ENFERMERO"))
                .as("el tipo no admite un valor fuera del conjunto: ni siquiera se puede nombrar")
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("cita_origen_id enlaza la cita reprogramada con la original y rechaza un origen inexistente")
    void citaOrigenEnlazaLaOriginalYRechazaUnOrigenInexistente() {
        var escenario = persistirEscenario("Clínica Reprogramación");
        var original = persistirCita(escenario, FECHA_HORA);
        var reprogramada = new Cita(escenario.organizacion(), escenario.paciente(),
                escenario.medico(), escenario.consultorio(), FECHA_HORA.plusDays(1),
                TREINTA_MINUTOS, MOTIVO, original);
        citaRepository.saveAndFlush(reprogramada);
        UUID id = reprogramada.getId();
        UUID originalId = original.getId();
        entityManager.clear();

        var encontrada = citaRepository.findById(id).orElseThrow();

        assertThat(encontrada.getCitaOrigen()).isNotNull();
        assertThat(encontrada.getCitaOrigen().getId()).isEqualTo(originalId);

        var huerfana = new Cita(escenario.organizacion(), escenario.paciente(), escenario.medico(),
                escenario.consultorio(), FECHA_HORA.plusDays(2), TREINTA_MINUTOS, MOTIVO,
                entityManager.getReference(Cita.class, UUID.randomUUID()));

        assertThatThrownBy(() -> citaRepository.saveAndFlush(huerfana))
                .as("la columna es una clave foránea a cita: no admite un origen que no existe")
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("buscarPorIdYOrganizacion solo devuelve la cita de la organización pedida")
    void buscarPorIdYOrganizacion_shouldReturnOnlyTheScopedCita() {
        var propia = persistirEscenario("Clínica Propia");
        var ajena = persistirEscenario("Clínica Ajena");
        UUID propiaId = propia.organizacion().getId();
        UUID ajenaId = ajena.organizacion().getId();
        UUID citaPropiaId = persistirCita(propia, FECHA_HORA).getId();
        UUID citaAjenaId = persistirCita(ajena, FECHA_HORA).getId();
        entityManager.clear();

        assertThat(citaRepository.buscarPorIdYOrganizacion(citaPropiaId, propiaId))
                .as("la cita de la propia organización debe encontrarse")
                .isPresent();
        assertThat(citaRepository.buscarPorIdYOrganizacion(citaAjenaId, propiaId))
                .as("una cita de otra organización no puede encontrarse desde este tenant")
                .isEmpty();
        assertThat(citaRepository.buscarPorIdYOrganizacion(UUID.randomUUID(), propiaId))
                .as("un identificador inexistente da el mismo vacío que el de otra organización")
                .isEmpty();
    }

    @Test
    @DisplayName("la agenda filtra por médico y por rango semiabierto [desde, hasta)")
    void listarPorMedicoYRango_shouldFilterByMedicoAndSemioPenRange() {
        var escenario = persistirEscenario("Clínica Agenda");
        var otroMedico = persistirMedico(escenario, "Dra. Otra Agenda");
        var desde = OffsetDateTime.of(2027, 3, 1, 8, 0, 0, 0, ZoneOffset.UTC);
        var hasta = OffsetDateTime.of(2027, 3, 1, 12, 0, 0, 0, ZoneOffset.UTC);
        var enElLimiteInferior = persistirCita(escenario, desde);
        var enElMedio = persistirCita(escenario, desde.plusMinutes(90));
        var antesDelRango = persistirCita(escenario, desde.minusMinutes(30));
        var enElLimiteSuperior = persistirCita(escenario, hasta);
        var deOtroMedico = persistirCita(escenario.organizacion(), escenario.paciente(), otroMedico,
                escenario.consultorio(), desde.plusMinutes(60));
        entityManager.clear();

        var agenda = citaRepository.listarPorMedicoYRango(escenario.medico().getId(),
                escenario.organizacion().getId(), desde, hasta);

        assertThat(agenda)
                .extracting(Cita::getId)
                .as("el extremo inferior entra, el superior no, y el orden es por inicio")
                .containsExactly(enElLimiteInferior.getId(), enElMedio.getId());
        assertThat(agenda)
                .extracting(Cita::getId)
                .doesNotContain(antesDelRango.getId(), enElLimiteSuperior.getId(),
                        deOtroMedico.getId());
    }

    @Test
    @DisplayName("el conteo de solapamiento ignora citas muertas, contiguas y de otro médico")
    void contarCitasVivasSolapadas_shouldIgnoreDeadStatesAndOtherMedicos() {
        var escenario = persistirEscenario("Clínica Solapamiento");
        var otroMedico = persistirMedico(escenario, "Dr. Otra Agenda");
        var desde = FECHA_HORA;
        var hasta = desde.plusMinutes(TREINTA_MINUTOS);
        UUID medicoId = escenario.medico().getId();
        UUID organizacionId = escenario.organizacion().getId();

        var terminaJustoAlEmpezar = persistirCita(escenario, desde.minusMinutes(TREINTA_MINUTOS));
        var empiezaJustoAlTerminar = persistirCita(escenario, hasta);
        var largaQueEmpiezaAntes = persistirCitaConDuracion(escenario, desde.minusHours(2), (short) 150);
        var vivaSolapada = persistirCita(escenario, desde.plusMinutes(15));
        var cancelada = persistirCita(escenario, desde.plusMinutes(5));
        cancelada.cancelar(MOTIVO_CANCELACION, desde.minusDays(1), CanceladaPor.ADMIN);
        var reagendada = persistirCita(escenario, desde.plusMinutes(10));
        reagendada.marcarReagendada();
        var delOtroMedico = persistirCita(escenario.organizacion(), escenario.paciente(),
                otroMedico, escenario.consultorio(), desde.plusMinutes(20));
        entityManager.flush();
        entityManager.clear();

        assertThat(citaRepository.contarCitasVivasSolapadas(medicoId, organizacionId, desde, hasta,
                ID_CERO))
                .as("cuenta la cita que cruza el inicio y la que cae dentro; no las contiguas "
                        + "—una termina justo al empezar, otra empieza justo al terminar—, ni las "
                        + "muertas, ni la de otro médico")
                .isEqualTo(2L);
        assertThat(citaRepository.contarCitasVivasSolapadas(medicoId, organizacionId, desde, hasta,
                vivaSolapada.getId()))
                .as("excluyendo la solapada queda la larga que empezó antes de la ventana")
                .isEqualTo(1L);
        assertThat(citaRepository.contarCitasVivasSolapadas(medicoId, organizacionId, desde, hasta,
                largaQueEmpiezaAntes.getId()))
                .as("una cita que dura más que la ventana se detecta aunque empiece antes de ella")
                .isEqualTo(1L);
        assertThat(terminaJustoAlEmpezar.getId()).isNotNull();
        assertThat(empiezaJustoAlTerminar.getFechaHora().toInstant()).isEqualTo(hasta.toInstant());
        assertThat(cancelada.getEstado()).isEqualTo(EstadoCita.CANCELADA);
        assertThat(delOtroMedico.getId()).isNotNull();
    }

    /**
     * El mapper de la respuesta solo puede llamar {@code getId()} sobre las asociaciones: si tocara
     * otra propiedad, inicializaría el proxy y dispararía un N+1.
     */
    @Test
    void findById_shouldKeepAssociationsLazy() {
        var escenario = persistirEscenario("Clínica Lazy");
        var cita = persistirCita(escenario, FECHA_HORA);
        UUID id = cita.getId();
        UUID pacienteId = escenario.paciente().getId();
        entityManager.clear();

        var encontrada = citaRepository.findById(id).orElseThrow();

        assertThat(encontrada.getPaciente())
                .as("sin asociación cargada, isInitialized(null) daría un falso verde")
                .isNotNull();
        assertThat(encontrada.getPaciente().getId()).isEqualTo(pacienteId);
        assertThat(Hibernate.isInitialized(encontrada.getPaciente()))
                .as("la asociación Paciente debe permanecer sin inicializar tras cargar la cita")
                .isFalse();
        assertThat(Hibernate.isInitialized(encontrada.getMedico())).isFalse();
        assertThat(Hibernate.isInitialized(encontrada.getConsultorio())).isFalse();
    }

    @Test
    @DisplayName("la migración aplicada deja los dos CHECK ampliados y las dos columnas nulables")
    void migracion_shouldWidenBothChecksAndAddTheTwoNullableColumns() {
        assertThat(versionesDeFlyway())
                .as("la migración de la cita tiene que estar aplicada por Flyway, no supuesta")
                .contains("12");

        assertThat(clausulaDeCheck("cita_estado_check"))
                .as("el CHECK de estado pasa de cinco a seis valores")
                .contains("SIN_CONFIRMAR", "CONFIRMADA", "CANCELADA", "REAGENDADA", "NO_ASISTIO",
                        "ATENDIDA");
        assertThat(clausulaDeCheck("cita_cancelada_por_check"))
                .as("el CHECK de cancelada_por pasa de tres a cuatro categorías")
                .contains("PACIENTE", "ADMIN", "MEDICO", "RECEPCIONISTA");

        assertThat(nulabilidadDe("motivo_cancelacion")).isEqualTo("YES");
        assertThat(nulabilidadDe("cita_origen_id")).isEqualTo("YES");
    }

    @Test
    void identity_shouldBeHashStableAndProxyAwareForTheSameRow() {
        var escenario = persistirEscenario("Clínica Identidad");
        var primera = nuevaCita(escenario, FECHA_HORA);
        var segunda = nuevaCita(escenario, FECHA_HORA);

        assertThat(primera.getId()).isNull();
        assertThat(primera).isNotEqualTo(segunda);
        assertThat(primera).isNotEqualTo(null);
        int hashAntesDePersistir = primera.hashCode();

        citaRepository.saveAndFlush(primera);
        UUID id = primera.getId();
        entityManager.clear();

        assertThat(primera.hashCode())
                .as("el hash debe permanecer estable tras asignarse el UUID")
                .isEqualTo(hashAntesDePersistir);

        var proxy = entityManager.getReference(Cita.class, id);

        assertThat(proxy).isEqualTo(primera);
        assertThat(proxy.hashCode()).isEqualTo(primera.hashCode());
    }

    // ─────────────────────────────────────────
    // Auxiliares
    // ─────────────────────────────────────────

    /** Organización, consultorio, médico y paciente de una prueba, ya persistidos. */
    private record Escenario(Organizacion organizacion, Consultorio consultorio, Medico medico,
            Paciente paciente) {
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
        entityManager.flush();
        return new Escenario(organizacion, consultorio, medico, paciente);
    }

    private Medico persistirMedico(Escenario escenario, String nombre) {
        var medico = new Medico(escenario.organizacion(), escenario.consultorio(), nombre, null,
                null, null, new BigDecimal("600.00"));
        entityManager.persist(medico);
        entityManager.flush();
        return medico;
    }

    private Cita persistirCita(Escenario escenario, OffsetDateTime fechaHora) {
        return persistirCita(escenario.organizacion(), escenario.paciente(), escenario.medico(),
                escenario.consultorio(), fechaHora);
    }

    private Cita persistirCita(Organizacion organizacion, Paciente paciente, Medico medico,
            Consultorio consultorio, OffsetDateTime fechaHora) {
        return persistirCita(organizacion, paciente, medico, consultorio, fechaHora,
                TREINTA_MINUTOS);
    }

    private Cita persistirCitaConDuracion(Escenario escenario, OffsetDateTime fechaHora,
            short duracionMin) {
        return persistirCita(escenario.organizacion(), escenario.paciente(), escenario.medico(),
                escenario.consultorio(), fechaHora, duracionMin);
    }

    private Cita persistirCita(Organizacion organizacion, Paciente paciente, Medico medico,
            Consultorio consultorio, OffsetDateTime fechaHora, short duracionMin) {
        var cita = new Cita(organizacion, paciente, medico, consultorio, fechaHora, duracionMin,
                MOTIVO);
        return citaRepository.saveAndFlush(cita);
    }

    private Cita nuevaCita(Escenario escenario, OffsetDateTime fechaHora) {
        return new Cita(escenario.organizacion(), escenario.paciente(), escenario.medico(),
                escenario.consultorio(), fechaHora, TREINTA_MINUTOS, MOTIVO);
    }

    private List<String> versionesDeFlyway() {
        return jdbcTemplate.queryForList(
                "SELECT version FROM flyway_schema_history WHERE success = true", String.class);
    }

    private String clausulaDeCheck(String restriccion) {
        return jdbcTemplate.queryForObject(
                "SELECT check_clause FROM information_schema.check_constraints"
                        + " WHERE lower(constraint_name) = lower(?)",
                String.class, restriccion);
    }

    private String nulabilidadDe(String columna) {
        return jdbcTemplate.queryForObject(
                "SELECT is_nullable FROM information_schema.columns"
                        + " WHERE lower(table_name) = 'cita' AND lower(column_name) = lower(?)",
                String.class, columna);
    }
}
