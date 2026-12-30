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
import com.intoglobe.clinicas.model.RolUsuario;
import com.intoglobe.clinicas.model.Usuario;

import jakarta.persistence.EntityManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

/**
 * Pruebas de integración de {@link NotaConsultaRepository} y del mapeo de {@link NotaConsulta} contra la
 * tabla realmente migrada: el perfil {@code test} mantiene H2 en modo PostgreSQL y Flyway activo, así que el
 * contexto no arranca si la entidad declara una columna que la V13 no creó.
 *
 * <p>La unicidad de la original, el {@code CHECK} de exclusividad mutua y la ausencia de {@code ON DELETE}
 * se comprueban aquí porque ninguna prueba de servicio puede demostrarlos: la regla vive en el esquema.</p>
 */
@DataJpaTest
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class NotaConsultaRepositoryTest {

    private static final OffsetDateTime PRIMERA_HORA =
            OffsetDateTime.of(2027, 3, 1, 9, 0, 0, 0, ZoneOffset.UTC);

    /**
     * Ventana del expediente en las pruebas: cubre el {@code created_at}, que lo pone el reloj al insertar y
     * no la fecha de la cita. El rango se afirma en su propia prueba con instantes fijados.
     */
    private static final OffsetDateTime DESDE_DE_LA_VENTANA =
            OffsetDateTime.of(2000, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);
    private static final OffsetDateTime HASTA_DE_LA_VENTANA =
            OffsetDateTime.of(2100, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);
    private static final OffsetDateTime CIERRE =
            OffsetDateTime.of(2027, 3, 1, 18, 0, 0, 0, ZoneOffset.UTC);
    /** Límite de retención fijo de las pruebas: no depende de {@code OffsetDateTime.now()}. */
    private static final OffsetDateTime LIMITE_DE_RETENCION =
            OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);
    private static final short TREINTA_MINUTOS = 30;
    private static final String MOTIVO = "Cita de control";
    private static final String CONTENIDO = "Paciente con dolor lumbar de dos semanas";
    private static final String PRIMERA_CORRECCION = "Se corrige la evolución: el dolor inició hace un mes";
    private static final String SEGUNDA_CORRECCION = "Segunda corrección: se agrega la dosis indicada";
    private static final String OTRA_NOTA = "Consulta de seguimiento";
    private static final String NOTA_AJENA = "Nota de otra clínica";
    private static final String DIAGNOSTICO = "Lumbalgia mecánica";
    private static final String TRATAMIENTO = "Naproxeno 250 mg vía oral cada 12 horas por 5 días";

    @Autowired
    private NotaConsultaRepository notaConsultaRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void save_shouldPersistTheOriginalWithItsCitaAutorAndContenido() {
        var escenario = persistirEscenario("Clínica Original");
        var cita = persistirCita(escenario, PRIMERA_HORA, escenario.paciente());
        var original = persistirNota(nota(cita, escenario.autor(), CONTENIDO));
        UUID id = original.getId();
        entityManager.clear();

        var encontrada = notaConsultaRepository.findById(id).orElseThrow();

        assertThat(encontrada.getCita().getId()).isEqualTo(cita.getId());
        assertThat(encontrada.getAutor().getId()).isEqualTo(escenario.autor().getId());
        assertThat(encontrada.getContenido()).isEqualTo(CONTENIDO);
        assertThat(encontrada.getCerradaEn())
                .as("la original nace en borrador")
                .isNull();
        assertThat(encontrada.getCorreccionDe())
                .as("una original no corrige a nadie")
                .isNull();
        assertThat(encontrada.getCreatedAt()).isNotNull();
    }

    @Test
    @DisplayName("dos originales sobre la misma cita violan uq_nota_consulta_cita_original")
    void save_shouldRejectASecondOriginalForTheSameCita() {
        var escenario = persistirEscenario("Clínica Única");
        var cita = persistirCita(escenario, PRIMERA_HORA, escenario.paciente());
        persistirNota(nota(cita, escenario.autor(), CONTENIDO));

        var segunda = nota(cita, escenario.autor(), OTRA_NOTA);

        assertThatThrownBy(() -> notaConsultaRepository.saveAndFlush(segunda))
                .as("una sola nota original por cita: el UNIQUE la impone la base")
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("dos correcciones del mismo original conviven: su cita_id nulo no compite")
    void save_shouldAcceptTwoCorrectionsUnderTheSameOriginal() {
        var escenario = persistirEscenario("Clínica Correcciones");
        var cita = persistirCita(escenario, PRIMERA_HORA, escenario.paciente());
        var original = persistirNota(nota(cita, escenario.autor(), CONTENIDO));
        original.cerrar(CIERRE);
        notaConsultaRepository.saveAndFlush(original);
        UUID originalId = original.getId();

        var primera = persistirNota(new NotaConsulta(escenario.autor(), PRIMERA_CORRECCION, original));
        var segunda = persistirNota(new NotaConsulta(escenario.autor(), SEGUNDA_CORRECCION, original));
        UUID primeraId = primera.getId();
        UUID segundaId = segunda.getId();
        entityManager.clear();

        var encontrada = notaConsultaRepository.findById(primeraId).orElseThrow();

        assertThat(encontrada.getCita())
                .as("una corrección no repite la cita de su original")
                .isNull();
        assertThat(encontrada.getCorreccionDe()).isNotNull();
        assertThat(encontrada.getCorreccionDe().getId()).isEqualTo(originalId);
        assertThat(encontrada.getCorreccionDe().getCita().getId())
                .as("la cita de la corrección se deriva atravesando su original")
                .isEqualTo(cita.getId());
        assertThat(encontrada.getCerradaEn())
                .as("la corrección no hereda el cierre del corregido")
                .isNull();
        assertThat(notaConsultaRepository.findById(segundaId)).isPresent();
        assertThat(notaConsultaRepository.count()).isEqualTo(3L);
    }

    @Test
    @DisplayName("el CHECK rechaza la fila sin dueño y la que lleva cita y original a la vez")
    void elCheckDeExclusividadRechazaLaFilaSinDuenioYLaQueTieneLosDosValores() {
        var escenario = persistirEscenario("Clínica Exclusividad");
        var citaConNota = persistirCita(escenario, PRIMERA_HORA, escenario.paciente());
        var original = persistirNota(nota(citaConNota, escenario.autor(), CONTENIDO));
        var citaLibre = persistirCita(escenario, PRIMERA_HORA.plusHours(2), escenario.paciente());
        UUID autorId = escenario.autor().getId();
        UUID originalId = original.getId();
        UUID citaLibreId = citaLibre.getId();

        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO nota_consulta (cita_id, autor_id, contenido, correccion_de)"
                        + " VALUES (NULL, ?, ?, NULL)", autorId, CONTENIDO))
                .as("sin cita y sin original, la fila no cuelga de nada")
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO nota_consulta (cita_id, autor_id, contenido, correccion_de)"
                        + " VALUES (?, ?, ?, ?)", citaLibreId, autorId, CONTENIDO, originalId))
                .as("una corrección nunca cuelga de una cita")
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(notaConsultaRepository.count())
                .as("ninguna de las dos filas imposibles se guarda")
                .isEqualTo(1L);
    }

    @Test
    void listarPorCita_shouldReturnTheOriginalAndItsCorrectionsOrderedAndWithinTheTenant() {
        var escenario = persistirEscenario("Clínica Listado");
        var cita = persistirCita(escenario, PRIMERA_HORA, escenario.paciente());
        var original = persistirNota(nota(cita, escenario.autor(), CONTENIDO));
        original.cerrar(CIERRE);
        notaConsultaRepository.saveAndFlush(original);
        var primeraCorreccion =
                persistirNota(new NotaConsulta(escenario.autor(), PRIMERA_CORRECCION, original));
        var segundaCorreccion =
                persistirNota(new NotaConsulta(escenario.autor(), SEGUNDA_CORRECCION, original));
        var otraCita = persistirCita(escenario, PRIMERA_HORA.plusDays(1), escenario.paciente());
        var notaDeOtraCita = persistirNota(nota(otraCita, escenario.autor(), OTRA_NOTA));
        var ajena = persistirEscenario("Clínica Ajena Listado");
        var citaAjena = persistirCita(ajena, PRIMERA_HORA, ajena.paciente());
        persistirNota(nota(citaAjena, ajena.autor(), NOTA_AJENA));
        fijarCreatedAt(original.getId(), PRIMERA_HORA);
        fijarCreatedAt(primeraCorreccion.getId(), PRIMERA_HORA.plusMinutes(30));
        fijarCreatedAt(segundaCorreccion.getId(), PRIMERA_HORA.plusMinutes(45));
        entityManager.clear();

        var notas = notaConsultaRepository.listarPorCita(cita.getId(),
                escenario.organizacion().getId());

        assertThat(notas)
                .extracting(NotaConsulta::getId)
                .as("la original primero y sus correcciones después, por fecha de creación")
                .containsExactly(original.getId(), primeraCorreccion.getId(),
                        segundaCorreccion.getId());
        assertThat(notas)
                .extracting(nota -> nota.getCita() == null ? null : nota.getCita().getId(),
                        nota -> nota.getCorreccionDe() == null ? null
                                : nota.getCorreccionDe().getId())
                .as("la corrección entra por su original y conserva la cita nula")
                .containsExactly(
                        tuple(cita.getId(), null),
                        tuple(null, original.getId()),
                        tuple(null, original.getId()));
        assertThat(notaDeOtraCita.getId()).isNotNull();
        assertThat(notaConsultaRepository.listarPorCita(citaAjena.getId(),
                escenario.organizacion().getId()))
                .as("una cita de otra organización no expone sus notas en este tenant")
                .isEmpty();
    }

    @Test
    void listarPorPaciente_shouldReturnItsNotesIncludingCorrectionsAndNotCrossPatientsOrTenants() {
        var escenario = persistirEscenario("Clínica Expediente");
        var otraPaciente = persistirPaciente(escenario, "Otra Paciente");
        var cita = persistirCita(escenario, PRIMERA_HORA, escenario.paciente());
        var original = persistirNota(nota(cita, escenario.autor(), CONTENIDO));
        original.cerrar(CIERRE);
        notaConsultaRepository.saveAndFlush(original);
        var correccion = persistirNota(new NotaConsulta(escenario.autor(), PRIMERA_CORRECCION, original));
        var segundaCita = persistirCita(escenario, PRIMERA_HORA.plusDays(2), escenario.paciente());
        var notaDeLaSegundaCita =
                persistirNota(nota(segundaCita, escenario.autor(), OTRA_NOTA));
        var citaDeOtraPaciente =
                persistirCita(escenario, PRIMERA_HORA.plusDays(3), otraPaciente);
        var notaDeOtraPaciente =
                persistirNota(nota(citaDeOtraPaciente, escenario.autor(), OTRA_NOTA));
        var ajena = persistirEscenario("Clínica Ajena Expediente");
        var citaAjena = persistirCita(ajena, PRIMERA_HORA, ajena.paciente());
        persistirNota(nota(citaAjena, ajena.autor(), NOTA_AJENA));
        UUID organizacionId = escenario.organizacion().getId();
        entityManager.clear();

        var expediente = notaConsultaRepository.listarPorPaciente(escenario.paciente().getId(),
                organizacionId, DESDE_DE_LA_VENTANA, HASTA_DE_LA_VENTANA);

        assertThat(expediente)
                .extracting(NotaConsulta::getId)
                .as("las dos citas del paciente, con la corrección entrando por su original")
                .containsExactlyInAnyOrder(original.getId(), correccion.getId(),
                        notaDeLaSegundaCita.getId());
        assertThat(expediente)
                .extracting(NotaConsulta::getId)
                .doesNotContain(notaDeOtraPaciente.getId());
        assertThat(notaConsultaRepository.listarPorPaciente(otraPaciente.getId(), organizacionId,
                DESDE_DE_LA_VENTANA, HASTA_DE_LA_VENTANA))
                .extracting(NotaConsulta::getId)
                .as("el expediente es de un paciente, no del médico que atendió")
                .containsExactly(notaDeOtraPaciente.getId());
        assertThat(notaConsultaRepository.listarPorPaciente(citaAjena.getPaciente().getId(),
                organizacionId, DESDE_DE_LA_VENTANA, HASTA_DE_LA_VENTANA))
                .as("el paciente de otra organización no tiene expediente en este tenant")
                .isEmpty();
    }

    @Test
    @DisplayName("el expediente respeta el rango semiabierto de la fecha de creación")
    void listarPorPaciente_shouldFilterByTheSemiOpenRangeOfTheCreation() {
        var escenario = persistirEscenario("Clínica Rango Expediente");
        var cita = persistirCita(escenario, PRIMERA_HORA, escenario.paciente());
        var original = persistirNota(nota(cita, escenario.autor(), CONTENIDO));
        var segundaCita = persistirCita(escenario, PRIMERA_HORA.plusDays(1), escenario.paciente());
        var notaDeLaSegundaCita =
                persistirNota(nota(segundaCita, escenario.autor(), OTRA_NOTA));
        fijarCreatedAt(original.getId(), PRIMERA_HORA);
        fijarCreatedAt(notaDeLaSegundaCita.getId(), PRIMERA_HORA.plusHours(1));
        UUID pacienteId = escenario.paciente().getId();
        UUID organizacionId = escenario.organizacion().getId();
        entityManager.clear();

        assertThat(notaConsultaRepository.listarPorPaciente(pacienteId, organizacionId,
                PRIMERA_HORA, PRIMERA_HORA.plusHours(1)))
                .extracting(NotaConsulta::getId)
                .as("la nota que cae justo en el extremo superior queda fuera: el rango es semiabierto")
                .containsExactly(original.getId());
        assertThat(notaConsultaRepository.listarPorPaciente(pacienteId, organizacionId,
                PRIMERA_HORA.plusHours(1), PRIMERA_HORA.plusHours(2)))
                .extracting(NotaConsulta::getId)
                .containsExactly(notaDeLaSegundaCita.getId());
        assertThat(notaConsultaRepository.listarPorPaciente(pacienteId, organizacionId,
                PRIMERA_HORA.plusHours(2), PRIMERA_HORA.plusHours(3)))
                .as("un expediente sin actividad en el rango no inventa notas")
                .isEmpty();
    }

    @Test
    void buscarPorIdYOrganizacion_shouldScopeTheTenantAndResolveTheCorrection() {
        var propia = persistirEscenario("Clínica Propia Nota");
        var ajena = persistirEscenario("Clínica Ajena Nota");
        var cita = persistirCita(propia, PRIMERA_HORA, propia.paciente());
        var original = persistirNota(nota(cita, propia.autor(), CONTENIDO));
        original.cerrar(CIERRE);
        notaConsultaRepository.saveAndFlush(original);
        var correccion = persistirNota(new NotaConsulta(propia.autor(), PRIMERA_CORRECCION, original));
        var citaAjena = persistirCita(ajena, PRIMERA_HORA, ajena.paciente());
        var notaAjena = persistirNota(nota(citaAjena, ajena.autor(), NOTA_AJENA));
        UUID organizacionPropia = propia.organizacion().getId();
        entityManager.clear();

        assertThat(notaConsultaRepository.buscarPorIdYOrganizacion(original.getId(), organizacionPropia))
                .as("la original se encuentra por la organización de su cita")
                .isPresent();
        assertThat(notaConsultaRepository
                .buscarPorIdYOrganizacion(correccion.getId(), organizacionPropia))
                .as("la corrección se encuentra por la organización de la cita de su original")
                .isPresent();
        assertThat(notaConsultaRepository.buscarPorIdYOrganizacion(notaAjena.getId(),
                organizacionPropia))
                .as("una nota de otra organización da el mismo vacío que una inexistente")
                .isEmpty();
        assertThat(notaConsultaRepository.buscarPorIdYOrganizacion(UUID.randomUUID(),
                organizacionPropia))
                .isEmpty();
    }

    /**
     * El mapper de la respuesta solo puede llamar {@code getId()} sobre las asociaciones: si tocara otra
     * propiedad, inicializaría el proxy y dispararía un N+1.
     */
    @Test
    void findById_shouldKeepCitaAutorAndCorreccionDeLazy() {
        var escenario = persistirEscenario("Clínica Laziness");
        var cita = persistirCita(escenario, PRIMERA_HORA, escenario.paciente());
        var original = persistirNota(nota(cita, escenario.autor(), CONTENIDO));
        original.cerrar(CIERRE);
        notaConsultaRepository.saveAndFlush(original);
        var correccion = persistirNota(new NotaConsulta(escenario.autor(), PRIMERA_CORRECCION, original));
        UUID originalId = original.getId();
        UUID correccionId = correccion.getId();
        UUID autorId = escenario.autor().getId();
        entityManager.clear();

        var corregida = notaConsultaRepository.findById(correccionId).orElseThrow();

        assertThat(corregida.getCorreccionDe())
                .as("sin asociación cargada, isInitialized(null) daría un falso verde")
                .isNotNull();
        assertThat(corregida.getCorreccionDe().getId()).isEqualTo(originalId);
        assertThat(Hibernate.isInitialized(corregida.getCorreccionDe()))
                .as("la corrección viaja con su original como proxy, no con el árbol cargado")
                .isFalse();
        entityManager.clear();

        var encontrada = notaConsultaRepository.findById(originalId).orElseThrow();

        assertThat(encontrada.getCita()).isNotNull();
        assertThat(encontrada.getCita().getId()).isEqualTo(cita.getId());
        assertThat(Hibernate.isInitialized(encontrada.getCita())).isFalse();
        assertThat(encontrada.getAutor()).isNotNull();
        assertThat(encontrada.getAutor().getId()).isEqualTo(autorId);
        assertThat(Hibernate.isInitialized(encontrada.getAutor())).isFalse();
    }

    @Test
    @DisplayName("la V13 deja la única nombrada, el CHECK, las tres claves sin ON DELETE y el índice")
    void migracion_shouldLeaveTheUniqueTheCheckTheThreeForeignKeysAndTheIndex() {
        assertThat(versionesDeFlyway())
                .as("la migración de la nota tiene que estar aplicada por Flyway, no supuesta")
                .contains("13");

        assertThat(columnasDeLaRestriccionUnica("uq_nota_consulta_cita_original"))
                .as("la unicidad es de la cita completa y no de una pareja")
                .containsExactly("cita_id");

        assertThat(clausulaDeCheck("nota_consulta_cita_o_correccion_check"))
                .as("el CHECK nombra las dos columnas que se excluyen")
                .contains("cita_id", "correccion_de");

        assertThat(reglasDeBorradoDeLasClavesForaneas())
                .as("ninguna clave borra en cascada: el registro clínico no desaparece, ni siquiera si "
                        + "se retira un código CIE-10")
                .containsExactly(
                        tuple("nota_consulta_autor_id_fkey", "NO ACTION"),
                        tuple("nota_consulta_cita_id_fkey", "NO ACTION"),
                        tuple("nota_consulta_correccion_de_fkey", "NO ACTION"),
                        tuple("nota_consulta_diagnostico_cie10_fkey", "NO ACTION"));

        assertThat(nulabilidadDe("cita_id")).isEqualTo("YES");
        assertThat(nulabilidadDe("correccion_de")).isEqualTo("YES");
        assertThat(nulabilidadDe("cerrada_en")).isEqualTo("YES");
        assertThat(nulabilidadDe("autor_id")).isEqualTo("NO");
        assertThat(nulabilidadDe("contenido")).isEqualTo("NO");
        assertThat(nulabilidadDe("created_at")).isEqualTo("NO");

        assertThat(esIndiceNoUnico("idx_nota_consulta_cita"))
                .as("el índice del listado por cita es no único y no hay índice parcial")
                .isTrue();
        assertThat(esIndiceNoUnico("idx_nota_consulta_correccion_de"))
                .as("la lectura del expediente salta por correccion_de, que es clave foránea sin índice")
                .isTrue();
        assertThat(columnasDeLaTabla())
                .as("sin columna de borrado lógico: una nota clínica se corrige, no se desactiva")
                .doesNotContain("activo");
    }

    @Test
    @DisplayName("la V14 agrega los signos vitales nullable y el diagnóstico/tratamiento obligatorios")
    void migracion_shouldLeaveTheStructuredClinicalColumns() {
        assertThat(versionesDeFlyway())
                .as("la migración de los datos clínicos estructurados tiene que estar aplicada por Flyway")
                .contains("14");

        assertThat(nulabilidadDe("talla_cm")).isEqualTo("YES");
        assertThat(nulabilidadDe("peso_kg")).isEqualTo("YES");
        assertThat(nulabilidadDe("temperatura_c")).isEqualTo("YES");
        assertThat(nulabilidadDe("ta_sistolica")).isEqualTo("YES");
        assertThat(nulabilidadDe("ta_diastolica")).isEqualTo("YES");
        assertThat(nulabilidadDe("frecuencia_cardiaca")).isEqualTo("YES");
        assertThat(nulabilidadDe("frecuencia_respiratoria")).isEqualTo("YES");
        assertThat(nulabilidadDe("diagnostico_cie10"))
                .as("el código codificado es opcional: no toda consulta cierra en un diagnóstico CIE-10")
                .isEqualTo("YES");
        assertThat(nulabilidadDe("diagnostico_texto"))
                .as("obligatorio en una original por el DTO, pero nullable en la columna: como "
                        + "cita_id, una corrección no lo recibe")
                .isEqualTo("YES");
        assertThat(nulabilidadDe("tratamiento")).isEqualTo("YES");
    }

    @Test
    @DisplayName("lista al paciente cuya única nota cerró antes del límite de retención")
    void listarPacientesConExpedienteVencido_incluyeAlPacienteCuyaUltimaNotaCerroAntesDelLimite() {
        var escenario = persistirEscenario("Clínica Retención Vencida");
        var cita = persistirCita(escenario, PRIMERA_HORA, escenario.paciente());
        var vieja = nota(cita, escenario.autor(), CONTENIDO);
        vieja.cerrar(LIMITE_DE_RETENCION.minusDays(1));
        persistirNota(vieja);

        var candidatos = notaConsultaRepository.listarPacientesConExpedienteVencido(
                escenario.organizacion().getId(), LIMITE_DE_RETENCION);

        assertThat(candidatos)
                .extracting(PacienteConUltimaActividad::getPacienteId)
                .containsExactly(escenario.paciente().getId().toString());
    }

    @Test
    @DisplayName("no incluye a un paciente con al menos una nota reciente: el plazo se cuenta por "
            + "expediente completo, no por nota individual")
    void listarPacientesConExpedienteVencido_excluyeAlPacienteConAlMenosUnaNotaReciente() {
        var escenario = persistirEscenario("Clínica Retención Mixta");
        var citaVieja = persistirCita(escenario, PRIMERA_HORA, escenario.paciente());
        var vieja = nota(citaVieja, escenario.autor(), CONTENIDO);
        vieja.cerrar(LIMITE_DE_RETENCION.minusDays(1));
        persistirNota(vieja);

        var citaReciente = persistirCita(escenario, PRIMERA_HORA.plusDays(1), escenario.paciente());
        var reciente = nota(citaReciente, escenario.autor(), OTRA_NOTA);
        reciente.cerrar(LIMITE_DE_RETENCION.plusDays(1));
        persistirNota(reciente);

        var candidatos = notaConsultaRepository.listarPacientesConExpedienteVencido(
                escenario.organizacion().getId(), LIMITE_DE_RETENCION);

        assertThat(candidatos).isEmpty();
    }

    @Test
    @DisplayName("no cruza organizaciones: un paciente vencido de otra clínica no aparece en esta")
    void listarPacientesConExpedienteVencido_noCruzaOrganizaciones() {
        var escenarioA = persistirEscenario("Clínica A de Retención");
        var citaA = persistirCita(escenarioA, PRIMERA_HORA, escenarioA.paciente());
        var notaA = nota(citaA, escenarioA.autor(), CONTENIDO);
        notaA.cerrar(LIMITE_DE_RETENCION.minusDays(1));
        persistirNota(notaA);

        var escenarioB = persistirEscenario("Clínica B de Retención");
        var citaB = persistirCita(escenarioB, PRIMERA_HORA, escenarioB.paciente());
        var notaB = nota(citaB, escenarioB.autor(), OTRA_NOTA);
        notaB.cerrar(LIMITE_DE_RETENCION.minusDays(1));
        persistirNota(notaB);

        var candidatos = notaConsultaRepository.listarPacientesConExpedienteVencido(
                escenarioA.organizacion().getId(), LIMITE_DE_RETENCION);

        assertThat(candidatos)
                .extracting(PacienteConUltimaActividad::getPacienteId)
                .containsExactly(escenarioA.paciente().getId().toString());
    }

    @Test
    @DisplayName("el límite es estrictamente exclusivo: cerrada justo en el límite no cuenta como vencida")
    void listarPacientesConExpedienteVencido_noIncluyeLaFechaExactaDelLimite() {
        var escenario = persistirEscenario("Clínica Límite Exacto");
        var cita = persistirCita(escenario, PRIMERA_HORA, escenario.paciente());
        var notaEnElLimite = nota(cita, escenario.autor(), CONTENIDO);
        notaEnElLimite.cerrar(LIMITE_DE_RETENCION);
        persistirNota(notaEnElLimite);

        var candidatos = notaConsultaRepository.listarPacientesConExpedienteVencido(
                escenario.organizacion().getId(), LIMITE_DE_RETENCION);

        assertThat(candidatos).isEmpty();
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

    private Paciente persistirPaciente(Escenario escenario, String nombre) {
        var paciente = new Paciente(escenario.organizacion(), nombre, null, null, null, null, null);
        entityManager.persist(paciente);
        entityManager.flush();
        return paciente;
    }

    private Cita persistirCita(Escenario escenario, OffsetDateTime fechaHora, Paciente paciente) {
        var cita = new Cita(escenario.organizacion(), paciente, escenario.medico(),
                escenario.consultorio(), fechaHora, TREINTA_MINUTOS, MOTIVO);
        entityManager.persist(cita);
        entityManager.flush();
        return cita;
    }

    private NotaConsulta persistirNota(NotaConsulta nota) {
        return notaConsultaRepository.saveAndFlush(nota);
    }

    /** La original con los campos clínicos obligatorios completos y sin signos vitales ni CIE-10. */
    private static NotaConsulta nota(Cita cita, Usuario autor, String contenido) {
        return new NotaConsulta(cita, autor, contenido, null, null, null, null, null, null, null,
                null, DIAGNOSTICO, TRATAMIENTO);
    }

    /**
     * Fija la fecha de creación: las tres notas de una prueba se insertan en el mismo instante y el orden
     * del listado tiene que ser determinista, no depender del reloj.
     */
    private void fijarCreatedAt(UUID id, OffsetDateTime instante) {
        jdbcTemplate.update("UPDATE nota_consulta SET created_at = ? WHERE id = ?", instante, id);
    }

    private List<String> versionesDeFlyway() {
        return jdbcTemplate.queryForList(
                "SELECT version FROM flyway_schema_history WHERE success = true", String.class);
    }

    private List<String> columnasDeLaRestriccionUnica(String restriccion) {
        return jdbcTemplate.queryForList(
                "SELECT column_name FROM information_schema.key_column_usage"
                        + " WHERE lower(constraint_name) = lower(?) AND lower(table_name) = 'nota_consulta'"
                        + " ORDER BY ordinal_position",
                String.class, restriccion);
    }

    private String clausulaDeCheck(String restriccion) {
        return jdbcTemplate.queryForObject(
                "SELECT lower(check_clause) FROM information_schema.check_constraints"
                        + " WHERE lower(constraint_name) = lower(?)",
                String.class, restriccion);
    }

    private List<Tuple> reglasDeBorradoDeLasClavesForaneas() {
        return jdbcTemplate.query(
                "SELECT lower(constraint_name), delete_rule"
                        + " FROM information_schema.referential_constraints"
                        + " WHERE lower(constraint_name) LIKE 'nota_consulta%_fkey'"
                        + " ORDER BY lower(constraint_name)",
                (fila, numero) -> tuple(fila.getString(1), fila.getString(2)));
    }

    private String nulabilidadDe(String columna) {
        return jdbcTemplate.queryForObject(
                "SELECT is_nullable FROM information_schema.columns"
                        + " WHERE lower(table_name) = 'nota_consulta' AND lower(column_name) = lower(?)",
                String.class, columna);
    }

    private boolean esIndiceNoUnico(String indice) {
        var unico = jdbcTemplate.queryForList(
                "SELECT is_unique FROM information_schema.index_columns"
                        + " WHERE lower(table_name) = 'nota_consulta' AND lower(index_name) = lower(?)",
                Boolean.class, indice);
        assertThat(unico)
                .as("el índice %s tiene que existir para poder afirmar que es no único", indice)
                .isNotEmpty();
        return unico.stream().noneMatch(Boolean.TRUE::equals);
    }

    private List<String> columnasDeLaTabla() {
        return jdbcTemplate.queryForList(
                "SELECT lower(column_name) FROM information_schema.columns"
                        + " WHERE lower(table_name) = 'nota_consulta'",
                String.class);
    }
}
