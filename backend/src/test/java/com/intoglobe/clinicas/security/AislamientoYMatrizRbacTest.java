package com.intoglobe.clinicas.security;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.intoglobe.clinicas.model.Cita;
import com.intoglobe.clinicas.model.Consultorio;
import com.intoglobe.clinicas.model.Medico;
import com.intoglobe.clinicas.model.MedicoConsultorio;
import com.intoglobe.clinicas.model.NotaConsulta;
import com.intoglobe.clinicas.model.Organizacion;
import com.intoglobe.clinicas.model.Paciente;
import com.intoglobe.clinicas.model.PlanTipo;
import com.intoglobe.clinicas.model.RolUsuario;
import com.intoglobe.clinicas.model.Usuario;
import com.intoglobe.clinicas.repository.CitaRepository;
import com.intoglobe.clinicas.repository.ConsultorioRepository;
import com.intoglobe.clinicas.repository.MedicoRepository;
import com.intoglobe.clinicas.repository.NotaConsultaRepository;
import com.intoglobe.clinicas.repository.OrganizacionRepository;
import com.intoglobe.clinicas.repository.PacienteRepository;
import com.intoglobe.clinicas.repository.UsuarioRepository;

import com.jayway.jsonpath.JsonPath;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pruebas de aislamiento por tenant (R-SEG-04, R-SEG-06) y de la matriz RBAC congelada
 * (R-SEG-05, ADR-013) sobre la cadena de filtros y los controladores reales.
 *
 * <p>Cada prueba siembra dos organizaciones completas —A y B, cada una con su consultorio, su
 * médico y su paciente— y emite tokens RS256 de verdad con el par que {@link ClaveRsaDePrueba}
 * genera en memoria. No hay usuarios simulados ni post-procesadores de seguridad: la
 * autorización que se ejerce es la de producción, de modo que una regla que falte en la
 * cadena o un recurso ajeno que se cuele en un service hacen fallar estas pruebas.</p>
 *
 * <h2>Cobertura de la matriz (sección 5.3)</h2>
 *
 * <ul>
 *   <li><strong>ADMIN</strong>: las veinticinco operaciones permitidas sobre su propio tenant
 *       ({@link #adminOperaLasVeinticincoOperacionesPermitidasSobreSuPropioTenant()}); las seis
 *       rutas de cuentas de usuario sobre su propio tenant
 *       ({@link #adminAdministraLasCuentasDeSuPropioTenant()}); ningún acceso al expediente clínico,
 *       que es exclusivo del médico también para leerlo
 *       ({@link #adminNoAccedeAlExpediente()}); el alta de
 *       organizaciones {@code 403} para los tres roles
 *       ({@link #crearOrganizacionResponde403ParaLosTresRoles()}); y las rutas con el
 *       {@code organizacionId} de otro tenant, todas {@code 403} sin excepción de rol
 *       ({@link #elPathDeOtroTenantResponde403TambienParaAdmin()}).</li>
 *   <li><strong>MEDICO</strong>: las veintitrés operaciones de su tenant permitidas —las siete
 *       lecturas de los módulos 02, 03, paciente y su propia organización
 *       ({@link #medicoLeeSuPropioTenant()}, {@link #medicoLeeElNombreDeSuPropiaOrganizacion()}
 *       y {@link #medicoLeePacientesDeSuPropioTenant()}), los cinco endpoints de horarios sobre
 *       su propia agenda ({@link #medicoOperaSuPropiaAgendaDeHorarios()}), la lista de
 *       consultorios asignados a su propio médico
 *       ({@link #medicoLeeLosConsultoriosDeSuPropioMedico()}), las tres celdas de citas que
 *       conserva —la agenda, la consulta por id y el cambio de estado
 *       ({@link #medicoRegistraLaAtencionDeSuPropiaAgendaDeCitas()})— y las siete del expediente
 *       —alta, las tres lecturas, edición, cierre y corrección
 *       ({@link #medicoOperaLasSieteCeldasDelExpedienteDeSuPropiaCita()})— y las veintisiete
 *       operaciones restantes {@code 403} ({@link #celdaDenegadaResponde403ConElContratoDeError}).
 *       El alta, la cancelación y la reprogramación de una cita son de administración y recepción,
 *       también sobre la agenda propia; el {@code PATCH} de estado le queda solo para registrar la
 *       atención, y esa mitad la aplica {@code CitaService}.
 *       La propiedad sobre la agenda —{@code 403} sobre la de un colega— no cabe en esa tabla
 *       porque su cuerpo lleva el motivo de negocio:
 *       {@link #medicoNoOperaLaAgendaDeOtroMedico()} y
 *       {@link #medicoSinVinculoNoOperaLaAgenda()}.</li>
 *   <li><strong>PACIENTE</strong>: las cincuenta operaciones {@code 403}
 *       ({@link #celdaDenegadaResponde403ConElContratoDeError}).</li>
 *   <li><strong>RECEPCIONISTA</strong>: las veinte celdas que le concede la matriz —la lectura de
 *       la propia organización, las siete lecturas de consultorios, médicos, horarios y
 *       consultorios asignados, las dos lecturas de pacientes, las cuatro escrituras de pacientes
 *       (S3) y las seis de citas ({@link #recepcionOperaLaAgendaDeCitas()})— ejercidas de extremo a
 *       extremo con su código de éxito
 *       ({@link #recepcionConsultaConsultoriosDeSuOrganizacion()},
 *       {@link #recepcionistaLeeElNombreDeSuPropiaOrganizacion()} y las demás pruebas
 *       {@code recepcion*}), y las treinta operaciones restantes {@code 403}
 *       ({@link #celdaDenegadaResponde403ConElContratoDeError} y
 *       {@link #familiaDenegadaDeRecepcionResponde403}).</li>
 *   <li><strong>IDOR por id</strong>: token de A contra recursos de B en las operaciones por id de
 *       consultorio y médico, más las cuentas de usuario → {@code 404} sin revelar el recurso ni su
 *       organización ({@link #recursoDeOtroTenantResponde404SinRevelarlo()}), y las dos caras del
 *       contrato de errores en pacientes y cuentas, que es donde el acotamiento por organización se
 *       resolvió en el {@code WHERE} de la consulta
 *       ({@link #elPathDeOtraOrganizacionResponde403EnPacientesYCuentas()} y
 *       {@link #elPacienteYLaCuentaDeOtraOrganizacionPedidosPorIdResponde404()}).</li>
 *   <li><strong>R8.3(a)</strong>: {@code GET /organizaciones} devuelve solo la organización
 *       del token ({@link #listarOrganizacionesDevuelveSoloLaDelToken()}).</li>
 * </ul>
 *
 * <p><strong>Las dos rutas públicas del onboarding no son celdas de esta matriz.</strong>
 * {@code POST /api/v1/onboarding/registro-clinica} y {@code GET /api/v1/onboarding/planes} no llevan
 * token ni rol: por eso no aparecen en la tabla de cincuenta operaciones. Que sean las únicas
 * rutas abiertas y que no arrastren ninguna escritura lo prueba
 * {@link OnboardingRutasPublicasTest}; aquí se conserva la celda que la spec nombra,
 * {@code POST /organizaciones} en {@code 403}, sin cambios.</p>
 *
 * <p><strong>Base de datos propia.</strong> El contexto arranca contra una base H2 exclusiva de
 * esta clase, igual que la sonda de arranque de T3: así el sembrado de organizaciones no
 * altera lo que otras pruebas de la suite esperan ver y esta clase no depende del orden de
 * ejecución de Surefire. La base se crea con el mismo dialecto y la misma espera de cierre
 * que la del perfil {@code test}, y ninguna prueba la cierra.</p>
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:aislamiento_rbac;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AislamientoYMatrizRbacTest {

    private static final String MENSAJE_ACCESO_DENEGADO =
            "No tiene permisos para acceder a este recurso";

    /**
     * Zona de la clínica con la que se interpretan los bloques de horario: la misma que declara
     * {@code app.citas.zona-horaria} en la configuración versionada.
     */
    private static final ZoneId ZONA_DE_LA_CLINICA = ZoneId.of("America/Mexico_City");

    private static final String ROL_ADMIN = "ADMIN";
    private static final String ROL_MEDICO = "MEDICO";
    private static final String ROL_PACIENTE = "PACIENTE";
    private static final String ROL_RECEPCIONISTA = "RECEPCIONISTA";

    private static final String CUERPO_ORGANIZACION_NUEVA = """
            {"nombre":"Clínica Nueva","plan":"SOLO"}
            """;
    private static final String CUERPO_ORGANIZACION_ACTUALIZADA = """
            {"nombre":"Clínica Alfa Renombrada","plan":"ENTERPRISE"}
            """;
    private static final String CUERPO_CONSULTORIO_NUEVO = """
            {"nombre":"Consultorio Nuevo","direccion":"Calle Nueva 3","telefono":"+52 55 1111 2222"}
            """;
    private static final String CUERPO_CONSULTORIO_ACTUALIZADO = """
            {"nombre":"Consultorio Renombrado","direccion":"Calle Renombrada 9"}
            """;
    private static final String CUERPO_HORARIO_NUEVO = """
            {"diaSemana":3,"horaInicio":"09:00:00","horaFin":"11:00:00","duracionConsulta":30}
            """;
    /** Duración de la cita sembrada por repositorio: una de las que admite el agendamiento. */
    private static final short DURACION_DE_LA_CITA = 45;
    /** Motivo clínico de la cita sembrada: ninguna aserción lo lee, pero la columna no admite nulo. */
    private static final String MOTIVO_DE_LA_CITA = "Revisión de control";
    /** Bloque de una hora: el borde superior queda en 10:00 para probar la frontera semiabierta. */
    private static final String CUERPO_HORARIO_DE_UNA_HORA = """
            {"diaSemana":3,"horaInicio":"09:00:00","horaFin":"10:00:00","duracionConsulta":30}
            """;
    private static final String CUERPO_HORARIO_ACTUALIZADO = """
            {"diaSemana":3,"horaInicio":"10:00:00","horaFin":"12:00:00","duracionConsulta":45}
            """;
    private static final String CUERPO_PACIENTE_NUEVO = """
            {"nombre":"Paciente Nuevo","telefono":"+52 55 3333 4444","fechaNacimiento":"1990-06-21","sexo":"F","email":"paciente.nuevo@example.com","notas":"Notas nuevas"}
            """;
    private static final String CUERPO_PACIENTE_ACTUALIZADO = """
            {"nombre":"Paciente Nuevo Renombrado","telefono":"+52 55 3333 5555","fechaNacimiento":"1990-06-21","sexo":"F","email":"paciente.nuevo@example.com","notas":null}
            """;
    private static final String CUERPO_USUARIO_NUEVO = """
            {"email":"cuenta.nueva@example.com","rol":"RECEPCIONISTA","medicoId":null,"nombre":"Administración","telefono":"+52 55 3333 4444"}
            """;
    private static final String CUERPO_USUARIO_ACTUALIZADO = """
            {"email":"cuenta.actualizada@example.com","rol":"PACIENTE","medicoId":null,"nombre":"Recepción Matutina","telefono":null}
            """;

    /** Contenido de la nota original: texto libre, sin secciones, que es lo que esta entrega admite. */
    private static final String CONTENIDO_DE_LA_NOTA = "Paciente con dolor lumbar de dos semanas";

    /** Contenido del borrador editado; sobrevive al cierre y la corrección no lo reescribe. */
    private static final String CONTENIDO_DE_LA_NOTA_EDITADA = "Paciente con dolor lumbar de un mes";

    private static final String CONTENIDO_DE_LA_CORRECCION =
            "Se corrige la evolución: el dolor inició hace un mes y no hace dos semanas";

    /** Diagnóstico y tratamiento, obligatorios en el DTO del alta y la edición de la nota. */
    private static final String DIAGNOSTICO_DE_LA_NOTA = "Lumbalgia mecánica";
    private static final String TRATAMIENTO_DE_LA_NOTA =
            "Naproxeno 250 mg vía oral cada 12 horas por 5 días";

    private static final String CUERPO_DE_LA_NOTA = """
            {"contenido":"%s","diagnosticoTexto":"%s","tratamiento":"%s"}
            """.formatted(CONTENIDO_DE_LA_NOTA, DIAGNOSTICO_DE_LA_NOTA, TRATAMIENTO_DE_LA_NOTA);
    private static final String CUERPO_DE_LA_NOTA_EDITADA = """
            {"contenido":"%s","diagnosticoTexto":"%s","tratamiento":"%s"}
            """.formatted(CONTENIDO_DE_LA_NOTA_EDITADA, DIAGNOSTICO_DE_LA_NOTA, TRATAMIENTO_DE_LA_NOTA);
    private static final String CUERPO_DE_LA_CORRECCION = """
            {"contenido":"%s"}
            """.formatted(CONTENIDO_DE_LA_CORRECCION);

    /** Medicamento de la receta estructurada: contenido mínimo exigido por {@code PrescripcionRequest}. */
    private static final String CUERPO_DE_LA_PRESCRIPCION = """
            {"medicamento":"Naproxeno","dosis":"250 mg","frecuencia":"Cada 12 horas","duracion":"5 días"}
            """;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private OrganizacionRepository organizacionRepository;

    @Autowired
    private ConsultorioRepository consultorioRepository;

    @Autowired
    private MedicoRepository medicoRepository;

    @Autowired
    private PacienteRepository pacienteRepository;

    @Autowired
    private UsuarioRepository usuarioRepository;

    @Autowired
    private com.intoglobe.clinicas.repository.MedicoConsultorioRepository medicoConsultorioRepository;

    @Autowired
    private CitaRepository citaRepository;

    @Autowired
    private NotaConsultaRepository notaConsultaRepository;

    private Organizacion organizacionA;
    private Organizacion organizacionB;
    private Consultorio consultorioA;
    private Consultorio consultorioB;
    private Medico medicoA;
    private Medico medicoB;
    private Paciente pacienteA;
    private Paciente pacienteB;

    private String tokenAdminA;
    private String tokenAdminB;
    private String tokenMedicoA;
    private String tokenPacienteA;
    private String tokenRecepcionA;

    /**
     * Publica la clave pública de prueba: los tokens de esta clase los firma
     * {@link ClaveRsaDePrueba} con la mitad privada de ese par.
     *
     * @param registro registro de propiedades dinámicas del contexto de prueba
     */
    @DynamicPropertySource
    static void inyectarClavePublicaDePrueba(DynamicPropertyRegistry registro) {
        registro.add("auth.public.key", () -> ClaveRsaDePrueba.CLAVE_PUBLICA_BASE64);
        registro.add("auth.issuer", () -> ClaveRsaDePrueba.EMISOR);
        registro.add("auth.audience", () -> ClaveRsaDePrueba.AUDIENCIA);
    }

    /**
     * Siembra dos tenants completos con nombres imposibles de confundir, para poder afirmar
     * que una respuesta no filtra datos de la organización ajena.
     */
    @BeforeEach
    void sembrarDosTenants() {
        organizacionA = organizacionRepository
                .save(new Organizacion("Clínica Alfa", PlanTipo.CLINICA, "sub-alfa"));
        organizacionB = organizacionRepository
                .save(new Organizacion("Clínica Beta", PlanTipo.CLINICA, "sub-beta"));
        consultorioA = consultorioRepository.save(new Consultorio(
                organizacionA, "Consultorio Alfa Uno", "Calle Alfa 1", "+52 55 0000 0001"));
        consultorioB = consultorioRepository.save(new Consultorio(
                organizacionB, "Consultorio Secreto Beta", "Calle Beta 2", "+52 55 0000 0002"));
        medicoA = medicoRepository.save(new Medico(organizacionA, consultorioA, "Dra. Alfa",
                "Cardiología", "11111111", "+52 55 0000 0011", new BigDecimal("500.00")));
        medicoB = medicoRepository.save(new Medico(organizacionB, consultorioB, "Dr. Secreto Beta",
                "Dermatología", "22222222", "+52 55 0000 0022", new BigDecimal("700.00")));
        // El sembrado escribe a mano lo que el alta del médico deja en la misma transacción: la
        // asignación del consultorio principal. Sin ella, ningún bloque del médico puede existir
        // (clave horario_medico_consultorio_asignado_fkey de la V6).
        medicoConsultorioRepository.save(new MedicoConsultorio(medicoA, consultorioA, organizacionA));
        medicoConsultorioRepository.save(new MedicoConsultorio(medicoB, consultorioB, organizacionB));
        pacienteA = pacienteRepository.save(new Paciente(organizacionA, "Paciente Alfa",
                "+52 55 0000 0031", LocalDate.parse("1985-03-14"), "F",
                "paciente.alfa@example.com", "Notas Alfa"));
        pacienteB = pacienteRepository.save(new Paciente(organizacionB, "Paciente Secreto Beta",
                "+52 55 0000 0032", LocalDate.parse("1979-11-02"), "M",
                "paciente.beta@example.com", "Notas Beta"));

        tokenAdminA = ClaveRsaDePrueba.tokenPara(ROL_ADMIN, organizacionA.getId());
        tokenAdminB = ClaveRsaDePrueba.tokenPara(ROL_ADMIN, organizacionB.getId());
        tokenMedicoA = ClaveRsaDePrueba.tokenPara(ROL_MEDICO, organizacionA.getId());
        tokenPacienteA = ClaveRsaDePrueba.tokenPara(ROL_PACIENTE, organizacionA.getId());
        tokenRecepcionA = ClaveRsaDePrueba.tokenPara(ROL_RECEPCIONISTA, organizacionA.getId());
    }

    // ------------------------------------------------------------------
    // ADMIN: las veinticinco operaciones permitidas sobre su propio tenant
    // ------------------------------------------------------------------

    @Test
    @DisplayName("ADMIN opera las veinticinco operaciones permitidas sobre su propio tenant")
    void adminOperaLasVeinticincoOperacionesPermitidasSobreSuPropioTenant() throws Exception {
        String rutaOrganizacionA = "/api/v1/organizaciones/" + organizacionA.getId();
        String rutaConsultoriosA = "/api/v1/organizaciones/" + organizacionA.getId() + "/consultorios";
        String rutaMedicosA = "/api/v1/organizaciones/" + organizacionA.getId() + "/medicos";

        // 1. POST /organizaciones — bloqueada para todos los roles (decisión de producto del
        // 2026-10-29): con el aislamiento por tenant aplicado, la organización recién creada
        // quedaría inalcanzable para cualquier rol, así que no se permite crear ninguna.
        long organizacionesAntes = organizacionRepository.count();
        afirmar403(ejecutar(post("/api/v1/organizaciones")
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUERPO_ORGANIZACION_NUEVA), tokenAdminA), "/api/v1/organizaciones");
        assertThat(organizacionRepository.count())
                .as("un alta rechazada no debe dejar ninguna organización nueva")
                .isEqualTo(organizacionesAntes);

        // 2. GET /organizaciones — solo la del token, ni la ajena ni una recién creada.
        ejecutar(get("/api/v1/organizaciones"), tokenAdminA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(organizacionA.getId().toString()));

        // 3. GET /organizaciones/{id}
        ejecutar(get(rutaOrganizacionA), tokenAdminA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(organizacionA.getId().toString()));

        // 4. PUT /organizaciones/{id}
        ejecutar(put(rutaOrganizacionA)
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUERPO_ORGANIZACION_ACTUALIZADA), tokenAdminA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nombre").value("Clínica Alfa Renombrada"));

        // 5. POST /organizaciones/{organizacionId}/consultorios
        String consultorioCreadoId = idDe(ejecutar(post(rutaConsultoriosA)
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUERPO_CONSULTORIO_NUEVO), tokenAdminA)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.organizacionId").value(organizacionA.getId().toString()))
                .andReturn());

        // 6. GET /organizaciones/{organizacionId}/consultorios
        ejecutar(get(rutaConsultoriosA), tokenAdminA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id",
                        org.hamcrest.Matchers.hasItem(consultorioCreadoId)));

        // 7. GET /consultorios/{id}
        ejecutar(get("/api/v1/consultorios/" + consultorioCreadoId), tokenAdminA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(consultorioCreadoId));

        // 8. PUT /consultorios/{id}
        ejecutar(put("/api/v1/consultorios/" + consultorioCreadoId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUERPO_CONSULTORIO_ACTUALIZADO), tokenAdminA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nombre").value("Consultorio Renombrado"));

        // 9. POST /organizaciones/{organizacionId}/medicos
        String medicoCreadoId = idDe(ejecutar(post(rutaMedicosA)
                .contentType(MediaType.APPLICATION_JSON)
                .content(cuerpoMedico(consultorioCreadoId, "Dr. Nuevo")), tokenAdminA)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.organizacionId").value(organizacionA.getId().toString()))
                .andReturn());

        // 10. GET /organizaciones/{organizacionId}/medicos
        ejecutar(get(rutaMedicosA), tokenAdminA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", org.hamcrest.Matchers.hasItem(medicoCreadoId)));

        // 11. GET /medicos/{id}
        ejecutar(get("/api/v1/medicos/" + medicoCreadoId), tokenAdminA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(medicoCreadoId));

        // 12. PUT /medicos/{id}
        ejecutar(put("/api/v1/medicos/" + medicoCreadoId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(cuerpoMedico(consultorioCreadoId, "Dr. Nuevo Renombrado")), tokenAdminA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nombre").value("Dr. Nuevo Renombrado"));

        // 13. DELETE /medicos/{id}
        ejecutar(delete("/api/v1/medicos/" + medicoCreadoId), tokenAdminA)
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));

        // 14. DELETE /consultorios/{id}
        ejecutar(delete("/api/v1/consultorios/" + consultorioCreadoId), tokenAdminA)
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));

        // 15. POST /medicos/{medicoId}/horarios
        String horarioCreadoId = idDe(ejecutar(post("/api/v1/medicos/" + medicoA.getId() + "/horarios")
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUERPO_HORARIO_NUEVO), tokenAdminA)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.medicoId").value(medicoA.getId().toString()))
                .andReturn());

        // 16. GET /medicos/{medicoId}/horarios
        ejecutar(get("/api/v1/medicos/" + medicoA.getId() + "/horarios"), tokenAdminA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", org.hamcrest.Matchers.hasItem(horarioCreadoId)));

        // 17. GET /horarios/{id}
        ejecutar(get("/api/v1/horarios/" + horarioCreadoId), tokenAdminA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(horarioCreadoId));

        // 18. PUT /horarios/{id}
        ejecutar(put("/api/v1/horarios/" + horarioCreadoId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUERPO_HORARIO_ACTUALIZADO), tokenAdminA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.horaInicio").value("10:00:00"));

        // 19. DELETE /horarios/{id}
        ejecutar(delete("/api/v1/horarios/" + horarioCreadoId), tokenAdminA)
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));

        // 20. POST /organizaciones/{organizacionId}/pacientes
        String rutaPacientesA = "/api/v1/organizaciones/" + organizacionA.getId() + "/pacientes";
        String pacienteCreadoId = idDe(ejecutar(post(rutaPacientesA)
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUERPO_PACIENTE_NUEVO), tokenAdminA)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.organizacionId").value(organizacionA.getId().toString()))
                .andExpect(jsonPath("$.activo").value(true))
                .andReturn());

        // 21. GET /organizaciones/{organizacionId}/pacientes
        ejecutar(get(rutaPacientesA), tokenAdminA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", org.hamcrest.Matchers.hasItem(pacienteCreadoId)));

        // 22. GET /pacientes/{id}
        ejecutar(get("/api/v1/pacientes/" + pacienteCreadoId), tokenAdminA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(pacienteCreadoId))
                .andExpect(jsonPath("$.nombre").value("Paciente Nuevo"));

        // 23. PUT /pacientes/{id}
        ejecutar(put("/api/v1/pacientes/" + pacienteCreadoId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUERPO_PACIENTE_ACTUALIZADO), tokenAdminA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nombre").value("Paciente Nuevo Renombrado"))
                .andExpect(jsonPath("$.activo").value(true));

        // 24. DELETE /pacientes/{id}
        ejecutar(delete("/api/v1/pacientes/" + pacienteCreadoId), tokenAdminA)
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));

        // 25. POST /pacientes/{id}/activar
        ejecutar(post("/api/v1/pacientes/" + pacienteCreadoId + "/activar"), tokenAdminA)
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));

        // 26. DELETE /organizaciones/{id}
        ejecutar(delete(rutaOrganizacionA), tokenAdminA)
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
    }

    /**
     * Reactivación de `médico` y `consultorio` sobre la cadena real: la celda de la matriz es
     * solo de `ADMIN` y el servicio devuelve el registro a la vida sin duplicarlo. La
     * reactivación es idempotente (204 las dos veces) y el recurso queda activo de verdad, no
     * solo con la respuesta correcta. El orden respeta la invariante de S6 y S7: para dar de baja
     * el consultorio principal, el médico tiene que estar inactivo, y el médico solo se reactiva
     * con su principal activo. La segunda mitad —reactivar sin el principal activo responde
     * 409— se ejerce en {@link #reactivarElMedicoSinElPrincipalActivoResponde409()}.
     */
    @Test
    @DisplayName("ADMIN reactiva un médico y un consultorio de su propio tenant (204 idempotente)")
    void adminReactivaMedicoYConsultorioDeSuPropioTenant() throws Exception {
        String rutaMedicosA = "/api/v1/organizaciones/" + organizacionA.getId() + "/medicos";
        String rutaConsultoriosA = "/api/v1/organizaciones/" + organizacionA.getId() + "/consultorios";
        ejecutar(delete("/api/v1/medicos/" + medicoA.getId()), tokenAdminA)
                .andExpect(status().isNoContent());

        // S8: el listado por defecto sigue mostrando solo activos, y el de bajas deja alcanzable
        // la reactivación desde la tabla.
        ejecutar(get(rutaMedicosA), tokenAdminA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", org.hamcrest.Matchers
                        .not(org.hamcrest.Matchers.hasItem(medicoA.getId().toString()))));
        ejecutar(get(rutaMedicosA).param("incluirInactivos", "true"), tokenAdminA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == '" + medicoA.getId() + "')].activo",
                        org.hamcrest.Matchers.contains(false)));

        ejecutar(post("/api/v1/medicos/" + medicoA.getId() + "/activar"), tokenAdminA)
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
        ejecutar(post("/api/v1/medicos/" + medicoA.getId() + "/activar"), tokenAdminA)
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
        ejecutar(get("/api/v1/medicos/" + medicoA.getId()), tokenAdminA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activo").value(true));

        // Un bloque existente se crea con el médico activo; después se comprueba que su agenda no
        // se edita con el médico de baja (S10) y que el borrado sigue permitido para limpiar datos.
        String horarioDeMedicoA = idDe(ejecutar(post("/api/v1/medicos/" + medicoA.getId() + "/horarios")
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUERPO_HORARIO_NUEVO), tokenAdminA)
                .andExpect(status().isCreated())
                .andReturn());

        // Su consultorio principal solo se puede dar de baja con el médico inactivo (S6).
        ejecutar(delete("/api/v1/medicos/" + medicoA.getId()), tokenAdminA)
                .andExpect(status().isNoContent());
        ejecutar(post("/api/v1/medicos/" + medicoA.getId() + "/horarios")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"diaSemana":4,"horaInicio":"09:00:00","horaFin":"11:00:00","duracionConsulta":30}
                        """), tokenAdminA)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value(409))
                .andExpect(jsonPath("$.mensaje", org.hamcrest.Matchers
                        .containsString("Reactiva primero al médico")));
        ejecutar(delete("/api/v1/horarios/" + horarioDeMedicoA), tokenAdminA)
                .andExpect(status().isNoContent());
        ejecutar(delete("/api/v1/consultorios/" + consultorioA.getId()), tokenAdminA)
                .andExpect(status().isNoContent());

        ejecutar(get(rutaConsultoriosA), tokenAdminA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", org.hamcrest.Matchers
                        .not(org.hamcrest.Matchers.hasItem(consultorioA.getId().toString()))));
        ejecutar(get(rutaConsultoriosA).param("incluirInactivos", "true"), tokenAdminA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == '" + consultorioA.getId() + "')].activo",
                        org.hamcrest.Matchers.contains(false)));

        ejecutar(post("/api/v1/consultorios/" + consultorioA.getId() + "/activar"), tokenAdminA)
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
        ejecutar(post("/api/v1/consultorios/" + consultorioA.getId() + "/activar"), tokenAdminA)
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
        ejecutar(get("/api/v1/consultorios/" + consultorioA.getId()), tokenAdminA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activo").value(true));
    }

    /**
     * S6 y S7 de extremo a extremo, con la base real: no se da de baja el consultorio principal
     * de un médico activo, y no se reactiva un médico cuyo principal está dado de baja. Las dos
     * respuestas son {@code 409} con el mensaje que indica el camino, y el estado queda intacto.
     */
    @Test
    @DisplayName("S6 y S7: el consultorio principal y el médico activo no se separan (409)")
    void reactivarElMedicoSinElPrincipalActivoResponde409() throws Exception {
        ejecutar(delete("/api/v1/consultorios/" + consultorioA.getId()), tokenAdminA)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value(409))
                .andExpect(jsonPath("$.mensaje", org.hamcrest.Matchers
                        .containsString("Da de baja primero al médico")));
        ejecutar(get("/api/v1/consultorios/" + consultorioA.getId()), tokenAdminA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activo").value(true));

        ejecutar(delete("/api/v1/medicos/" + medicoA.getId()), tokenAdminA)
                .andExpect(status().isNoContent());
        ejecutar(delete("/api/v1/consultorios/" + consultorioA.getId()), tokenAdminA)
                .andExpect(status().isNoContent());
        ejecutar(post("/api/v1/medicos/" + medicoA.getId() + "/activar"), tokenAdminA)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value(409))
                .andExpect(jsonPath("$.mensaje", org.hamcrest.Matchers
                        .containsString("Reactiva primero el consultorio")));
        ejecutar(get("/api/v1/medicos/" + medicoA.getId()), tokenAdminA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activo").value(false));
    }

    // ------------------------------------------------------------------
    // ADMIN: las seis rutas de cuentas de usuario
    // ------------------------------------------------------------------

    /**
     * Las seis celdas que el módulo de usuario concede a {@code ADMIN} sobre su propio tenant,
     * ejercidas de extremo a extremo: alta con {@code Location}, listado acotado a la organización del
     * token, consulta por id, actualización, baja lógica y reactivación idempotente.
     *
     * <p>La cuenta que se crea no es administrativa a propósito: así la baja y el cambio de rol no
     * chocan con la protección de la última administradora (R8), que tiene sus propias pruebas en
     * {@code UsuarioServiceTest}. Se siembra además una cuenta en el tenant ajeno para fijar que el
     * listado y la consulta por id no la alcanzan.</p>
     *
     * @throws Exception si una aserción de MockMvc falla
     */
    @Test
    @DisplayName("ADMIN administra las cuentas de su propio tenant: las seis rutas de usuario")
    void adminAdministraLasCuentasDeSuPropioTenant() throws Exception {
        String rutaUsuariosA = "/api/v1/organizaciones/" + organizacionA.getId() + "/usuarios";
        Usuario cuentaAjena = usuarioRepository.save(new Usuario(organizacionB, null, null, null,
                "cuenta.beta@example.com", RolUsuario.ADMIN, UUID.randomUUID()));

        // 1. POST /organizaciones/{organizacionId}/usuarios — 201 y Location de la ruta plana.
        MvcResult creada = ejecutar(post(rutaUsuariosA)
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUERPO_USUARIO_NUEVO), tokenAdminA)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.organizacionId").value(organizacionA.getId().toString()))
                .andExpect(jsonPath("$.rol").value("RECEPCIONISTA"))
                .andExpect(jsonPath("$.activo").value(true))
                .andExpect(jsonPath("$.nombre").value("Administración"))
                .andExpect(jsonPath("$.telefono").value("+52 55 3333 4444"))
                .andExpect(jsonPath("$.authUserId").doesNotExist())
                .andReturn();
        String cuentaCreadaId = idDe(creada);
        assertThat(creada.getResponse().getHeader(HttpHeaders.LOCATION))
                .as("el alta publica el Location de la ruta plana del recurso creado")
                .isEqualTo("/api/v1/usuarios/" + cuentaCreadaId);
        assertThat(usuarioRepository.findById(UUID.fromString(cuentaCreadaId)).orElseThrow().getNombre())
                .as("el nombre del alta llega a la columna que existe desde la V10")
                .isEqualTo("Administración");

        // 2. GET anidado — la cuenta creada sí, la del tenant ajeno no.
        ejecutar(get(rutaUsuariosA), tokenAdminA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", org.hamcrest.Matchers.hasItem(cuentaCreadaId)))
                .andExpect(jsonPath("$[*].id", org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.hasItem(cuentaAjena.getId().toString()))));

        // 3. GET /usuarios/{id}
        ejecutar(get("/api/v1/usuarios/" + cuentaCreadaId), tokenAdminA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(cuentaCreadaId))
                .andExpect(jsonPath("$.nombre").value("Administración"))
                .andExpect(jsonPath("$.telefono").value("+52 55 3333 4444"))
                .andExpect(jsonPath("$.email").value("cuenta.nueva@example.com"));

        // 4. PUT /usuarios/{id} — cambia correo, rol, nombre y teléfono; no la organización ni el
        // estado lógico.
        ejecutar(put("/api/v1/usuarios/" + cuentaCreadaId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUERPO_USUARIO_ACTUALIZADO), tokenAdminA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("cuenta.actualizada@example.com"))
                .andExpect(jsonPath("$.rol").value("PACIENTE"))
                .andExpect(jsonPath("$.nombre").value("Recepción Matutina"))
                .andExpect(jsonPath("$.telefono").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.activo").value(true))
                .andExpect(jsonPath("$.organizacionId").value(organizacionA.getId().toString()));

        // 5. DELETE /usuarios/{id} — baja lógica: la fila se conserva y queda inactiva.
        ejecutar(delete("/api/v1/usuarios/" + cuentaCreadaId), tokenAdminA)
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
        assertThat(usuarioRepository.findById(UUID.fromString(cuentaCreadaId)).orElseThrow().isActivo())
                .as("la baja es lógica: la cuenta se conserva, inactiva")
                .isFalse();

        // 6. POST /usuarios/{id}/activar — reactivación idempotente.
        ejecutar(post("/api/v1/usuarios/" + cuentaCreadaId + "/activar"), tokenAdminA)
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
        ejecutar(post("/api/v1/usuarios/" + cuentaCreadaId + "/activar"), tokenAdminA)
                .andExpect(status().isNoContent());
        assertThat(usuarioRepository.findById(UUID.fromString(cuentaCreadaId)).orElseThrow().isActivo())
                .as("la reactivación devuelve la cuenta a activa, sin duplicarla")
                .isTrue();

        assertThat(usuarioRepository.listarPorOrganizacion(organizacionB.getId()))
                .as("ninguna operación sobre el tenant propio debe crear cuentas en el ajeno")
                .extracting(Usuario::getId)
                .containsExactly(cuentaAjena.getId());
    }

    /**
     * R11 de extremo a extremo contra la base real: la administradora autenticada no puede darse de
     * baja a sí misma ni quitarse el rol, aunque su token sí pueda administrar cuentas.
     *
     * <p><strong>Por qué este caso existe.</strong> Las demás pruebas de R11 simulan el servicio y
     * fabrican el actor a mano, así que no ejercen la cadena real de identidad. Aquí la cuenta
     * sembrada tiene {@code auth_user_id} igual al claim {@code sub} del token —que es el sujeto del
     * servicio de identidad, no la clave de la fila— y la petición pasa por el filtro, el
     * controlador y el servicio. Eso hace que la prueba falle en las dos reincidencias posibles del
     * defecto: si el filtro propagara el id de la fila en vez del {@code sub}, y si el servicio
     * volviera a comparar contra {@code getId()} en lugar de {@code getAuthUserId()}.</p>
     *
     * <p>Se siembra una segunda cuenta {@code ADMIN} activa a propósito: así R8 no puede ser lo que
     * frene la operación y el {@code 403} observado solo puede venir de R11. Las dos operaciones
     * —baja y cambio de rol— se afirman contra la fila en la base, no solo contra la respuesta.
     *</p>
     *
     * @throws Exception si una aserción de MockMvc falla
     */
    @Test
    @DisplayName("R11: la propia administradora no puede darse de baja ni cambiarse el rol, contra la base real")
    void laPropiaAdministradoraNoPuedeOperarSobreSuCuenta() throws Exception {
        var identidadDelToken = UUID.fromString(ClaveRsaDePrueba.ID_USUARIO);
        Usuario propia = usuarioRepository.save(new Usuario(organizacionA, null, null, null,
                "administradora.propia@example.com", RolUsuario.ADMIN, identidadDelToken));
        usuarioRepository.save(new Usuario(organizacionA, null, null, null,
                "otra.administradora@example.com", RolUsuario.ADMIN, UUID.randomUUID()));
        String ruta = "/api/v1/usuarios/" + propia.getId();

        // Baja de la propia cuenta: 403 con el motivo de R11, no el 403 genérico de la cadena ni un
        // 409 de última administradora.
        ejecutar(delete(ruta), tokenAdminA)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.codigo").value(403))
                .andExpect(jsonPath("$.mensaje", org.hamcrest.Matchers.containsString("propia cuenta")))
                .andExpect(jsonPath("$.ruta").value(ruta));

        // Cambio de rol de la propia cuenta: el mismo 403.
        ejecutar(put(ruta)
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUERPO_USUARIO_ACTUALIZADO), tokenAdminA)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.codigo").value(403))
                .andExpect(jsonPath("$.mensaje", org.hamcrest.Matchers.containsString("su propia cuenta")))
                .andExpect(jsonPath("$.ruta").value(ruta));

        // Y la fila sigue como estaba: ni dada de baja ni con otro rol.
        Usuario despues = usuarioRepository.findById(propia.getId()).orElseThrow();
        assertThat(despues.isActivo())
                .as("una baja rechazada por R11 no debe desactivar la propia cuenta")
                .isTrue();
        assertThat(despues.getRol())
                .as("un cambio de rol rechazado por R11 no debe modificar la propia cuenta")
                .isEqualTo(RolUsuario.ADMIN);
        assertThat(despues.getEmail())
                .as("el cuerpo rechazado tampoco debe aplicarse al correo")
                .isEqualTo("administradora.propia@example.com");
    }

    /**
     * El bloqueo del alta es de autorización, no de validación del cuerpo: se comprueba para
     * los tres roles y con un cuerpo válido, y se afirma que no se persistió nada.
     *
     * @param rol rol del token con el que se intenta el alta
     * @throws Exception si una aserción de MockMvc falla
     */
    @ParameterizedTest(name = "POST /organizaciones con rol {0} responde 403 y no crea nada")
    @ValueSource(strings = {ROL_ADMIN, ROL_MEDICO, ROL_PACIENTE})
    void crearOrganizacionResponde403ParaLosTresRoles(String rol) throws Exception {
        long organizacionesAntes = organizacionRepository.count();

        afirmar403(ejecutar(post("/api/v1/organizaciones")
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUERPO_ORGANIZACION_NUEVA), tokenDe(rol)), "/api/v1/organizaciones");

        assertThat(organizacionRepository.count())
                .as("el alta bloqueada no debe persistir ninguna organización")
                .isEqualTo(organizacionesAntes);
    }

    // ------------------------------------------------------------------
    // ADMIN: la asignación de consultorios de su propio médico
    // ------------------------------------------------------------------

    /**
     * Las tres celdas de la asignación vistas de extremo a extremo con el rol {@code ADMIN}:
     * asignar dos veces responde {@code 204} la segunda vez, el listado incluye el consultorio
     * recién asignado y retirarlo dos veces responde {@code 204}. Se comprueba además que el
     * consultorio principal del médico no se puede retirar ({@code 409}).
     *
     * <p>El consultorio que se asigna es uno nuevo de la organización del token: el sembrado es el
     * consultorio principal del médico, y retirar ese es precisamente la operación prohibida.</p>
     *
     * @throws Exception si una aserción de MockMvc falla
     */
    @Test
    @DisplayName("ADMIN asigna y retira consultorios de su médico, con idempotencia y sin tocar el principal")
    void adminAsignaYRetiraLosConsultoriosDeSuMedico() throws Exception {
        Consultorio consultorioNuevo = consultorioRepository.save(new Consultorio(organizacionA,
                "Consultorio Alfa Dos", "Calle Alfa 2", "+52 55 0000 0003"));
        String rutaAsignados = "/api/v1/medicos/" + medicoA.getId() + "/consultorios";
        String cuerpo = cuerpoAsignacion(consultorioNuevo.getId());

        ejecutar(post(rutaAsignados).contentType(MediaType.APPLICATION_JSON).content(cuerpo), tokenAdminA)
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
        ejecutar(post(rutaAsignados).contentType(MediaType.APPLICATION_JSON).content(cuerpo), tokenAdminA)
                .andExpect(status().isNoContent());

        ejecutar(get(rutaAsignados), tokenAdminA)
                .andExpect(status().isOk())
                // El principal lo dejó el sembrado y el nuevo acaba de asignarse: el listado los
                // muestra ordenados por nombre, así que "Consultorio Alfa Dos" va primero.
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(consultorioNuevo.getId().toString()))
                .andExpect(jsonPath("$[0].organizacionId").value(organizacionA.getId().toString()))
                .andExpect(jsonPath("$[1].id").value(consultorioA.getId().toString()));
        assertThat(medicoConsultorioRepository.buscarAsignacion(medicoA.getId(), consultorioNuevo.getId(),
                organizacionA.getId()))
                .as("la asignación repetida no debe duplicar la fila del par")
                .isPresent();

        ejecutar(delete(rutaAsignados + "/" + consultorioNuevo.getId()), tokenAdminA)
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
        ejecutar(delete(rutaAsignados + "/" + consultorioNuevo.getId()), tokenAdminA)
                .andExpect(status().isNoContent());
        ejecutar(get(rutaAsignados), tokenAdminA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(consultorioA.getId().toString()));

        ejecutar(delete(rutaAsignados + "/" + consultorioA.getId()), tokenAdminA)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value(409))
                .andExpect(jsonPath("$.mensaje", org.hamcrest.Matchers.containsString("consultorio principal")));
    }

    // ------------------------------------------------------------------
    // MEDICO: lecturas permitidas en su tenant
    // ------------------------------------------------------------------

    @Test
    @DisplayName("MEDICO lee consultorios y médicos de su propio tenant")
    void medicoLeeSuPropioTenant() throws Exception {
        ejecutar(get("/api/v1/organizaciones/" + organizacionA.getId() + "/consultorios"), tokenMedicoA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id",
                        org.hamcrest.Matchers.hasItem(consultorioA.getId().toString())));

        ejecutar(get("/api/v1/consultorios/" + consultorioA.getId()), tokenMedicoA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(consultorioA.getId().toString()));

        ejecutar(get("/api/v1/organizaciones/" + organizacionA.getId() + "/medicos"), tokenMedicoA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id",
                        org.hamcrest.Matchers.hasItem(medicoA.getId().toString())));

        ejecutar(get("/api/v1/medicos/" + medicoA.getId()), tokenMedicoA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(medicoA.getId().toString()))
                .andExpect(jsonPath("$.organizacionId").value(organizacionA.getId().toString()));
    }

    @Test
    @DisplayName("MEDICO opera los cinco endpoints de horarios de su propia agenda")
    void medicoOperaSuPropiaAgendaDeHorarios() throws Exception {
        String token = tokenMedicoDeSuAgenda();
        String rutaHorarios = "/api/v1/medicos/" + medicoA.getId() + "/horarios";

        String horarioCreadoId = idDe(ejecutar(post(rutaHorarios)
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUERPO_HORARIO_NUEVO), token)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.medicoId").value(medicoA.getId().toString()))
                .andReturn());

        ejecutar(get(rutaHorarios), token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", org.hamcrest.Matchers.hasItem(horarioCreadoId)));

        ejecutar(get("/api/v1/horarios/" + horarioCreadoId), token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(horarioCreadoId));

        ejecutar(put("/api/v1/horarios/" + horarioCreadoId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUERPO_HORARIO_ACTUALIZADO), token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.horaInicio").value("10:00:00"))
                .andExpect(jsonPath("$.duracionConsulta").value(45));

        ejecutar(delete("/api/v1/horarios/" + horarioCreadoId), token)
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));

        // El bloque eliminado no reaparece: el borrado es físico y el listado queda vacío.
        ejecutar(get(rutaHorarios), token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    /**
     * La celda de lectura de la asignación de consultorios: {@code MEDICO} consulta los
     * consultorios de su propio médico —el del claim {@code medicoId}, no el del path— y recibe
     * {@code 403} cuando el path apunta a otro médico de su misma organización. Es la misma regla
     * de propiedad que ya protege la agenda de horarios, aplicada a esta ruta.
     *
     * @throws Exception si una aserción de MockMvc falla
     */
    @Test
    @DisplayName("MEDICO lee los consultorios de su propio médico y solo los propios")
    void medicoLeeLosConsultoriosDeSuPropioMedico() throws Exception {
        String token = tokenMedicoDeSuAgenda();
        Medico otroMedicoDeLaMismaClinica = medicoRepository.save(new Medico(organizacionA, consultorioA,
                "Dr. Alfa Dos", "Dermatología", "33333333", "+52 55 0000 0033", new BigDecimal("600.00")));

        ejecutar(get("/api/v1/medicos/" + medicoA.getId() + "/consultorios"), token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(consultorioA.getId().toString()));

        ejecutar(get("/api/v1/medicos/" + otroMedicoDeLaMismaClinica.getId() + "/consultorios"), token)
                .andExpect(status().isForbidden());
    }

    /**
     * Celda nueva de S3: {@code MEDICO} lee el nombre de su propia organización. Es la misma
     * lectura que hace la cabecera del menú al iniciar la sesión, y el nombre tiene que ser el
     * de la organización del claim, no el de otra clínica.
     *
     * @throws Exception si una aserción de MockMvc falla
     */
    @Test
    @DisplayName("MEDICO lee el nombre de su propia organización")
    void medicoLeeElNombreDeSuPropiaOrganizacion() throws Exception {
        ejecutar(get("/api/v1/organizaciones/" + organizacionA.getId()), tokenMedicoA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(organizacionA.getId().toString()))
                .andExpect(jsonPath("$.nombre").value("Clínica Alfa"));
    }

    /**
     * S4 para {@code MEDICO}: pedir la organización de otro tenant responde {@code 403} con el
     * contrato de error y no toca la organización ajena. La comprobación es contra el claim, así
     * que no depende de que la organización del path exista.
     *
     * @throws Exception si una aserción de MockMvc falla
     */
    @Test
    @DisplayName("MEDICO pide la organización de otro tenant y recibe 403")
    void medicoNoLeeLaOrganizacionDeOtroTenant() throws Exception {
        String rutaB = "/api/v1/organizaciones/" + organizacionB.getId();

        afirmar403(ejecutar(get(rutaB), tokenMedicoA), rutaB);

        assertThat(organizacionRepository.findById(organizacionB.getId()).orElseThrow().getNombre())
                .as("una lectura rechazada no debe revelar ni modificar la organización ajena")
                .isEqualTo("Clínica Beta");
    }

    @Test
    @DisplayName("MEDICO lee los pacientes de su propio tenant")
    void medicoLeePacientesDeSuPropioTenant() throws Exception {
        ejecutar(get("/api/v1/organizaciones/" + organizacionA.getId() + "/pacientes"), tokenMedicoA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id",
                        org.hamcrest.Matchers.hasItem(pacienteA.getId().toString())))
                .andExpect(jsonPath("$[*].id",
                        org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem(
                                pacienteB.getId().toString()))));

        ejecutar(get("/api/v1/pacientes/" + pacienteA.getId()), tokenMedicoA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(pacienteA.getId().toString()))
                .andExpect(jsonPath("$.organizacionId").value(organizacionA.getId().toString()))
                .andExpect(jsonPath("$.nombre").value("Paciente Alfa"));
    }

    // ------------------------------------------------------------------
    // RECEPCIONISTA: las catorce celdas permitidas de S3
    // ------------------------------------------------------------------

    /**
     * Crea un bloque de horario del médico sembrado con el token de administración, para que
     * recepción tenga algo que consultar: la escritura de la agenda no está entre sus celdas.
     *
     * @return identificador del bloque creado
     * @throws Exception si una aserción de MockMvc falla
     */
    private String sembrarHorarioDelMedicoA() throws Exception {
        return sembrarHorarioDelMedicoA(CUERPO_HORARIO_NUEVO);
    }

    /**
     * Crea un bloque de horario con el cuerpo indicado, para las pruebas que necesitan una franja
     * concreta: el borde de un bloque es lo que distingue una cita dentro de la agenda de una fuera.
     *
     * @param cuerpo cuerpo JSON del bloque
     * @return identificador del bloque creado
     * @throws Exception si una aserción de MockMvc falla
     */
    private String sembrarHorarioDelMedicoA(String cuerpo) throws Exception {
        return idDe(ejecutar(post("/api/v1/medicos/" + medicoA.getId() + "/horarios")
                .contentType(MediaType.APPLICATION_JSON)
                .content(cuerpo), tokenAdminA)
                .andExpect(status().isCreated())
                .andReturn());
    }

    /**
     * Celda nueva de S3: {@code RECEPCIONISTA} lee el nombre de su propia organización, que es lo
     * que la cabecera necesita para no mostrar el identificador del tenant.
     *
     * @throws Exception si una aserción de MockMvc falla
     */
    @Test
    @DisplayName("RECEPCIONISTA lee el nombre de su propia organización")
    void recepcionistaLeeElNombreDeSuPropiaOrganizacion() throws Exception {
        ejecutar(get("/api/v1/organizaciones/" + organizacionA.getId()), tokenRecepcionA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(organizacionA.getId().toString()))
                .andExpect(jsonPath("$.nombre").value("Clínica Alfa"));
    }

    /**
     * S4 para {@code RECEPCIONISTA}: la organización ajena responde {@code 403} con el contrato de
     * error. Igual que en el caso de {@code MEDICO}, la negativa no confirma si esa organización
     * existe porque la comparación se hace contra el claim, sin consultar la base.
     *
     * @throws Exception si una aserción de MockMvc falla
     */
    @Test
    @DisplayName("RECEPCIONISTA pide la organización de otro tenant y recibe 403")
    void recepcionistaNoLeeLaOrganizacionDeOtroTenant() throws Exception {
        String rutaB = "/api/v1/organizaciones/" + organizacionB.getId();

        afirmar403(ejecutar(get(rutaB), tokenRecepcionA), rutaB);
    }

    /**
     * {@code PACIENTE} queda fuera de las dos rutas de organización, incluso con el tenant
     * correcto en el path: la denegación es de rol, no de aislamiento.
     *
     * @throws Exception si una aserción de MockMvc falla
     */
    @Test
    @DisplayName("PACIENTE no lee la colección ni la organización por id")
    void pacienteNoLeeNingunaRutaDeOrganizacion() throws Exception {
        afirmar403(ejecutar(get("/api/v1/organizaciones"), tokenPacienteA), "/api/v1/organizaciones");
        String rutaA = "/api/v1/organizaciones/" + organizacionA.getId();
        afirmar403(ejecutar(get(rutaA), tokenPacienteA), rutaA);
    }

    @Test
    @DisplayName("RECEPCIONISTA consulta los consultorios de su organización")
    void recepcionConsultaConsultoriosDeSuOrganizacion() throws Exception {
        ejecutar(get("/api/v1/organizaciones/" + organizacionA.getId() + "/consultorios"), tokenRecepcionA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id",
                        org.hamcrest.Matchers.hasItem(consultorioA.getId().toString())))
                .andExpect(jsonPath("$[*].id",
                        org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem(
                                consultorioB.getId().toString()))));
    }

    @Test
    @DisplayName("RECEPCIONISTA consulta un consultorio de su organización")
    void recepcionConsultaUnConsultorio() throws Exception {
        ejecutar(get("/api/v1/consultorios/" + consultorioA.getId()), tokenRecepcionA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(consultorioA.getId().toString()))
                .andExpect(jsonPath("$.organizacionId").value(organizacionA.getId().toString()));
    }

    @Test
    @DisplayName("RECEPCIONISTA consulta los médicos de su organización")
    void recepcionConsultaMedicosDeSuOrganizacion() throws Exception {
        ejecutar(get("/api/v1/organizaciones/" + organizacionA.getId() + "/medicos"), tokenRecepcionA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id",
                        org.hamcrest.Matchers.hasItem(medicoA.getId().toString())))
                .andExpect(jsonPath("$[*].id",
                        org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem(
                                medicoB.getId().toString()))));
    }

    @Test
    @DisplayName("RECEPCIONISTA consulta un médico de su organización")
    void recepcionConsultaUnMedico() throws Exception {
        ejecutar(get("/api/v1/medicos/" + medicoA.getId()), tokenRecepcionA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(medicoA.getId().toString()))
                .andExpect(jsonPath("$.organizacionId").value(organizacionA.getId().toString()));
    }

    @Test
    @DisplayName("RECEPCIONISTA consulta los horarios de un médico para responder dónde y cuándo atiende")
    void recepcionConsultaHorariosDeUnMedico() throws Exception {
        String horarioId = sembrarHorarioDelMedicoA();

        ejecutar(get("/api/v1/medicos/" + medicoA.getId() + "/horarios"), tokenRecepcionA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", org.hamcrest.Matchers.hasItem(horarioId)));
    }

    @Test
    @DisplayName("RECEPCIONISTA consulta un bloque de horario")
    void recepcionConsultaUnBloqueDeHorario() throws Exception {
        String horarioId = sembrarHorarioDelMedicoA();

        ejecutar(get("/api/v1/horarios/" + horarioId), tokenRecepcionA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(horarioId))
                .andExpect(jsonPath("$.medicoId").value(medicoA.getId().toString()));
    }

    @Test
    @DisplayName("RECEPCIONISTA consulta los consultorios asignados a un médico")
    void recepcionConsultaConsultoriosAsignadosAUnMedico() throws Exception {
        ejecutar(get("/api/v1/medicos/" + medicoA.getId() + "/consultorios"), tokenRecepcionA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(consultorioA.getId().toString()));
    }

    @Test
    @DisplayName("RECEPCIONISTA consulta los pacientes de su organización")
    void recepcionConsultaPacientesDeSuOrganizacion() throws Exception {
        ejecutar(get("/api/v1/organizaciones/" + organizacionA.getId() + "/pacientes"), tokenRecepcionA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id",
                        org.hamcrest.Matchers.hasItem(pacienteA.getId().toString())))
                .andExpect(jsonPath("$[*].id",
                        org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem(
                                pacienteB.getId().toString()))));
    }

    @Test
    @DisplayName("RECEPCIONISTA consulta un paciente de su organización")
    void recepcionConsultaUnPaciente() throws Exception {
        ejecutar(get("/api/v1/pacientes/" + pacienteA.getId()), tokenRecepcionA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(pacienteA.getId().toString()))
                .andExpect(jsonPath("$.nombre").value("Paciente Alfa"))
                .andExpect(jsonPath("$.organizacionId").value(organizacionA.getId().toString()));
    }

    @Test
    @DisplayName("RECEPCIONISTA registra un paciente en su organización")
    void recepcionRegistraPaciente() throws Exception {
        String rutaPacientesA = "/api/v1/organizaciones/" + organizacionA.getId() + "/pacientes";

        String creado = idDe(ejecutar(post(rutaPacientesA)
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUERPO_PACIENTE_NUEVO), tokenRecepcionA)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.organizacionId").value(organizacionA.getId().toString()))
                .andExpect(jsonPath("$.nombre").value("Paciente Nuevo"))
                .andExpect(jsonPath("$.activo").value(true))
                .andReturn());

        assertThat(pacienteRepository.listarActivosPorOrganizacion(organizacionA.getId()))
                .as("el alta permitida debe persistir el paciente en el tenant del token")
                .extracting(Paciente::getId)
                .containsExactlyInAnyOrder(pacienteA.getId(), UUID.fromString(creado));
    }

    @Test
    @DisplayName("RECEPCIONISTA actualiza un paciente de su organización")
    void recepcionActualizaPaciente() throws Exception {
        ejecutar(put("/api/v1/pacientes/" + pacienteA.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUERPO_PACIENTE_ACTUALIZADO), tokenRecepcionA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nombre").value("Paciente Nuevo Renombrado"))
                .andExpect(jsonPath("$.activo").value(true));

        Paciente actualizado = pacienteRepository.findById(pacienteA.getId()).orElseThrow();
        assertThat(actualizado.getNombre())
                .as("la actualización permitida debe persistirse")
                .isEqualTo("Paciente Nuevo Renombrado");
        assertThat(actualizado.getTelefono()).isEqualTo("+52 55 3333 5555");
    }

    @Test
    @DisplayName("RECEPCIONISTA da de baja un paciente de su organización")
    void recepcionDaDeBajaPaciente() throws Exception {
        ejecutar(delete("/api/v1/pacientes/" + pacienteA.getId()), tokenRecepcionA)
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));

        assertThat(pacienteRepository.findById(pacienteA.getId()).orElseThrow().isActivo())
                .as("la baja es lógica: el paciente se conserva inactivo")
                .isFalse();
    }

    @Test
    @DisplayName("RECEPCIONISTA reactiva un paciente de su organización")
    void recepcionReactivaPaciente() throws Exception {
        ejecutar(delete("/api/v1/pacientes/" + pacienteA.getId()), tokenAdminA)
                .andExpect(status().isNoContent());
        assertThat(pacienteRepository.findById(pacienteA.getId()).orElseThrow().isActivo())
                .as("el paciente debe quedar dado de baja antes de reactivarlo")
                .isFalse();

        ejecutar(post("/api/v1/pacientes/" + pacienteA.getId() + "/activar"), tokenRecepcionA)
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
        ejecutar(post("/api/v1/pacientes/" + pacienteA.getId() + "/activar"), tokenRecepcionA)
                .andExpect(status().isNoContent());

        assertThat(pacienteRepository.findById(pacienteA.getId()).orElseThrow().isActivo())
                .as("la reactivación permitida devuelve el paciente a activo")
                .isTrue();
    }

    // ------------------------------------------------------------------
    // RECEPCIONISTA: las familias que la matriz le deniega
    // ------------------------------------------------------------------

    /**
     * Familias de operaciones que S3 deniega a {@code RECEPCIONISTA}. Cada caso ejerce todas las
     * operaciones de la familia con el tenant correcto en el path, así que lo que se ejerce es el
     * rol y no el aislamiento, y afirma además que un rechazo no deja rastro en la base.
     *
     * <p>Las escrituras de horarios, consultorios, médicos y asignaciones se deniegan enteras: la
     * agenda del médico es suya y de la administración, y recepción solo la consulta.</p>
     *
     * @param familia nombre de la familia que se ejerce
     * @throws Exception si una aserción de MockMvc falla
     */
    @ParameterizedTest(name = "recepción · la familia {0} responde 403 con el contrato de error")
    @ValueSource(strings = {"organización", "consultorios", "médicos", "asignaciones de consultorios",
            "horarios en escritura", "cuentas del personal"})
    void familiaDenegadaDeRecepcionResponde403(String familia) throws Exception {
        String organizacion = organizacionA.getId().toString();
        String rutaOrganizacion = "/api/v1/organizaciones/" + organizacion;
        String rutaHorarios = "/api/v1/medicos/" + medicoA.getId() + "/horarios";

        switch (familia) {
            case "organización" -> {
                // La lectura por id ya es una celda concedida (S3); lo que sigue cerrado es la
                // colección y toda escritura sobre la organización.
                afirmar403(ejecutar(get("/api/v1/organizaciones"), tokenRecepcionA),
                        "/api/v1/organizaciones");
                afirmar403(ejecutar(put(rutaOrganizacion)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_ORGANIZACION_ACTUALIZADA), tokenRecepcionA), rutaOrganizacion);
                afirmar403(ejecutar(delete(rutaOrganizacion), tokenRecepcionA), rutaOrganizacion);
            }
            case "consultorios" -> {
                afirmar403(ejecutar(post(rutaOrganizacion + "/consultorios")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_CONSULTORIO_NUEVO), tokenRecepcionA),
                        rutaOrganizacion + "/consultorios");
                afirmar403(ejecutar(put("/api/v1/consultorios/" + consultorioA.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_CONSULTORIO_ACTUALIZADO), tokenRecepcionA),
                        "/api/v1/consultorios/" + consultorioA.getId());
                afirmar403(ejecutar(delete("/api/v1/consultorios/" + consultorioA.getId()), tokenRecepcionA),
                        "/api/v1/consultorios/" + consultorioA.getId());
            }
            case "médicos" -> {
                afirmar403(ejecutar(post(rutaOrganizacion + "/medicos")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpoMedico(consultorioA.getId().toString(), "Dr. Nuevo")), tokenRecepcionA),
                        rutaOrganizacion + "/medicos");
                afirmar403(ejecutar(put("/api/v1/medicos/" + medicoA.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpoMedico(consultorioA.getId().toString(), "Dra. Intrusa")), tokenRecepcionA),
                        "/api/v1/medicos/" + medicoA.getId());
                afirmar403(ejecutar(delete("/api/v1/medicos/" + medicoA.getId()), tokenRecepcionA),
                        "/api/v1/medicos/" + medicoA.getId());
            }
            case "asignaciones de consultorios" -> {
                afirmar403(ejecutar(post("/api/v1/medicos/" + medicoA.getId() + "/consultorios")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpoAsignacion(consultorioA.getId())), tokenRecepcionA),
                        "/api/v1/medicos/" + medicoA.getId() + "/consultorios");
                afirmar403(ejecutar(delete("/api/v1/medicos/" + medicoA.getId() + "/consultorios/"
                        + consultorioA.getId()), tokenRecepcionA),
                        "/api/v1/medicos/" + medicoA.getId() + "/consultorios/" + consultorioA.getId());
            }
            case "horarios en escritura" -> {
                UUID bloqueExistente = UUID.randomUUID();
                afirmar403(ejecutar(post(rutaHorarios)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_HORARIO_NUEVO), tokenRecepcionA), rutaHorarios);
                afirmar403(ejecutar(put("/api/v1/horarios/" + bloqueExistente)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_HORARIO_ACTUALIZADO), tokenRecepcionA),
                        "/api/v1/horarios/" + bloqueExistente);
                afirmar403(ejecutar(delete("/api/v1/horarios/" + bloqueExistente), tokenRecepcionA),
                        "/api/v1/horarios/" + bloqueExistente);
            }
            case "cuentas del personal" -> {
                String rutaUsuarios = rutaOrganizacion + "/usuarios";
                UUID cuenta = UUID.randomUUID();
                afirmar403(ejecutar(post(rutaUsuarios)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_USUARIO_NUEVO), tokenRecepcionA), rutaUsuarios);
                afirmar403(ejecutar(get(rutaUsuarios), tokenRecepcionA), rutaUsuarios);
                afirmar403(ejecutar(get("/api/v1/usuarios/" + cuenta), tokenRecepcionA),
                        "/api/v1/usuarios/" + cuenta);
                afirmar403(ejecutar(put("/api/v1/usuarios/" + cuenta)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CUERPO_USUARIO_ACTUALIZADO), tokenRecepcionA),
                        "/api/v1/usuarios/" + cuenta);
                afirmar403(ejecutar(delete("/api/v1/usuarios/" + cuenta), tokenRecepcionA),
                        "/api/v1/usuarios/" + cuenta);
                afirmar403(ejecutar(post("/api/v1/usuarios/" + cuenta + "/activar"), tokenRecepcionA),
                        "/api/v1/usuarios/" + cuenta + "/activar");
            }
            default -> throw new IllegalArgumentException("Familia sin sonda en estas pruebas: " + familia);
        }

        afirmarQueNadaCambio("familia " + familia);
        assertThat(usuarioRepository.listarPorOrganizacion(organizacionA.getId()))
                .as("ninguna operación de la familia %s puede crear cuentas en el tenant del token",
                        familia)
                .isEmpty();
    }

    @Test
    @DisplayName("Un MEDICO no puede mutar aunque sea de su tenant: la escritura queda intacta")
    void medicoNoPuedeMutarYElRecursoQuedaIntacto() throws Exception {
        ejecutar(put("/api/v1/medicos/" + medicoA.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content(cuerpoMedico(consultorioA.getId().toString(), "Dra. Intrusa")), tokenMedicoA)
                .andExpect(status().isForbidden());

        ejecutar(delete("/api/v1/consultorios/" + consultorioA.getId()), tokenMedicoA)
                .andExpect(status().isForbidden());

        assertThat(medicoRepository.findById(medicoA.getId()).orElseThrow().getNombre())
                .as("una escritura rechazada no debe modificar el recurso")
                .isEqualTo("Dra. Alfa");
        assertThat(consultorioRepository.findById(consultorioA.getId()).orElseThrow().isActivo())
                .as("una baja rechazada no debe desactivar el recurso")
                .isTrue();
    }

    // ------------------------------------------------------------------
    // Citas: las celdas de la matriz y la propiedad de la agenda
    // ------------------------------------------------------------------

    /**
     * Siembra el vínculo entre la cuenta del token {@code MEDICO} y el médico A.
     *
     * <p>Es el dato del que depende la segunda capa: el {@code sub} del token es el
     * {@code auth_user_id} de la cuenta, y el médico del que responde sale de {@code usuario.medico_id}.
     * Sin esta fila, la cuenta es un médico sin agenda y las rutas de citas responden {@code 403}.</p>
     */
    private void sembrarVinculoDelMedicoA() {
        usuarioRepository.save(new Usuario(organizacionA, medicoA, "Dra. Alfa", null,
                "medico.alfa@example.com", RolUsuario.MEDICO,
                UUID.fromString(ClaveRsaDePrueba.ID_USUARIO)));
    }

    /**
     * Ejerce las seis celdas de citas con el token indicado: alta, agenda, consulta, cambio de estado,
     * cancelación y reprogramación, cada una con su código de éxito y sobre el médico sembrado.
     *
     * @param token             token del rol que se quiere ejercer
     * @param categoriaEsperada categoría que la fila de la cancelación debe registrar, tomada del rol
     * @throws Exception si una aserción de MockMvc falla
     */
    private void ejercerLasSeisCeldasDeCitas(String token, String categoriaEsperada)
            throws Exception {
        String rutaAlta = "/api/v1/organizaciones/" + organizacionA.getId() + "/citas";
        String rutaAgenda = "/api/v1/medicos/" + medicoA.getId() + "/citas";
        sembrarHorarioDelMedicoA();

        String primera = idDe(ejecutar(post(rutaAlta)
                .contentType(MediaType.APPLICATION_JSON)
                .content(cuerpoDeAltaDeCita(medicoA.getId(), 9, 0)), token)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.medicoId").value(medicoA.getId().toString()))
                .andReturn());

        ejecutar(get(rutaAgenda)
                .param("desde", fechaDeCita(0, 0).minusDays(1).toString())
                .param("hasta", fechaDeCita(0, 0).plusDays(1).toString()), token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", org.hamcrest.Matchers.hasItem(primera)));

        ejecutar(get("/api/v1/citas/" + primera), token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("SIN_CONFIRMAR"));

        ejecutar(patch("/api/v1/citas/" + primera + "/estado")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"estado\":\"CONFIRMADA\"}"), token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("CONFIRMADA"));

        String segunda = idDe(ejecutar(post(rutaAlta)
                .contentType(MediaType.APPLICATION_JSON)
                .content(cuerpoDeAltaDeCita(medicoA.getId(), 10, 0)), token)
                .andExpect(status().isCreated())
                .andReturn());
        ejecutar(post("/api/v1/citas/" + segunda + "/cancelar")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"motivo\":\"La paciente reprogramó por viaje\"}"), token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("CANCELADA"))
                .andExpect(jsonPath("$.canceladaPor").value(categoriaEsperada));

        ejecutar(post("/api/v1/citas/" + primera + "/reprogramar")
                .contentType(MediaType.APPLICATION_JSON)
                .content(cuerpoDeReprogramacionDeCita(9, 30)), token)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.citaOrigenId").value(primera));
    }

    /**
     * Las cuatro celdas de citas del rol {@code MEDICO}: agenda la suya propia, lee su agenda, consulta
     * la cita por id y registra la atención. La cancelación y la reprogramación las corta la cadena; el
     * estado que no es la atención lo rechaza el servicio con su propio motivo.
     *
     * @throws Exception si una aserción de MockMvc falla
     */
    @Test
    @DisplayName("MEDICO con vínculo lee su agenda y registra la atención de su propia cita")
    void medicoRegistraLaAtencionDeSuPropiaAgendaDeCitas() throws Exception {
        sembrarVinculoDelMedicoA();
        sembrarHorarioDelMedicoA();
        String rutaAlta = "/api/v1/organizaciones/" + organizacionA.getId() + "/citas";
        String rutaAgenda = "/api/v1/medicos/" + medicoA.getId() + "/citas";

        String primera = idDe(ejecutar(post(rutaAlta)
                .contentType(MediaType.APPLICATION_JSON)
                .content(cuerpoDeAltaDeCita(medicoA.getId(), 9, 0)), tokenAdminA)
                .andExpect(status().isCreated())
                .andReturn());
        String segunda = idDe(ejecutar(post(rutaAlta)
                .contentType(MediaType.APPLICATION_JSON)
                .content(cuerpoDeAltaDeCita(medicoA.getId(), 10, 0)), tokenAdminA)
                .andExpect(status().isCreated())
                .andReturn());
        // La atención se registra sobre una cita cuyo inicio ya pasó: el alta por HTTP la crearía en el
        // futuro, que es justo lo que la regla del cambio de estado impide atender.
        String yaEmpezada = sembrarCitaYaEmpezada(organizacionA, pacienteA, medicoA, consultorioA);
        ejecutar(patch("/api/v1/citas/" + primera + "/estado")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"estado\":\"CONFIRMADA\"}"), tokenAdminA)
                .andExpect(status().isOk());

        ejecutar(get(rutaAgenda)
                .param("desde", fechaDeCita(0, 0).minusDays(1).toString())
                .param("hasta", fechaDeCita(0, 0).plusDays(1).toString()), tokenMedicoA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", org.hamcrest.Matchers.hasItem(primera)));
        ejecutar(get("/api/v1/citas/" + primera), tokenMedicoA)
                .andExpect(status().isOk());
        ejecutar(patch("/api/v1/citas/" + yaEmpezada + "/estado")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"estado\":\"ATENDIDA\"}"), tokenMedicoA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("ATENDIDA"));
        ejecutar(patch("/api/v1/citas/" + segunda + "/estado")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"estado\":\"NO_ASISTIO\"}"), tokenMedicoA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("NO_ASISTIO"));

        afirmar403DeRol(ejecutar(patch("/api/v1/citas/" + segunda + "/estado")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"estado\":\"CONFIRMADA\"}"), tokenMedicoA),
                "/api/v1/citas/" + segunda + "/estado", "CONFIRMADA");
        afirmar403(ejecutar(post("/api/v1/citas/" + primera + "/cancelar")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"motivo\":\"La paciente reprogramó por viaje\"}"), tokenMedicoA),
                "/api/v1/citas/" + primera + "/cancelar");
        afirmar403(ejecutar(post("/api/v1/citas/" + segunda + "/reprogramar")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpoDeReprogramacionDeCita(9, 30)), tokenMedicoA),
                "/api/v1/citas/" + segunda + "/reprogramar");
        // El alta sobre su propia agenda sí llega al servicio y lo autoriza: el médico agenda su propia
        // consulta igual que recepción, `exigirAgendaPropia` solo corta cuando el médico del cuerpo es
        // otro (ver `medicoNoOperaLaAgendaDeOtroMedico`).
        ejecutar(post(rutaAlta)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpoDeAltaDeCita(medicoA.getId(), 10, 30)), tokenMedicoA)
                .andExpect(status().isCreated());
    }

    /**
     * Afirma el {@code 403} del rol: mismo contrato de error que el resto, con el motivo que nombra el
     * estado pedido y los dos que el rol sí registra.
     *
     * @param resultado resultado de la petición
     * @param ruta      ruta esperada en el campo {@code ruta} del cuerpo
     * @param estado    estado que el cuerpo pidió
     * @throws Exception si una aserción de MockMvc falla
     */
    private static void afirmar403DeRol(ResultActions resultado, String ruta, String estado)
            throws Exception {
        resultado.andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.codigo").value(403))
                .andExpect(jsonPath("$.error").value("Forbidden"))
                .andExpect(jsonPath("$.mensaje", org.hamcrest.Matchers.allOf(
                        org.hamcrest.Matchers.containsString("solo registra la atención"),
                        org.hamcrest.Matchers.containsString("ATENDIDA"),
                        org.hamcrest.Matchers.containsString(estado))))
                .andExpect(jsonPath("$.ruta").value(ruta));
    }

    /**
     * Las seis celdas de citas con el rol {@code RECEPCIONISTA}: opera la agenda completa de su
     * organización sin vínculo con ningún médico.
     *
     * @throws Exception si una aserción de MockMvc falla
     */
    @Test
    @DisplayName("RECEPCIONISTA opera las seis celdas de la agenda completa")
    void recepcionOperaLaAgendaDeCitas() throws Exception {
        ejercerLasSeisCeldasDeCitas(tokenRecepcionA, ROL_RECEPCIONISTA);
    }

    /**
     * La segunda capa sobre la agenda de un colega: la agenda, la consulta por id, el cambio de estado y
     * ahora también el alta responden {@code 403} con el motivo de propiedad cuando el médico del cuerpo
     * o del vínculo es otro médico —la ruta ya autoriza a MEDICO, así que es {@code exigirAgendaPropia}
     * quien corta—, y la cita ajena queda intacta. La cancelación y la reprogramación ni siquiera llegan
     * al servicio: las corta la cadena con su {@code 403} genérico. El de propiedad lleva su motivo de
     * negocio, así que no se afirma con {@link #afirmar403(ResultActions, String)}.
     *
     * @throws Exception si una aserción de MockMvc falla
     */
    @Test
    @DisplayName("MEDICO no opera la agenda de otro médico de su organización")
    void medicoNoOperaLaAgendaDeOtroMedico() throws Exception {
        sembrarVinculoDelMedicoA();
        Medico colega = medicoRepository.save(new Medico(organizacionA, consultorioA, "Dr. Alfa Dos",
                "Cardiología", "33333333", "+52 55 0000 0044", new BigDecimal("500.00")));
        medicoConsultorioRepository.save(new MedicoConsultorio(colega, consultorioA, organizacionA));
        ejecutar(post("/api/v1/medicos/" + colega.getId() + "/horarios")
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUERPO_HORARIO_NUEVO), tokenAdminA)
                .andExpect(status().isCreated());
        String rutaAlta = "/api/v1/organizaciones/" + organizacionA.getId() + "/citas";
        String citaAjena = idDe(ejecutar(post(rutaAlta)
                .contentType(MediaType.APPLICATION_JSON)
                .content(cuerpoDeAltaDeCita(colega.getId(), 9, 0)), tokenAdminA)
                .andExpect(status().isCreated())
                .andReturn());

        afirmar403DePropiedad(ejecutar(get("/api/v1/medicos/" + colega.getId() + "/citas")
                        .param("desde", fechaDeCita(0, 0).minusDays(1).toString())
                        .param("hasta", fechaDeCita(0, 0).plusDays(1).toString()), tokenMedicoA),
                "/api/v1/medicos/" + colega.getId() + "/citas", "su propia agenda");
        afirmar403DePropiedad(ejecutar(get("/api/v1/citas/" + citaAjena), tokenMedicoA),
                "/api/v1/citas/" + citaAjena, "su propia agenda");
        afirmar403DePropiedad(ejecutar(patch("/api/v1/citas/" + citaAjena + "/estado")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"estado\":\"CONFIRMADA\"}"), tokenMedicoA),
                "/api/v1/citas/" + citaAjena + "/estado", "su propia agenda");
        afirmar403(ejecutar(post("/api/v1/citas/" + citaAjena + "/cancelar")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"motivo\":\"La paciente reprogramó por viaje\"}"), tokenMedicoA),
                "/api/v1/citas/" + citaAjena + "/cancelar");
        afirmar403(ejecutar(post("/api/v1/citas/" + citaAjena + "/reprogramar")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpoDeReprogramacionDeCita(9, 30)), tokenMedicoA),
                "/api/v1/citas/" + citaAjena + "/reprogramar");
        afirmar403DePropiedad(ejecutar(post(rutaAlta)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpoDeAltaDeCita(colega.getId(), 10, 30)), tokenMedicoA),
                rutaAlta, "su propia agenda");

        ejecutar(get("/api/v1/citas/" + citaAjena), tokenAdminA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("SIN_CONFIRMAR"));
    }

    /**
     * El defecto que esta prueba cierra: un token {@code MEDICO} que no trae el claim {@code medicoId} —lo
     * que el emisor de staging no confirma todavía que emita— opera <strong>su propia</strong> agenda porque
     * el médico del actor se resuelve desde el vínculo {@code usuario.medico_id} de la organización. Antes
     * del componente compartido, horarios y consultorios comparaban solo el claim y respondían {@code 403}
     * sobre la agenda del propio médico: negaban de más. La propiedad sigue vigente con la misma precedencia,
     * así que la agenda de un colega —y la de quien no tiene ni claim ni vínculo— sigue siendo {@code 403}
     * con su motivo.
     *
     * @throws Exception si una aserción de MockMvc falla
     */
    @Test
    @DisplayName("MEDICO sin claim del token y con vínculo opera su agenda de horarios y sus consultorios")
    void medicoSinClaimConVinculoOperaSuPropiaAgendaDeHorariosYConsultorios() throws Exception {
        sembrarVinculoDelMedicoA();
        Medico colega = medicoRepository.save(new Medico(organizacionA, consultorioA, "Dr. Alfa Dos",
                "Cardiología", "33333333", "+52 55 0000 0045", new BigDecimal("500.00")));
        medicoConsultorioRepository.save(new MedicoConsultorio(colega, consultorioA, organizacionA));
        String rutaHorarios = "/api/v1/medicos/" + medicoA.getId() + "/horarios";

        String horarioCreado = idDe(ejecutar(post(rutaHorarios)
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUERPO_HORARIO_DE_UNA_HORA), tokenMedicoA)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.medicoId").value(medicoA.getId().toString()))
                .andReturn());
        ejecutar(get(rutaHorarios), tokenMedicoA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", org.hamcrest.Matchers.hasItem(horarioCreado)));

        ejecutar(get("/api/v1/medicos/" + medicoA.getId() + "/consultorios"), tokenMedicoA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(consultorioA.getId().toString()));

        String rutaHorariosDelColega = "/api/v1/medicos/" + colega.getId() + "/horarios";
        afirmar403DePropiedad(ejecutar(get(rutaHorariosDelColega), tokenMedicoA),
                rutaHorariosDelColega, "horarios de su propia agenda");
        String rutaConsultoriosDelColega = "/api/v1/medicos/" + colega.getId() + "/consultorios";
        afirmar403DePropiedad(ejecutar(get(rutaConsultoriosDelColega), tokenMedicoA),
                rutaConsultoriosDelColega, "consultorios de su propia agenda");

        ejecutar(get(rutaHorarios), tokenAdminA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", org.hamcrest.Matchers.hasItem(horarioCreado)));
    }

    /**
     * Una cuenta {@code MEDICO} sin médico asociado responde {@code 403} con su propio motivo: no se
     * concede la agenda de nadie por omisión ni se convierte el caso en un {@code 500}.
     *
     * @throws Exception si una aserción de MockMvc falla
     */
    @Test
    @DisplayName("MEDICO sin vínculo recibe 403 con el motivo del vínculo")
    void medicoSinVinculoNoOperaLaAgenda() throws Exception {
        String rutaAgenda = "/api/v1/medicos/" + medicoA.getId() + "/citas";

        afirmar403DePropiedad(ejecutar(get(rutaAgenda)
                        .param("desde", fechaDeCita(0, 0).minusDays(1).toString())
                        .param("hasta", fechaDeCita(0, 0).plusDays(1).toString()), tokenMedicoA),
                rutaAgenda, "vinculada");
    }

    /**
     * La hora de la clínica, y no la del instante en UTC, es la que decide si una cita cae en el bloque:
     * una cita de las 09:00 locales con un bloque de 09:00 a 10:00 se acepta, y una de las 11:00 con ese
     * mismo bloque sigue rechazándose porque el extremo superior no entra. El instante guardado es el que
     * envió el cliente, no una hora reinterpretada.
     *
     * @throws Exception si una aserción de MockMvc falla
     */
    @Test
    @DisplayName("la agenda interpreta la franja en la hora de la clínica: 09:00 entra y 11:00 no")
    void laAgendaInterpretaLaFranjaEnLaHoraDeLaClinica() throws Exception {
        sembrarHorarioDelMedicoA(CUERPO_HORARIO_DE_UNA_HORA);
        String rutaAlta = "/api/v1/organizaciones/" + organizacionA.getId() + "/citas";
        var enElBloque = fechaDeCita(9, 0);

        var creada = ejecutar(post(rutaAlta)
                .contentType(MediaType.APPLICATION_JSON)
                .content(cuerpoDeAltaDeCita(medicoA.getId(), 9, 0)), tokenAdminA)
                .andExpect(status().isCreated())
                .andReturn();

        assertThat(OffsetDateTime.parse(JsonPath.read(creada.getResponse().getContentAsString(),
                "$.fechaHora")).toInstant())
                .as("el instante guardado es el que envió el cliente: la conversión solo busca el bloque")
                .isEqualTo(enElBloque.toInstant());

        ejecutar(post(rutaAlta)
                .contentType(MediaType.APPLICATION_JSON)
                .content(cuerpoDeAltaDeCita(medicoA.getId(), 11, 0)), tokenAdminA)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.codigo").value(400))
                .andExpect(jsonPath("$.mensaje",
                        org.hamcrest.Matchers.containsString("ningún bloque de horario")));
    }

    /**
     * El claim {@code medicoId} del token manda: una cuenta {@code MEDICO} con ese claim opera su agenda
     * aunque no tenga fila en {@code usuario}, que es el caso de una cuenta creada fuera de esta base.
     *
     * @throws Exception si una aserción de MockMvc falla
     */
    @Test
    @DisplayName("MEDICO con el claim medicoId del token opera su agenda sin vínculo en la base")
    void medicoConClaimDelTokenOperaSuAgendaSinVinculoEnLaBase() throws Exception {
        String tokenConClaim = ClaveRsaDePrueba.token()
                .conRol(ROL_MEDICO)
                .conInquilino(organizacionA.getId().toString())
                .conMedico(medicoA.getId().toString())
                .compactar();
        sembrarHorarioDelMedicoA();
        String rutaAlta = "/api/v1/organizaciones/" + organizacionA.getId() + "/citas";
        String cita = idDe(ejecutar(post(rutaAlta)
                .contentType(MediaType.APPLICATION_JSON)
                .content(cuerpoDeAltaDeCita(medicoA.getId(), 9, 0)), tokenAdminA)
                .andExpect(status().isCreated())
                .andReturn());

        ejecutar(get("/api/v1/medicos/" + medicoA.getId() + "/citas")
                .param("desde", fechaDeCita(0, 0).minusDays(1).toString())
                .param("hasta", fechaDeCita(0, 0).plusDays(1).toString()), tokenConClaim)
                .andExpect(status().isOk());

        ejecutar(patch("/api/v1/citas/" + cita + "/estado")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"estado\":\"NO_ASISTIO\"}"), tokenConClaim)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("NO_ASISTIO"));
    }

    /**
     * Cuerpo del alta de una cita: paciente, consultorio y organización salen del sembrado, y el médico y
     * la hora cambian para que dos citas del mismo médico no se solapen.
     *
     * @param medicoId médico que atiende
     * @param hora     hora de inicio, dentro del bloque sembrado (09:00–11:00)
     * @param minuto   minuto de inicio
     * @return cuerpo JSON de la petición
     */
    private String cuerpoDeAltaDeCita(UUID medicoId, int hora, int minuto) {
        return """
                {"pacienteId":"%s","medicoId":"%s","consultorioId":"%s","fechaHora":"%s","motivo":"Revisión de control"}
                """.formatted(pacienteA.getId(), medicoId, consultorioA.getId(),
                fechaDeCita(hora, minuto));
    }

    /**
     * Cuerpo de la reprogramación: el consultorio, para que el médico, el paciente y el motivo se copien
     * de la cita original.
     *
     * @param hora   hora de la cita nueva, dentro del bloque sembrado
     * @param minuto minuto de la cita nueva
     * @return cuerpo JSON de la petición
     */
    private String cuerpoDeReprogramacionDeCita(int hora, int minuto) {
        return """
                {"fechaHora":"%s","consultorioId":"%s"}
                """.formatted(fechaDeCita(hora, minuto), consultorioA.getId());
    }

    /**
     * Instante futuro dentro del bloque de {@link #CUERPO_HORARIO_NUEVO} —miércoles de 09:00 a 11:00—,
     * calculado desde el reloj para que la prueba no caduque pero siempre a partir de la zona declarada de la
     * clínica: el mismo miércoles a la misma hora local, en cualquier máquina. Se envía con el desplazamiento
     * de la clínica porque es la hora con la que se agenda: el servicio la interpreta en la zona configurada
     * para buscar el bloque, y guarda el mismo instante.
     *
     * @param hora   hora local del inicio
     * @param minuto minuto local del inicio
     * @return el inicio de la cita, con desplazamiento explícito de la zona de la clínica
     */
    private static OffsetDateTime fechaDeCita(int hora, int minuto) {
        return LocalDate.now(ZONA_DE_LA_CLINICA)
                .with(TemporalAdjusters.next(DayOfWeek.WEDNESDAY))
                .atTime(hora, minuto)
                .atZone(ZONA_DE_LA_CLINICA)
                .toOffsetDateTime();
    }

    /**
     * Miércoles anterior en la zona de la clínica: {@code previous} exige un día anterior a hoy, así que el
     * instante ya pasó aunque la corrida caiga en miércoles.
     *
     * @param hora   hora de inicio
     * @param minuto minuto de inicio
     * @return instante de inicio en el pasado
     */
    private static OffsetDateTime fechaDeLaCitaYaEmpezada(int hora, int minuto) {
        return LocalDate.now(ZONA_DE_LA_CLINICA)
                .with(TemporalAdjusters.previous(DayOfWeek.WEDNESDAY))
                .atTime(hora, minuto)
                .atZone(ZONA_DE_LA_CLINICA)
                .toOffsetDateTime();
    }

    /**
     * Afirma el {@code 403} de propiedad: mismo contrato de error que el resto, con el motivo de negocio
     * del vínculo o de la agenda ajena y sin datos de la cita rechazada.
     *
     * @param resultado resultado de la petición
     * @param ruta      ruta esperada en el campo {@code ruta} del cuerpo
     * @param motivo    fragmento que el mensaje debe contener
     * @throws Exception si una aserción de MockMvc falla
     */
    private static void afirmar403DePropiedad(ResultActions resultado, String ruta, String motivo)
            throws Exception {
        resultado.andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.codigo").value(403))
                .andExpect(jsonPath("$.error").value("Forbidden"))
                .andExpect(jsonPath("$.mensaje", org.hamcrest.Matchers.containsString(motivo)))
                .andExpect(jsonPath("$.ruta").value(ruta));
    }

    // ------------------------------------------------------------------
    // Expediente: las siete celdas de la matriz y el aislamiento de la nota
    // ------------------------------------------------------------------

    // Las citas que llegan a ATENDIDA se siembran por repositorio con el inicio en el pasado: el alta por
    // HTTP exige fecha futura y una cita futura no se puede atender. El cambio de estado que las deja
    // atendidas sí se ejerce por HTTP. Las notas de los casos de aislamiento también van por repositorio,
    // porque lo que se ejerce ahí es la lectura y la escritura de una nota que ya existe.

    /**
     * Las siete celdas del expediente con el rol que las escribe: alta sobre la cita atendida, las tres
     * lecturas, la edición del borrador, el cierre y la corrección. La corrección es una fila nueva, así
     * que el original conserva el contenido que tenía al cerrarse.
     *
     * @throws Exception si una aserción de MockMvc falla
     */
    @Test
    @DisplayName("MEDICO escribe, edita, cierra y corrige el expediente de su propia cita: las siete celdas")
    void medicoOperaLasSieteCeldasDelExpedienteDeSuPropiaCita() throws Exception {
        sembrarVinculoDelMedicoA();
        sembrarHorarioDe(medicoA, tokenAdminA);
        String cita = sembrarCitaAtendida(organizacionA, pacienteA, medicoA, consultorioA, tokenAdminA);
        String rutaDeLaCita = "/api/v1/citas/" + cita + "/notas";

        // 1. POST /citas/{citaId}/notas — el autor sale del token y la cita del path.
        String nota = idDe(ejecutar(post(rutaDeLaCita)
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUERPO_DE_LA_NOTA), tokenMedicoA)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.citaId").value(cita))
                .andExpect(jsonPath("$.pacienteId").value(pacienteA.getId().toString()))
                .andExpect(jsonPath("$.contenido").value(CONTENIDO_DE_LA_NOTA))
                .andExpect(jsonPath("$.cerradaEn").isEmpty())
                .andExpect(jsonPath("$.correccionDe").isEmpty())
                .andReturn());

        // 2. GET /citas/{citaId}/notas
        ejecutar(get(rutaDeLaCita), tokenMedicoA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", org.hamcrest.Matchers.hasItem(nota)));

        // 3. GET /notas/{id}
        ejecutar(get("/api/v1/notas/" + nota), tokenMedicoA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(nota))
                .andExpect(jsonPath("$.contenido").value(CONTENIDO_DE_LA_NOTA));

        // 4. GET /pacientes/{pacienteId}/notas — el expediente del paciente de la cita.
        ejecutar(expedienteDe(pacienteA), tokenMedicoA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", org.hamcrest.Matchers.hasItem(nota)));

        // 5. PUT /notas/{id} — solo el borrador se edita.
        ejecutar(put("/api/v1/notas/" + nota)
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUERPO_DE_LA_NOTA_EDITADA), tokenMedicoA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.contenido").value(CONTENIDO_DE_LA_NOTA_EDITADA))
                .andExpect(jsonPath("$.cerradaEn").isEmpty());

        // 6. POST /notas/{id}/cerrar
        ejecutar(post("/api/v1/notas/" + nota + "/cerrar"), tokenMedicoA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cerradaEn").isNotEmpty());

        // 7. POST /notas/{id}/correcciones — fila nueva enlazada, sin cita propia y en borrador.
        String correccion = idDe(ejecutar(post("/api/v1/notas/" + nota + "/correcciones")
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUERPO_DE_LA_CORRECCION), tokenMedicoA)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.correccionDe").value(nota))
                .andExpect(jsonPath("$.citaId").value(cita))
                .andExpect(jsonPath("$.contenido").value(CONTENIDO_DE_LA_CORRECCION))
                .andExpect(jsonPath("$.cerradaEn").isEmpty())
                .andReturn());

        // El original cerrado no se reescribe: conserva el contenido editado y su marca de cierre.
        ejecutar(get("/api/v1/notas/" + nota), tokenMedicoA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.contenido").value(CONTENIDO_DE_LA_NOTA_EDITADA))
                .andExpect(jsonPath("$.cerradaEn").isNotEmpty())
                .andExpect(jsonPath("$.correccionDe").isEmpty());
        ejecutar(get(rutaDeLaCita), tokenMedicoA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
        assertThat(correccion).isNotEqualTo(nota);
    }

    /**
     * Las cuatro celdas de la receta estructurada con el rol que las escribe: alta sobre la nota
     * propia en borrador, lectura, suspensión y reactivación, estas dos últimas idempotentes.
     *
     * @throws Exception si una aserción de MockMvc falla
     */
    @Test
    @DisplayName("MEDICO agrega, lee, suspende y reactiva un medicamento de la receta de su propia nota: las cuatro celdas")
    void medicoOperaLasCuatroCeldasDeLaRecetaDeSuPropiaNota() throws Exception {
        sembrarVinculoDelMedicoA();
        sembrarHorarioDe(medicoA, tokenAdminA);
        String cita = sembrarCitaAtendida(organizacionA, pacienteA, medicoA, consultorioA, tokenAdminA);
        String nota = idDe(ejecutar(post("/api/v1/citas/" + cita + "/notas")
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUERPO_DE_LA_NOTA), tokenMedicoA)
                .andExpect(status().isCreated())
                .andReturn());
        String rutaDeLaReceta = "/api/v1/notas/" + nota + "/prescripciones";

        // 1. POST /notas/{notaId}/prescripciones
        String prescripcion = idDe(ejecutar(post(rutaDeLaReceta)
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUERPO_DE_LA_PRESCRIPCION), tokenMedicoA)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.notaConsultaId").value(nota))
                .andExpect(jsonPath("$.medicamento").value("Naproxeno"))
                .andExpect(jsonPath("$.activo").value(true))
                .andReturn());

        // 2. GET /notas/{notaId}/prescripciones
        ejecutar(get(rutaDeLaReceta), tokenMedicoA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", org.hamcrest.Matchers.hasItem(prescripcion)));

        // 3. POST /prescripciones/{id}/suspender — idempotente
        ejecutar(post("/api/v1/prescripciones/" + prescripcion + "/suspender"), tokenMedicoA)
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
        ejecutar(post("/api/v1/prescripciones/" + prescripcion + "/suspender"), tokenMedicoA)
                .andExpect(status().isNoContent());
        ejecutar(get(rutaDeLaReceta), tokenMedicoA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == '" + prescripcion + "')].activo",
                        org.hamcrest.Matchers.contains(false)));

        // 4. POST /prescripciones/{id}/reactivar — idempotente
        ejecutar(post("/api/v1/prescripciones/" + prescripcion + "/reactivar"), tokenMedicoA)
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
        ejecutar(post("/api/v1/prescripciones/" + prescripcion + "/reactivar"), tokenMedicoA)
                .andExpect(status().isNoContent());
        ejecutar(get(rutaDeLaReceta), tokenMedicoA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id == '" + prescripcion + "')].activo",
                        org.hamcrest.Matchers.contains(true)));
    }

    /**
     * La única celda de la retención, y es la inversa del resto del expediente: aquí es
     * {@code ADMIN} quien entra —decidir qué hacer con un expediente vencido es administrativo, no
     * clínico— y {@code MEDICO}, {@code RECEPCIONISTA} y {@code PACIENTE} quienes reciben 403
     * ({@link #celdasDenegadas()}). Sin datos vencidos sembrados en esta organización, la lista
     * vacía ya prueba que el rol no es lo que bloquea la ruta; la lógica de qué cuenta como vencido
     * se prueba en {@code NotaConsultaRepositoryTest}.
     *
     * @throws Exception si una aserción de MockMvc falla
     */
    @Test
    @DisplayName("ADMIN consulta los candidatos a purga de su propia organización")
    void adminConsultaLosCandidatosAPurgaDeSuPropiaOrganizacion() throws Exception {
        ejecutar(get("/api/v1/retencion/candidatos-a-purga"), tokenAdminA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray());
    }

    /**
     * S7: el expediente es exclusivo del médico también para leerlo —confidencialidad clínica,
     * NOM-004—, así que ADMIN recibe 403 en las siete celdas. Las cuatro escrituras las corta la
     * cadena igual que antes, y las verificaciones de que la nota no cambió se hacen con el médico de
     * la cita, que sí puede leerla.
     *
     * @throws Exception si una aserción de MockMvc falla
     */
    @Test
    @DisplayName("ADMIN no accede al expediente: ni lo lee ni lo escribe")
    void adminNoAccedeAlExpediente() throws Exception {
        Usuario autora = sembrarCuentaDelMedico(organizacionA, medicoA);
        sembrarHorarioDe(medicoA, tokenAdminA);
        String cita = sembrarCitaAtendida(organizacionA, pacienteA, medicoA, consultorioA, tokenAdminA);
        String rutaDeLaCita = "/api/v1/citas/" + cita + "/notas";
        String rutaDeLaNota = "/api/v1/notas/";
        String nota = sembrarNotaDeLaCita(cita, autora);
        String tokenMedicoA = tokenMedicoDeSuAgenda();

        // Las tres lecturas del expediente: la cita, la nota por id y el paciente.
        afirmar403(ejecutar(get(rutaDeLaCita), tokenAdminA), rutaDeLaCita);
        afirmar403(ejecutar(get(rutaDeLaNota + nota), tokenAdminA), rutaDeLaNota + nota);
        afirmar403(ejecutar(expedienteDe(pacienteA), tokenAdminA),
                "/api/v1/pacientes/" + pacienteA.getId() + "/notas");

        // Las cuatro escrituras: el mismo 403 de rol.
        afirmar403(ejecutar(post(rutaDeLaCita)
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUERPO_DE_LA_NOTA), tokenAdminA), rutaDeLaCita);
        afirmar403(ejecutar(put(rutaDeLaNota + nota)
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUERPO_DE_LA_NOTA_EDITADA), tokenAdminA), rutaDeLaNota + nota);
        afirmar403(ejecutar(post(rutaDeLaNota + nota + "/cerrar"), tokenAdminA),
                rutaDeLaNota + nota + "/cerrar");
        afirmar403(ejecutar(post(rutaDeLaNota + nota + "/correcciones")
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUERPO_DE_LA_CORRECCION), tokenAdminA),
                rutaDeLaNota + nota + "/correcciones");

        // Ninguna de las siete dejó rastro: sigue siendo un borrador con su contenido y sin corrección.
        ejecutar(get(rutaDeLaNota + nota), tokenMedicoA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.contenido").value(CONTENIDO_DE_LA_NOTA))
                .andExpect(jsonPath("$.cerradaEn").isEmpty());
        ejecutar(get(rutaDeLaCita), tokenMedicoA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
    }

    /**
     * Una nota de otra organización no existe para este tenant: el 404 sale del {@code WHERE} de la
     * consulta y llega antes que la propiedad de la cita, así que un médico tampoco la lee ni la escribe
     * desde su propia clínica.
     *
     * @throws Exception si una aserción de MockMvc falla
     */
    @Test
    @DisplayName("La nota de otra organización responde 404: ni se lee ni se escribe desde el tenant ajeno")
    void laNotaDeOtraOrganizacionResponde404() throws Exception {
        Usuario autoraB = sembrarCuentaDelMedico(organizacionB, medicoB);
        sembrarHorarioDe(medicoB, tokenAdminB);
        String citaB = sembrarCitaAtendida(organizacionB, pacienteB, medicoB, consultorioB, tokenAdminB);
        String notaB = sembrarNotaDeLaCita(citaB, autoraB);
        String rutaDeLasNotasB = "/api/v1/citas/" + citaB + "/notas";
        String rutaDeLaNotaB = "/api/v1/notas/" + notaB;
        String tokenMedicoA = tokenMedicoDeSuAgenda();
        String tokenMedicoB = tokenMedicoDeSuAgendaB();

        // El médico de A no lee ni escribe la nota de la cita de otra organización.
        afirmar404(ejecutar(get(rutaDeLaNotaB), tokenMedicoA), rutaDeLaNotaB, "NotaConsulta",
                UUID.fromString(notaB));
        afirmar404(ejecutar(put(rutaDeLaNotaB)
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUERPO_DE_LA_NOTA_EDITADA), tokenMedicoA), rutaDeLaNotaB, "NotaConsulta",
                UUID.fromString(notaB));
        afirmar404(ejecutar(post(rutaDeLaNotaB + "/cerrar"), tokenMedicoA), rutaDeLaNotaB + "/cerrar",
                "NotaConsulta", UUID.fromString(notaB));
        afirmar404(ejecutar(post(rutaDeLaNotaB + "/correcciones")
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUERPO_DE_LA_CORRECCION), tokenMedicoA), rutaDeLaNotaB + "/correcciones",
                "NotaConsulta", UUID.fromString(notaB));
        afirmar404(ejecutar(post(rutaDeLasNotasB)
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUERPO_DE_LA_NOTA), tokenMedicoA), rutaDeLasNotasB, "Cita",
                UUID.fromString(citaB));

        // La nota de B quedó intacta y sin correcciones: ni el contenido ni el cierre se movieron.
        ejecutar(get(rutaDeLaNotaB), tokenMedicoB)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.contenido").value(CONTENIDO_DE_LA_NOTA))
                .andExpect(jsonPath("$.cerradaEn").isEmpty());
        ejecutar(get(rutaDeLasNotasB), tokenMedicoB)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
    }

    /**
     * La corrección no lleva organización propia: la hereda de su original, que llega por
     * {@code correccion_de}. Por eso solo se alcanza desde la clínica del original, y desde otra responde
     * el mismo 404 que una nota inexistente.
     *
     * @throws Exception si una aserción de MockMvc falla
     */
    @Test
    @DisplayName("La corrección hereda la organización de su original y no se alcanza desde otra")
    void laCorreccionHeredaLaOrganizacionDeSuOriginal() throws Exception {
        Usuario autoraB = sembrarCuentaDelMedico(organizacionB, medicoB);
        sembrarHorarioDe(medicoB, tokenAdminB);
        String citaB = sembrarCitaAtendida(organizacionB, pacienteB, medicoB, consultorioB, tokenAdminB);
        String originalB = sembrarNotaCerradaDeLaCita(citaB, autoraB);
        String correccionB = sembrarCorreccionDeLaNota(originalB, autoraB);
        String rutaDeLaCorreccionB = "/api/v1/notas/" + correccionB;
        String tokenMedicoA = tokenMedicoDeSuAgenda();
        String tokenMedicoB = tokenMedicoDeSuAgendaB();

        // Desde su organización la corrección se lee y declara la cita y el paciente de la original.
        ejecutar(get(rutaDeLaCorreccionB), tokenMedicoB)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.correccionDe").value(originalB))
                .andExpect(jsonPath("$.citaId").value(citaB))
                .andExpect(jsonPath("$.pacienteId").value(pacienteB.getId().toString()));

        // Desde A la corrección no existe: no se lee, ni se edita, ni se cierra, ni se corrige.
        afirmar404(ejecutar(get(rutaDeLaCorreccionB), tokenMedicoA), rutaDeLaCorreccionB,
                "NotaConsulta", UUID.fromString(correccionB));
        afirmar404(ejecutar(put(rutaDeLaCorreccionB)
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUERPO_DE_LA_NOTA_EDITADA), tokenMedicoA), rutaDeLaCorreccionB,
                "NotaConsulta", UUID.fromString(correccionB));
        afirmar404(ejecutar(post(rutaDeLaCorreccionB + "/cerrar"), tokenMedicoA),
                rutaDeLaCorreccionB + "/cerrar", "NotaConsulta", UUID.fromString(correccionB));
        afirmar404(ejecutar(post(rutaDeLaCorreccionB + "/correcciones")
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUERPO_DE_LA_CORRECCION), tokenMedicoA),
                rutaDeLaCorreccionB + "/correcciones", "NotaConsulta", UUID.fromString(correccionB));

        // La cadena del original sigue con dos filas y la corrección sin cerrar.
        ejecutar(get("/api/v1/citas/" + citaB + "/notas"), tokenMedicoB)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
        ejecutar(get(rutaDeLaCorreccionB), tokenMedicoB)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cerradaEn").isEmpty())
                .andExpect(jsonPath("$.contenido").value(CONTENIDO_DE_LA_CORRECCION));
    }

    /**
     * La matriz de S7 del expediente, en tabla y por rol: las siete rutas con {@code PERMITIDA} o
     * {@code DENEGADA}. El {@code 403} se afirma entero, y una celda permitida solo tiene que no ser
     * {@code 403}: el código de éxito de cada una lo fijan las pruebas de arriba, aquí se fija el rol.
     * Ningún cuerpo se valida porque la autorización corre antes.
     *
     * @throws Exception si una aserción de MockMvc falla
     */
    @Test
    @DisplayName("MATRIZ S7: las siete celdas del expediente, por rol")
    void matrizDelExpedienteSegunLaMatrizS7() throws Exception {
        String cita = UUID.randomUUID().toString();
        String nota = UUID.randomUUID().toString();
        String paciente = UUID.randomUUID().toString();
        var permitidas = new java.util.LinkedHashMap<String, Integer>();
        var denegadas = new java.util.LinkedHashMap<String, Integer>();
        int rutas = 0;
        String tabla = """
                POST /api/v1/citas/{cita}/notas ADMIN=DENEGADA MEDICO=PERMITIDA RECEPCIONISTA=DENEGADA PACIENTE=DENEGADA
                GET /api/v1/citas/{cita}/notas ADMIN=DENEGADA MEDICO=PERMITIDA RECEPCIONISTA=DENEGADA PACIENTE=DENEGADA
                GET /api/v1/pacientes/{paciente}/notas ADMIN=DENEGADA MEDICO=PERMITIDA RECEPCIONISTA=DENEGADA PACIENTE=DENEGADA
                GET /api/v1/notas/{nota} ADMIN=DENEGADA MEDICO=PERMITIDA RECEPCIONISTA=DENEGADA PACIENTE=DENEGADA
                PUT /api/v1/notas/{nota} ADMIN=DENEGADA MEDICO=PERMITIDA RECEPCIONISTA=DENEGADA PACIENTE=DENEGADA
                POST /api/v1/notas/{nota}/cerrar ADMIN=DENEGADA MEDICO=PERMITIDA RECEPCIONISTA=DENEGADA PACIENTE=DENEGADA
                POST /api/v1/notas/{nota}/correcciones ADMIN=DENEGADA MEDICO=PERMITIDA RECEPCIONISTA=DENEGADA PACIENTE=DENEGADA
                """;
        List<String> rolesEvaluados = new java.util.ArrayList<>();
        for (String linea : tabla.strip().split("\\n")) {
            String[] partes = linea.strip().split("\\s+");
            String metodo = partes[0];
            String ruta = partes[1].replace("{cita}", cita).replace("{nota}", nota)
                    .replace("{paciente}", paciente);
            rutas++;
            for (int columna = 2; columna < partes.length; columna++) {
                String[] celda = partes[columna].split("=");
                String rol = celda[0];
                rolesEvaluados.add(rol);
                var resultado = ejecutar(peticion(metodo, ruta,
                        "GET".equals(metodo) ? null : "{}"), tokenDe(rol));
                if ("PERMITIDA".equals(celda[1])) {
                    permitidas.merge(rol, 1, Integer::sum);
                    assertThat(resultado.andReturn().getResponse().getStatus())
                            .as("S7 concede %s %s a %s: no puede ser 403", metodo, ruta, rol)
                            .isNotEqualTo(403);
                } else {
                    denegadas.merge(rol, 1, Integer::sum);
                    afirmar403(resultado, ruta);
                }
            }
        }

        assertThat(rutas).as("la matriz del expediente tiene siete rutas").isEqualTo(7);
        assertThat(permitidas).as("el médico es el único rol que opera el expediente")
                .containsOnlyKeys(ROL_MEDICO)
                .containsEntry(ROL_MEDICO, 7);
        assertThat(denegadas).as("las celdas denegadas del expediente: todas las de ADMIN, RECEPCIONISTA y PACIENTE")
                .containsOnlyKeys(ROL_ADMIN, ROL_RECEPCIONISTA, ROL_PACIENTE)
                .containsEntry(ROL_ADMIN, 7)
                .containsEntry(ROL_RECEPCIONISTA, 7)
                .containsEntry(ROL_PACIENTE, 7);
        assertThat(rolesEvaluados).as("cada fila evalúa los cuatro roles")
                .hasSize(28)
                .containsOnly(ROL_ADMIN, ROL_MEDICO, ROL_RECEPCIONISTA, ROL_PACIENTE);
        afirmarQueNadaCambio("matriz del expediente");
    }

    /**
     * Crea un bloque de horario del médico indicado, que es lo que permite agendar sobre él.
     *
     * @param medico              médico dueño de la agenda
     * @param tokenAdministracion token que sí escribe la agenda
     * @return identificador del bloque creado
     * @throws Exception si una aserción de MockMvc falla
     */
    private String sembrarHorarioDe(Medico medico, String tokenAdministracion) throws Exception {
        return idDe(ejecutar(post("/api/v1/medicos/" + medico.getId() + "/horarios")
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUERPO_HORARIO_NUEVO), tokenAdministracion)
                .andExpect(status().isCreated())
                .andReturn());
    }

    /**
     * Siembra la cuenta médica de la organización, que es el autor de las notas que se leen y se escriben.
     *
     * @param organizacion organización de la cuenta
     * @param medico       médico al que la cuenta está vinculada
     * @return la cuenta guardada
     */
    private Usuario sembrarCuentaDelMedico(Organizacion organizacion, Medico medico) {
        return usuarioRepository.save(new Usuario(organizacion, medico, medico.getNombre(), null,
                "medico-" + UUID.randomUUID() + "@prueba.test", RolUsuario.MEDICO,
                UUID.fromString(ClaveRsaDePrueba.ID_USUARIO)));
    }

    /**
     * Siembra una cita del médico y la lleva a {@code ATENDIDA} por el cambio de estado real: es el estado
     * que el alta de la nota exige, y no un efecto del sembrado.
     *
     * @param organizacion        organización de los tres recursos
     * @param paciente            paciente atendido
     * @param medico              médico que atiende
     * @param consultorio         consultorio de la atención
     * @param tokenAdministracion token que opera la agenda completa
     * @return identificador de la cita atendida
     * @throws Exception si una aserción de MockMvc falla
     */
    private String sembrarCitaAtendida(Organizacion organizacion, Paciente paciente, Medico medico,
            Consultorio consultorio, String tokenAdministracion) throws Exception {
        String cita = sembrarCitaYaEmpezada(organizacion, paciente, medico, consultorio);
        ejecutar(patch("/api/v1/citas/" + cita + "/estado")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"estado\":\"ATENDIDA\"}"), tokenAdministracion)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("ATENDIDA"));
        return cita;
    }

    /**
     * Siembra la cita que ya ocurrió, confirmada y con el inicio en el pasado: es de donde parte cualquier
     * operación que exija una atención registrada, y el estado confirmado es el único origen de
     * {@code ATENDIDA} en la matriz.
     *
     * @param organizacion organización de la cita
     * @param paciente     paciente atendido
     * @param medico       médico de la agenda
     * @param consultorio  consultorio de la atención
     * @return identificador de la cita sembrada
     */
    private String sembrarCitaYaEmpezada(Organizacion organizacion, Paciente paciente, Medico medico,
            Consultorio consultorio) {
        var cita = new Cita(organizacion, paciente, medico, consultorio,
                fechaDeLaCitaYaEmpezada(9, 0), DURACION_DE_LA_CITA, MOTIVO_DE_LA_CITA);
        cita.confirmar();
        return citaRepository.saveAndFlush(cita).getId().toString();
    }

    /**
     * Siembra la nota original en borrador de una cita ya atendida. Los casos de aislamiento siembran la
     * nota por repositorio porque lo que ejercen es la lectura y la escritura sobre una nota que ya existe;
     * el alta por HTTP tiene su propia prueba.
     *
     * @param citaId cita atendida que se documenta
     * @param autor  cuenta que firma la nota
     * @return identificador de la nota sembrada
     */
    private String sembrarNotaDeLaCita(String citaId, Usuario autor) {
        var cita = citaRepository.findById(UUID.fromString(citaId)).orElseThrow();
        return notaConsultaRepository.saveAndFlush(new NotaConsulta(cita, autor, CONTENIDO_DE_LA_NOTA,
                        null, null, null, null, null, null, null, null, DIAGNOSTICO_DE_LA_NOTA,
                        TRATAMIENTO_DE_LA_NOTA))
                .getId().toString();
    }

    /**
     * Siembra la nota original ya cerrada, que es el estado del que parte una corrección.
     *
     * @param citaId cita atendida que se documenta
     * @param autor  cuenta que firma la nota
     * @return identificador de la nota cerrada
     */
    private String sembrarNotaCerradaDeLaCita(String citaId, Usuario autor) {
        var cita = citaRepository.findById(UUID.fromString(citaId)).orElseThrow();
        var nota = new NotaConsulta(cita, autor, CONTENIDO_DE_LA_NOTA, null, null, null, null, null,
                null, null, null, DIAGNOSTICO_DE_LA_NOTA, TRATAMIENTO_DE_LA_NOTA);
        nota.cerrar(OffsetDateTime.now());
        return notaConsultaRepository.saveAndFlush(nota).getId().toString();
    }

    /**
     * Siembra una corrección de la original indicada: nace sin cita y llega a ella por {@code correccion_de}.
     *
     * @param originalId nota original y cerrada
     * @param autor      cuenta que firma la corrección
     * @return identificador de la corrección sembrada
     */
    private String sembrarCorreccionDeLaNota(String originalId, Usuario autor) {
        var original = notaConsultaRepository.findById(UUID.fromString(originalId)).orElseThrow();
        return notaConsultaRepository
                .saveAndFlush(new NotaConsulta(autor, CONTENIDO_DE_LA_CORRECCION, original))
                .getId().toString();
    }

    /**
     * Lectura del expediente de un paciente con el rango que cubre lo que la prueba acaba de escribir: el
     * rango es obligatorio y semiabierto, y el instante de creación es el del reloj.
     *
     * @param paciente paciente dueño del expediente
     * @return la petición lista para ejecutarse
     */
    private static MockHttpServletRequestBuilder expedienteDe(Paciente paciente) {
        var ahora = OffsetDateTime.now();
        return get("/api/v1/pacientes/" + paciente.getId() + "/notas")
                .param("desde", ahora.minusDays(1).toString())
                .param("hasta", ahora.plusDays(1).toString());
    }

    // ------------------------------------------------------------------
    // PACIENTE y MEDICO: celdas denegadas de la matriz
    // ------------------------------------------------------------------

    /**
     * Celdas {@code 403} de la matriz: las cincuenta operaciones para {@code PACIENTE}, las
     * veintisiete que {@code MEDICO} no tiene permitidas y las treinta que {@code RECEPCIONISTA}
     * no tiene, todas con el tenant correcto en el path para que lo que se ejerza sea el rol y no
     * el aislamiento. Las veintitrés celdas que la matriz concede a {@code MEDICO} no aparecen aquí:
     * cuatro se ejercen en {@link #medicoLeeSuPropioTenant()}, una en
     * {@link #medicoLeeElNombreDeSuPropiaOrganizacion()}, dos en
     * {@link #medicoLeePacientesDeSuPropioTenant()}, cinco en
     * {@link #medicoOperaSuPropiaAgendaDeHorarios()}, una en
     * {@link #medicoLeeLosConsultoriosDeSuPropioMedico()}, tres en
     * {@link #medicoRegistraLaAtencionDeSuPropiaAgendaDeCitas()} y siete en
     * {@link #medicoOperaLasSieteCeldasDelExpedienteDeSuPropiaCita()}. Las veinte celdas de
     * {@code RECEPCIONISTA} tampoco: se ejercen en las pruebas {@code recepcion*}.
     *
     * @return rol, descripción de la operación, método, ruta y cuerpo de cada celda denegada
     */
    Stream<Arguments> celdasDenegadas() {
        return Stream.of(ROL_PACIENTE, ROL_MEDICO, ROL_RECEPCIONISTA)
                .flatMap(this::celdasDenegadasDe)
                .filter(celda -> !esCeldaPermitida((String) celda.get()[0], (String) celda.get()[1]));
    }

    @ParameterizedTest(name = "{0} · {1} responde 403")
    @MethodSource("celdasDenegadas")
    void celdaDenegadaResponde403ConElContratoDeError(
            String rol, String descripcion, String metodo, String ruta, String cuerpo) throws Exception {
        afirmar403(ejecutar(peticion(metodo, ruta, cuerpo), tokenDe(rol)), ruta);
    }

    /**
     * Indica si la matriz concede la operación al rol. Las celdas permitidas de {@code MEDICO} y
     * {@code RECEPCIONISTA} no se ejercen aquí porque tienen sus propias pruebas de éxito.
     *
     * @param rol         rol del token
     * @param descripcion descripción de la operación
     * @return {@code true} si la celda está permitida para ese rol
     */
    private static boolean esCeldaPermitida(String rol, String descripcion) {
        if (ROL_MEDICO.equals(rol)) {
            return esCeldaPermitidaParaMedico(descripcion);
        }
        if (ROL_RECEPCIONISTA.equals(rol)) {
            return esCeldaPermitidaParaRecepcion(descripcion);
        }
        return false;
    }

    /**
     * Las veinte celdas que la matriz concede a {@code RECEPCIONISTA}: las catorce de S3 —la lectura de
     * la propia organización, las siete lecturas de consultorios, médicos, horarios y consultorios
     * asignados, las dos lecturas de pacientes y las cuatro escrituras de pacientes— y las seis de citas.
     * La escritura de la agenda, de los catálogos y del expediente no está entre ellas.
     *
     * @param descripcion descripción de la operación
     * @return {@code true} si la celda está permitida para {@code RECEPCIONISTA}
     */
    private static boolean esCeldaPermitidaParaRecepcion(String descripcion) {
        return List.of("GET organización por id",
                "GET consultorios anidados", "GET consultorio por id",
                "GET médicos anidados", "GET médico por id",
                "GET horarios anidados", "GET horario por id", "GET consultorios del médico",
                "GET pacientes anidados", "GET paciente por id",
                "POST paciente", "PUT paciente", "DELETE paciente", "POST activar paciente",
                "POST alta de cita", "GET agenda del médico", "GET cita por id",
                "PATCH estado de cita", "POST cancelar cita", "POST reprogramar cita")
                .contains(descripcion);
    }

    private Stream<Arguments> celdasDenegadasDe(String rol) {
        return Stream.of(
                Arguments.of(rol, "POST organización", "POST", "/api/v1/organizaciones",
                        CUERPO_ORGANIZACION_NUEVA),
                Arguments.of(rol, "GET organizaciones", "GET", "/api/v1/organizaciones", null),
                Arguments.of(rol, "GET organización por id", "GET",
                        "/api/v1/organizaciones/" + organizacionA.getId(), null),
                Arguments.of(rol, "PUT organización", "PUT",
                        "/api/v1/organizaciones/" + organizacionA.getId(), CUERPO_ORGANIZACION_ACTUALIZADA),
                Arguments.of(rol, "DELETE organización", "DELETE",
                        "/api/v1/organizaciones/" + organizacionA.getId(), null),
                Arguments.of(rol, "POST consultorio", "POST",
                        "/api/v1/organizaciones/" + organizacionA.getId() + "/consultorios",
                        CUERPO_CONSULTORIO_NUEVO),
                Arguments.of(rol, "GET consultorios anidados", "GET",
                        "/api/v1/organizaciones/" + organizacionA.getId() + "/consultorios", null),
                Arguments.of(rol, "GET consultorio por id", "GET",
                        "/api/v1/consultorios/" + consultorioA.getId(), null),
                Arguments.of(rol, "PUT consultorio", "PUT",
                        "/api/v1/consultorios/" + consultorioA.getId(), CUERPO_CONSULTORIO_ACTUALIZADO),
                Arguments.of(rol, "DELETE consultorio", "DELETE",
                        "/api/v1/consultorios/" + consultorioA.getId(), null),
                Arguments.of(rol, "POST activar consultorio", "POST",
                        "/api/v1/consultorios/" + consultorioA.getId() + "/activar", null),
                Arguments.of(rol, "POST médico", "POST",
                        "/api/v1/organizaciones/" + organizacionA.getId() + "/medicos",
                        cuerpoMedico(consultorioA.getId().toString(), "Dr. Nuevo")),
                Arguments.of(rol, "GET médicos anidados", "GET",
                        "/api/v1/organizaciones/" + organizacionA.getId() + "/medicos", null),
                Arguments.of(rol, "GET médico por id", "GET",
                        "/api/v1/medicos/" + medicoA.getId(), null),
                Arguments.of(rol, "PUT médico", "PUT", "/api/v1/medicos/" + medicoA.getId(),
                        cuerpoMedico(consultorioA.getId().toString(), "Dr. Nuevo")),
                Arguments.of(rol, "DELETE médico", "DELETE", "/api/v1/medicos/" + medicoA.getId(), null),
                Arguments.of(rol, "POST activar médico", "POST",
                        "/api/v1/medicos/" + medicoA.getId() + "/activar", null),
                Arguments.of(rol, "POST horario", "POST",
                        "/api/v1/medicos/" + medicoA.getId() + "/horarios", CUERPO_HORARIO_NUEVO),
                Arguments.of(rol, "GET horarios anidados", "GET",
                        "/api/v1/medicos/" + medicoA.getId() + "/horarios", null),
                Arguments.of(rol, "GET horario por id", "GET",
                        "/api/v1/horarios/" + UUID.randomUUID(), null),
                Arguments.of(rol, "PUT horario", "PUT",
                        "/api/v1/horarios/" + UUID.randomUUID(), CUERPO_HORARIO_ACTUALIZADO),
                Arguments.of(rol, "DELETE horario", "DELETE",
                        "/api/v1/horarios/" + UUID.randomUUID(), null),
                Arguments.of(rol, "POST asignar consultorio al médico", "POST",
                        "/api/v1/medicos/" + medicoA.getId() + "/consultorios",
                        cuerpoAsignacion(consultorioA.getId())),
                Arguments.of(rol, "GET consultorios del médico", "GET",
                        "/api/v1/medicos/" + medicoA.getId() + "/consultorios", null),
                Arguments.of(rol, "DELETE asignar consultorio al médico", "DELETE",
                        "/api/v1/medicos/" + medicoA.getId() + "/consultorios/" + consultorioA.getId(),
                        null),
                Arguments.of(rol, "POST paciente", "POST",
                        "/api/v1/organizaciones/" + organizacionA.getId() + "/pacientes",
                        CUERPO_PACIENTE_NUEVO),
                Arguments.of(rol, "GET pacientes anidados", "GET",
                        "/api/v1/organizaciones/" + organizacionA.getId() + "/pacientes", null),
                Arguments.of(rol, "GET paciente por id", "GET",
                        "/api/v1/pacientes/" + UUID.randomUUID(), null),
                Arguments.of(rol, "PUT paciente", "PUT",
                        "/api/v1/pacientes/" + UUID.randomUUID(), CUERPO_PACIENTE_ACTUALIZADO),
                Arguments.of(rol, "DELETE paciente", "DELETE",
                        "/api/v1/pacientes/" + UUID.randomUUID(), null),
                Arguments.of(rol, "POST activar paciente", "POST",
                        "/api/v1/pacientes/" + UUID.randomUUID() + "/activar", null),
                Arguments.of(rol, "POST usuario", "POST",
                        "/api/v1/organizaciones/" + organizacionA.getId() + "/usuarios",
                        CUERPO_USUARIO_NUEVO),
                Arguments.of(rol, "GET usuarios anidados", "GET",
                        "/api/v1/organizaciones/" + organizacionA.getId() + "/usuarios", null),
                Arguments.of(rol, "GET usuario por id", "GET",
                        "/api/v1/usuarios/" + UUID.randomUUID(), null),
                Arguments.of(rol, "PUT usuario", "PUT",
                        "/api/v1/usuarios/" + UUID.randomUUID(), CUERPO_USUARIO_ACTUALIZADO),
                Arguments.of(rol, "DELETE usuario", "DELETE",
                        "/api/v1/usuarios/" + UUID.randomUUID(), null),
                Arguments.of(rol, "POST activar usuario", "POST",
                        "/api/v1/usuarios/" + UUID.randomUUID() + "/activar", null),
                Arguments.of(rol, "POST alta de cita", "POST",
                        "/api/v1/organizaciones/" + organizacionA.getId() + "/citas",
                        cuerpoDeAltaDeCita(medicoA.getId(), 9, 0)),
                Arguments.of(rol, "GET agenda del médico", "GET",
                        "/api/v1/medicos/" + medicoA.getId() + "/citas", null),
                Arguments.of(rol, "GET cita por id", "GET",
                        "/api/v1/citas/" + UUID.randomUUID(), null),
                Arguments.of(rol, "PATCH estado de cita", "PATCH",
                        "/api/v1/citas/" + UUID.randomUUID() + "/estado",
                        "{\"estado\":\"CONFIRMADA\"}"),
                Arguments.of(rol, "POST cancelar cita", "POST",
                        "/api/v1/citas/" + UUID.randomUUID() + "/cancelar",
                        "{\"motivo\":\"La paciente reprogramó por viaje\"}"),
                Arguments.of(rol, "POST reprogramar cita", "POST",
                        "/api/v1/citas/" + UUID.randomUUID() + "/reprogramar",
                        cuerpoDeReprogramacionDeCita(9, 30)),
                // Expediente: las siete celdas de S7. Denegadas a recepción y a paciente, y a la
                // administración en todo lo que escribe contenido clínico.
                Arguments.of(rol, "POST nota de la cita", "POST",
                        "/api/v1/citas/" + UUID.randomUUID() + "/notas", CUERPO_DE_LA_NOTA),
                Arguments.of(rol, "GET notas de la cita", "GET",
                        "/api/v1/citas/" + UUID.randomUUID() + "/notas", null),
                Arguments.of(rol, "GET expediente del paciente", "GET",
                        "/api/v1/pacientes/" + UUID.randomUUID() + "/notas", null),
                Arguments.of(rol, "GET nota por id", "GET",
                        "/api/v1/notas/" + UUID.randomUUID(), null),
                Arguments.of(rol, "PUT nota", "PUT",
                        "/api/v1/notas/" + UUID.randomUUID(), CUERPO_DE_LA_NOTA_EDITADA),
                Arguments.of(rol, "POST cerrar nota", "POST",
                        "/api/v1/notas/" + UUID.randomUUID() + "/cerrar", null),
                Arguments.of(rol, "POST corregir nota", "POST",
                        "/api/v1/notas/" + UUID.randomUUID() + "/correcciones",
                        CUERPO_DE_LA_CORRECCION),
                // Receta estructurada: las cuatro celdas, con el mismo criterio que el expediente.
                Arguments.of(rol, "POST medicamento de la receta", "POST",
                        "/api/v1/notas/" + UUID.randomUUID() + "/prescripciones",
                        CUERPO_DE_LA_PRESCRIPCION),
                Arguments.of(rol, "GET medicamentos de la nota", "GET",
                        "/api/v1/notas/" + UUID.randomUUID() + "/prescripciones", null),
                Arguments.of(rol, "POST suspender medicamento", "POST",
                        "/api/v1/prescripciones/" + UUID.randomUUID() + "/suspender", null),
                Arguments.of(rol, "POST reactivar medicamento", "POST",
                        "/api/v1/prescripciones/" + UUID.randomUUID() + "/reactivar", null),
                // Retención del expediente: administrativa, exclusiva de ADMIN y no de MEDICO como
                // el resto del expediente.
                Arguments.of(rol, "GET candidatos a purga", "GET",
                        "/api/v1/retencion/candidatos-a-purga", null));
    }

    /**
     * Las veintitrés celdas que la matriz concede a {@code MEDICO}: las siete lecturas de su propio
     * tenant —organización, consultorios, médicos y pacientes—, los cinco endpoints de horarios, la
     * lista de consultorios asignados a su propio médico, las tres celdas de citas que conserva y las
     * siete del expediente. Que las de horarios, la de la asignación, las de citas y las del expediente
     * acaben en {@code 2xx} exige
     * además que el actor sea el médico dueño de la agenda o de la cita —y, en una corrección, de la cita de
     * su original—, y esa mitad la comprueba el service contra el vínculo {@code usuario.medico_id} de la
     * cuenta del token; aquí solo se fija que el rol no es lo que deniega. El alta, la cancelación y la
     * reprogramación de citas no están en la lista: son de administración y recepción. En el cambio de
     * estado el rol entra, pero el service solo le deja registrar la atención; en el expediente entra entero,
     * pero el service solo le deja escribir la nota de su propia cita.
     *
     * @param descripcion descripción de la operación
     * @return {@code true} si la celda está permitida para {@code MEDICO}
     */
    private static boolean esCeldaPermitidaParaMedico(String descripcion) {
        return List.of("GET organización por id",
                "GET consultorios anidados", "GET consultorio por id",
                "GET médicos anidados", "GET médico por id",
                "GET pacientes anidados", "GET paciente por id", "POST horario",
                "GET horarios anidados", "GET horario por id", "PUT horario", "DELETE horario",
                "GET consultorios del médico",
                "GET agenda del médico", "GET cita por id", "PATCH estado de cita",
                "POST nota de la cita", "GET notas de la cita", "GET expediente del paciente",
                "GET nota por id", "PUT nota", "POST cerrar nota", "POST corregir nota",
                "POST medicamento de la receta", "GET medicamentos de la nota",
                "POST suspender medicamento", "POST reactivar medicamento")
                .contains(descripcion);
    }

    // ------------------------------------------------------------------
    // D5: path del tenant ajeno → 403, también para ADMIN
    // ------------------------------------------------------------------

    @Test
    @DisplayName("El organizacionId de otro tenant responde 403 aunque el rol sea ADMIN y no crea nada")
    void elPathDeOtroTenantResponde403TambienParaAdmin() throws Exception {
        String rutaOrganizacionB = "/api/v1/organizaciones/" + organizacionB.getId();
        String rutaConsultoriosB = rutaOrganizacionB + "/consultorios";
        String rutaMedicosB = rutaOrganizacionB + "/medicos";
        String rutaPacientesB = rutaOrganizacionB + "/pacientes";
        String rutaUsuariosB = rutaOrganizacionB + "/usuarios";

        afirmar403(ejecutar(get(rutaOrganizacionB), tokenAdminA), rutaOrganizacionB);
        afirmar403(ejecutar(put(rutaOrganizacionB)
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUERPO_ORGANIZACION_ACTUALIZADA), tokenAdminA), rutaOrganizacionB);
        afirmar403(ejecutar(delete(rutaOrganizacionB), tokenAdminA), rutaOrganizacionB);
        afirmar403(ejecutar(post(rutaConsultoriosB)
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUERPO_CONSULTORIO_NUEVO), tokenAdminA), rutaConsultoriosB);
        afirmar403(ejecutar(get(rutaConsultoriosB), tokenAdminA), rutaConsultoriosB);
        afirmar403(ejecutar(post(rutaMedicosB)
                .contentType(MediaType.APPLICATION_JSON)
                .content(cuerpoMedico(consultorioB.getId().toString(), "Dr. Intruso")), tokenAdminA),
                rutaMedicosB);
        afirmar403(ejecutar(get(rutaMedicosB), tokenAdminA), rutaMedicosB);
        afirmar403(ejecutar(post(rutaPacientesB)
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUERPO_PACIENTE_NUEVO), tokenAdminA), rutaPacientesB);
        afirmar403(ejecutar(get(rutaPacientesB), tokenAdminA), rutaPacientesB);
        afirmar403(ejecutar(post(rutaUsuariosB)
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUERPO_USUARIO_NUEVO), tokenAdminA), rutaUsuariosB);
        afirmar403(ejecutar(get(rutaUsuariosB), tokenAdminA), rutaUsuariosB);

        // El rechazo del path no altera nada del tenant ajeno ni crea recursos en él.
        assertThat(organizacionRepository.findById(organizacionB.getId()).orElseThrow().getNombre())
                .as("un 403 sobre el path no debe renombrar la organización ajena")
                .isEqualTo("Clínica Beta");
        assertThat(organizacionRepository.findById(organizacionB.getId()).orElseThrow().isActivo())
                .as("un 403 sobre el path no debe desactivar la organización ajena")
                .isTrue();
        assertThat(consultorioRepository.listarActivosPorOrganizacion(organizacionB.getId()))
                .as("un POST rechazado no debe crear consultorios en el tenant ajeno")
                .extracting(Consultorio::getId)
                .containsExactly(consultorioB.getId());
        assertThat(medicoRepository.listarActivosPorOrganizacion(organizacionB.getId()))
                .as("un POST rechazado no debe crear médicos en el tenant ajeno")
                .extracting(Medico::getId)
                .containsExactly(medicoB.getId());
        assertThat(pacienteRepository.listarActivosPorOrganizacion(organizacionB.getId()))
                .as("un POST rechazado no debe crear pacientes en el tenant ajeno")
                .extracting(Paciente::getId)
                .containsExactly(pacienteB.getId());
        assertThat(usuarioRepository.listarPorOrganizacion(organizacionB.getId()))
                .as("un POST rechazado no debe crear cuentas en el tenant ajeno")
                .isEmpty();
    }

    // ------------------------------------------------------------------
    // R-SEG-04: IDOR por id → 404 sin revelar la existencia
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Un token de A no alcanza los recursos de B por id: 404 sin revelarlos")
    void recursoDeOtroTenantResponde404SinRevelarlo() throws Exception {
        String consultorioAjeno = "/api/v1/consultorios/" + consultorioB.getId();
        String medicoAjeno = "/api/v1/medicos/" + medicoB.getId();
        Usuario cuentaAjena = usuarioRepository.save(new Usuario(organizacionB, null, null, null,
                "cuenta.secreta.beta@example.com", RolUsuario.PACIENTE, UUID.randomUUID()));
        String usuarioAjeno = "/api/v1/usuarios/" + cuentaAjena.getId();

        afirmar404(ejecutar(get(consultorioAjeno), tokenAdminA), consultorioAjeno, "Consultorio",
                consultorioB.getId());
        afirmar404(ejecutar(put(consultorioAjeno)
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUERPO_CONSULTORIO_ACTUALIZADO), tokenAdminA), consultorioAjeno, "Consultorio",
                consultorioB.getId());
        afirmar404(ejecutar(delete(consultorioAjeno), tokenAdminA), consultorioAjeno, "Consultorio",
                consultorioB.getId());
        afirmar404(ejecutar(get(medicoAjeno), tokenAdminA), medicoAjeno, "Medico", medicoB.getId());
        afirmar404(ejecutar(put(medicoAjeno)
                .contentType(MediaType.APPLICATION_JSON)
                .content(cuerpoMedico(consultorioB.getId().toString(), "Dr. Intruso")), tokenAdminA),
                medicoAjeno, "Medico", medicoB.getId());
        afirmar404(ejecutar(delete(medicoAjeno), tokenAdminA), medicoAjeno, "Medico", medicoB.getId());
        afirmar404(ejecutar(get(usuarioAjeno), tokenAdminA), usuarioAjeno, "Usuario", cuentaAjena.getId());
        afirmar404(ejecutar(put(usuarioAjeno)
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUERPO_USUARIO_ACTUALIZADO), tokenAdminA), usuarioAjeno, "Usuario",
                cuentaAjena.getId());
        afirmar404(ejecutar(delete(usuarioAjeno), tokenAdminA), usuarioAjeno, "Usuario",
                cuentaAjena.getId());

        // El mismo 404 para un médico del cuerpo del alta: la organización ajena no se confirma por
        // ninguna de las dos vías, ni por la cuenta pedida por id ni por un identificador del cuerpo.
        String rutaUsuariosA = "/api/v1/organizaciones/" + organizacionA.getId() + "/usuarios";
        afirmar404(ejecutar(post(rutaUsuariosA)
                .contentType(MediaType.APPLICATION_JSON)
                .content(usuarioMedicoConMedicoDe(medicoB.getId())), tokenAdminA), rutaUsuariosA,
                "Medico", medicoB.getId());

        // El 404 es indistinguible del de un id inexistente y no filtra datos del recurso.
        String inexistente = "/api/v1/consultorios/" + UUID.randomUUID();
        String cuerpoAjeno = ejecutar(get(consultorioAjeno), tokenAdminA).andReturn()
                .getResponse().getContentAsString();
        String cuerpoInexistente = ejecutar(get(inexistente), tokenAdminA).andReturn()
                .getResponse().getContentAsString();

        assertThat(plantillaDeMensaje(cuerpoAjeno, consultorioB.getId().toString()))
                .as("el 404 de un recurso ajeno debe usar el mismo mensaje que el de un id inexistente")
                .isEqualTo(plantillaDeMensaje(cuerpoInexistente, inexistente.substring(inexistente
                        .lastIndexOf('/') + 1)));
        assertThat(cuerpoAjeno)
                .as("el 404 no debe contener el nombre del recurso ajeno")
                .doesNotContain("Consultorio Secreto Beta");

        // Ni la lectura ni las mutaciones rechazadas tocaron el recurso ajeno.
        Consultorio ajeno = consultorioRepository.findById(consultorioB.getId()).orElseThrow();
        assertThat(ajeno.getNombre()).isEqualTo("Consultorio Secreto Beta");
        assertThat(ajeno.isActivo()).isTrue();
        assertThat(medicoRepository.findById(medicoB.getId()).orElseThrow().getNombre())
                .isEqualTo("Dr. Secreto Beta");
        assertThat(medicoRepository.findById(medicoB.getId()).orElseThrow().isActivo()).isTrue();

        Usuario ajenoUsuario = usuarioRepository.findById(cuentaAjena.getId()).orElseThrow();
        assertThat(ajenoUsuario.getEmail())
                .as("una mutación rechazada no debe cambiar el correo de la cuenta ajena")
                .isEqualTo("cuenta.secreta.beta@example.com");
        assertThat(ajenoUsuario.getRol())
                .as("una mutación rechazada no debe cambiar el rol de la cuenta ajena")
                .isEqualTo(RolUsuario.PACIENTE);
        assertThat(ajenoUsuario.isActivo())
                .as("una baja rechazada no debe desactivar la cuenta ajena")
                .isTrue();
        assertThat(usuarioRepository.listarPorOrganizacion(organizacionA.getId()))
                .as("ni la cuenta ajena ni el alta con médico ajeno pueden crear cuentas en el tenant "
                        + "del token")
                .isEmpty();
    }

    // ------------------------------------------------------------------
    // El contrato de errores de T8b: el path ajeno responde 403 y el recurso ajeno 404
    // ------------------------------------------------------------------

    @Test
    @DisplayName("El path de otra organización responde 403 en pacientes y cuentas: no es un 404")
    void elPathDeOtraOrganizacionResponde403EnPacientesYCuentas() throws Exception {
        String rutaPacientesB = "/api/v1/organizaciones/" + organizacionB.getId() + "/pacientes";
        String rutaUsuariosB = "/api/v1/organizaciones/" + organizacionB.getId() + "/usuarios";

        // Las cuatro rutas con organización del path: el listado y el alta de cada módulo. Un 404
        // aquí confirmaría que la organización ajena no existe, que es justo lo que no se sabe.
        afirmar403(ejecutar(get(rutaPacientesB), tokenAdminA), rutaPacientesB);
        afirmar403(ejecutar(post(rutaPacientesB)
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUERPO_PACIENTE_NUEVO), tokenAdminA), rutaPacientesB);
        afirmar403(ejecutar(get(rutaUsuariosB), tokenAdminA), rutaUsuariosB);
        afirmar403(ejecutar(post(rutaUsuariosB)
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUERPO_USUARIO_NUEVO), tokenAdminA), rutaUsuariosB);

        assertThat(pacienteRepository.listarActivosPorOrganizacion(organizacionB.getId()))
                .as("el 403 del path no puede crear ni exponer pacientes del tenant ajeno")
                .extracting(Paciente::getId)
                .containsExactly(pacienteB.getId());
        assertThat(usuarioRepository.listarPorOrganizacion(organizacionB.getId()))
                .as("el 403 del path no puede crear cuentas en el tenant ajeno")
                .isEmpty();
    }

    @Test
    @DisplayName("Un paciente o una cuenta de otra organización pedidos por id responden 404 y no 403")
    void elPacienteYLaCuentaDeOtraOrganizacionPedidosPorIdResponde404() throws Exception {
        Usuario cuentaAjena = usuarioRepository.save(new Usuario(organizacionB, null, null, null,
                "cuenta.idor.beta@example.com", RolUsuario.RECEPCIONISTA, UUID.randomUUID()));
        String pacienteAjeno = "/api/v1/pacientes/" + pacienteB.getId();
        String cuentaAjenaRuta = "/api/v1/usuarios/" + cuentaAjena.getId();

        afirmar404(ejecutar(get(pacienteAjeno), tokenAdminA), pacienteAjeno, "Paciente", pacienteB.getId());
        afirmar404(ejecutar(put(pacienteAjeno)
                .contentType(MediaType.APPLICATION_JSON)
                .content(CUERPO_PACIENTE_ACTUALIZADO), tokenAdminA), pacienteAjeno, "Paciente",
                pacienteB.getId());
        afirmar404(ejecutar(post(pacienteAjeno + "/activar"), tokenAdminA), pacienteAjeno + "/activar",
                "Paciente", pacienteB.getId());
        afirmar404(ejecutar(get(cuentaAjenaRuta), tokenAdminA), cuentaAjenaRuta, "Usuario",
                cuentaAjena.getId());
        afirmar404(ejecutar(post(cuentaAjenaRuta + "/activar"), tokenAdminA),
                cuentaAjenaRuta + "/activar", "Usuario", cuentaAjena.getId());

        // El 404 de un recurso ajeno es el mismo cuerpo que el de un id inexistente: la respuesta no
        // distingue «no existe» de «es de otra clínica», que es la razón de que sea 404 y no 403.
        String pacienteInexistente = "/api/v1/pacientes/" + UUID.randomUUID();
        String cuentaInexistente = "/api/v1/usuarios/" + UUID.randomUUID();
        assertThat(plantillaDeMensaje(cuerpoDe(get(pacienteAjeno)), pacienteB.getId().toString()))
                .as("el 404 de un paciente ajeno no puede distinguirse del de un id inexistente")
                .isEqualTo(plantillaDeMensaje(cuerpoDe(get(pacienteInexistente)),
                        pacienteInexistente.substring(pacienteInexistente.lastIndexOf('/') + 1)));
        assertThat(plantillaDeMensaje(cuerpoDe(get(cuentaAjenaRuta)), cuentaAjena.getId().toString()))
                .as("el 404 de una cuenta ajena no puede distinguirse del de un id inexistente")
                .isEqualTo(plantillaDeMensaje(cuerpoDe(get(cuentaInexistente)),
                        cuentaInexistente.substring(cuentaInexistente.lastIndexOf('/') + 1)));

        // Y ninguna de las rutas por id tocó al paciente ni a la cuenta del tenant ajeno.
        assertThat(pacienteRepository.findById(pacienteB.getId()).orElseThrow().getNombre())
                .as("un PUT rechazado no puede renombrar al paciente ajeno")
                .isNotEmpty();
        assertThat(pacienteRepository.findById(pacienteB.getId()).orElseThrow().isActivo())
                .as("un POST /activar rechazado no puede tocar el estado del paciente ajeno")
                .isTrue();
        assertThat(usuarioRepository.findById(cuentaAjena.getId()).orElseThrow().isActivo())
                .as("un POST /activar rechazado no puede activar la cuenta ajena")
                .isTrue();
    }

    @Test
    @DisplayName("Una lectura por id de mi propio tenant funciona y la de otro tenant da 404, con el mismo token")
    void laLecturaPorIdDistinguePropioDeAjeno() throws Exception {
        ejecutar(get("/api/v1/consultorios/" + consultorioA.getId()), tokenAdminB)
                .andExpect(status().isNotFound());
        ejecutar(get("/api/v1/consultorios/" + consultorioB.getId()), tokenAdminB)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(consultorioB.getId().toString()));
    }

    // ------------------------------------------------------------------
    // F3: un identificador del cuerpo también se resuelve dentro del tenant
    // ------------------------------------------------------------------

    @Test
    @DisplayName("Un consultorio de otro tenant en el cuerpo del alta responde 404 y no crea el médico")
    void crearMedicoConConsultorioDeOtroTenantResponde404YNoCreaNada() throws Exception {
        String rutaMedicosA = "/api/v1/organizaciones/" + organizacionA.getId() + "/medicos";

        afirmar404(ejecutar(post(rutaMedicosA)
                .contentType(MediaType.APPLICATION_JSON)
                .content(cuerpoMedico(consultorioB.getId().toString(), "Dr. Cruzado")), tokenAdminA),
                rutaMedicosA, "Consultorio", consultorioB.getId());

        assertThat(medicoRepository.listarActivosPorOrganizacion(organizacionA.getId()))
                .as("un alta rechazada no debe dejar ningún médico nuevo en el tenant del token")
                .extracting(Medico::getId)
                .containsExactly(medicoA.getId());
        assertThat(consultorioRepository.findById(consultorioB.getId()).orElseThrow().getOrganizacion().getId())
                .as("el consultorio ajeno no debe quedar referenciado desde el tenant del token")
                .isEqualTo(organizacionB.getId());
    }

    @Test
    @DisplayName("Un consultorio ajeno y un UUID al azar en el alta dan el mismo 404: no hay oráculo de existencia")
    void crearMedicoConConsultorioInexistenteNoSeDistingueDeUnoAjeno() throws Exception {
        String rutaMedicosA = "/api/v1/organizaciones/" + organizacionA.getId() + "/medicos";
        UUID consultorioAlAzar = UUID.randomUUID();

        String cuerpoAjeno = ejecutar(post(rutaMedicosA)
                .contentType(MediaType.APPLICATION_JSON)
                .content(cuerpoMedico(consultorioB.getId().toString(), "Dr. Cruzado")), tokenAdminA)
                .andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();
        String cuerpoInexistente = ejecutar(post(rutaMedicosA)
                .contentType(MediaType.APPLICATION_JSON)
                .content(cuerpoMedico(consultorioAlAzar.toString(), "Dr. Cruzado")), tokenAdminA)
                .andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();

        assertThat(plantillaDeMensaje(cuerpoAjeno, consultorioB.getId().toString()))
                .as("el mensaje del consultorio ajeno debe ser el mismo que el de un UUID inexistente")
                .isEqualTo(plantillaDeMensaje(cuerpoInexistente, consultorioAlAzar.toString()));
        assertThat(cuerpoAjeno)
                .as("el 404 no debe contener el nombre del consultorio ajeno")
                .doesNotContain("Consultorio Secreto Beta");
        assertThat(medicoRepository.listarActivosPorOrganizacion(organizacionA.getId()))
                .as("ninguna de las dos altas rechazadas puede dejar un médico nuevo")
                .extracting(Medico::getId)
                .containsExactly(medicoA.getId());
    }

    // ------------------------------------------------------------------
    // Gap 1: una ruta no canónica no puede abrir una celda denegada
    // ------------------------------------------------------------------

    /**
     * Celdas denegadas sondeadas por rutas no canónicas: barra final, doble barra y
     * {@code POST /organizaciones/}.
     *
     * <p>Motivo: la matriz se aplica con patrones de ruta, así que una ruta con una forma que
     * ningún patrón reconoce cae en la regla general {@code authenticated()} y no en la regla
     * del rol denegado. Eso es aceptable <em>solo si</em> esa forma tampoco llega al
     * controlador: si Spring MVC la normalizara y despachara, una celda {@code 403} quedaría
     * abierta por la puerta de atrás. Estas sondas fijan esa frontera.</p>
     *
     * @return rol, método, ruta no canónica y cuerpo de cada sonda
     */
    Stream<Arguments> rutasNoCanonicasDeCeldasDenegadas() {
        String organizacion = organizacionA.getId().toString();
        String consultorio = consultorioA.getId().toString();
        String medico = medicoA.getId().toString();

        return Stream.of(
                // Barra final en una lectura que MEDICO tiene permitida y PACIENTE no.
                Arguments.of(ROL_MEDICO, "GET", "/api/v1/organizaciones/" + organizacion + "/medicos/", null),
                Arguments.of(ROL_PACIENTE, "GET", "/api/v1/organizaciones/" + organizacion + "/medicos/", null),
                // Barra final en un alta anidada denegada a MEDICO y a PACIENTE.
                Arguments.of(ROL_MEDICO, "POST", "/api/v1/organizaciones/" + organizacion + "/consultorios/",
                        CUERPO_CONSULTORIO_NUEVO),
                Arguments.of(ROL_PACIENTE, "POST", "/api/v1/organizaciones/" + organizacion + "/consultorios/",
                        CUERPO_CONSULTORIO_NUEVO),
                // POST de organización con barra final: la celda está denegada a los dos.
                Arguments.of(ROL_MEDICO, "POST", "/api/v1/organizaciones/", CUERPO_ORGANIZACION_NUEVA),
                Arguments.of(ROL_PACIENTE, "POST", "/api/v1/organizaciones/", CUERPO_ORGANIZACION_NUEVA),
                // PUT y DELETE por id con barra final: denegados a los dos.
                Arguments.of(ROL_MEDICO, "PUT", "/api/v1/medicos/" + medico + "/",
                        cuerpoMedico(consultorio, "Dra. Intrusa")),
                Arguments.of(ROL_PACIENTE, "PUT", "/api/v1/medicos/" + medico + "/",
                        cuerpoMedico(consultorio, "Dra. Intrusa")),
                Arguments.of(ROL_MEDICO, "DELETE", "/api/v1/consultorios/" + consultorio + "/", null),
                Arguments.of(ROL_PACIENTE, "DELETE", "/api/v1/consultorios/" + consultorio + "/", null),
                // Doble barra, al inicio y dentro de la ruta.
                Arguments.of(ROL_MEDICO, "GET", "//api/v1/organizaciones/" + organizacion + "/consultorios", null),
                Arguments.of(ROL_PACIENTE, "GET", "//api/v1/consultorios/" + consultorio, null),
                Arguments.of(ROL_PACIENTE, "GET", "/api/v1//organizaciones/" + organizacion + "/medicos", null));
    }

    @ParameterizedTest(name = "{0} · {1} {2} (no canónica) no abre la celda denegada")
    @MethodSource("rutasNoCanonicasDeCeldasDenegadas")
    void unaRutaNoCanonicaNoAbreUnaCeldaDenegada(String rol, String metodo, String ruta, String cuerpo)
            throws Exception {
        int estado = ejecutar(peticion(metodo, ruta, cuerpo), tokenDe(rol)).andReturn().getResponse().getStatus();

        // Códigos observados al fijar estas sondas (2026-10-29): 404 en las formas con barra
        // final o doble barra inicial —ningún patrón las reconoce y Spring MVC tampoco las
        // despacha al controlador— y 403 en la doble barra interna, que la cadena sigue
        // tratando como la ruta de la celda denegada. Lo que se fija es la garantía, no el
        // código exacto: ninguna forma puede terminar en 2xx.
        assertThat(estado >= 200 && estado <= 299)
                .as("una forma no canónica de una celda denegada no puede responder 2xx: %s %s con rol %s (código %d)",
                        metodo, ruta, rol, estado)
                .isFalse();
        afirmarQueNadaCambio(rol + " · " + metodo + " " + ruta);
    }

    /**
     * Tenant del rol indicado, para las sondas que se expresan por rol.
     *
     * @param rol rol del token
     * @return el token correspondiente
     */
    private String tokenDe(String rol) {
        return switch (rol) {
            case ROL_ADMIN -> tokenAdminA;
            case ROL_MEDICO -> tokenMedicoA;
            case ROL_PACIENTE -> tokenPacienteA;
            case ROL_RECEPCIONISTA -> tokenRecepcionA;
            default -> throw new IllegalArgumentException("Rol sin token en estas pruebas: " + rol);
        };
    }

    /**
     * Token {@code MEDICO} de la organización A que además lleva el claim {@code medicoId} de su
     * propio médico.
     *
     * <p>Es el token que un médico real recibe del emisor, y el que permite ejercer las cinco
     * celdas de horarios: con el token sin {@code medicoId} el servicio falla cerrado con
     * {@code 403}, que es la mitad de propiedad de la agenda y no la de rol.</p>
     *
     * @return el token firmado del médico sembrado en {@link #medicoA}
     */
    private String tokenMedicoDeSuAgenda() {
        return ClaveRsaDePrueba.token()
                .conRol(ROL_MEDICO)
                .conInquilino(organizacionA.getId().toString())
                .conMedico(medicoA.getId().toString())
                .compactar();
    }

    /** El mismo token de arriba, pero de {@link #medicoB} en {@link #organizacionB}. */
    private String tokenMedicoDeSuAgendaB() {
        return ClaveRsaDePrueba.token()
                .conRol(ROL_MEDICO)
                .conInquilino(organizacionB.getId().toString())
                .conMedico(medicoB.getId().toString())
                .compactar();
    }

    /**
     * Comprueba que el sembrado del tenant propio sigue intacto.
     *
     * @param sonda descripción de la sonda que se acaba de ejecutar, para el mensaje de fallo
     */
    private void afirmarQueNadaCambio(String sonda) {
        assertThat(organizacionRepository.findById(organizacionA.getId()).orElseThrow().getNombre())
                .as("la sonda %s no debe renombrar la organización del token", sonda)
                .isEqualTo("Clínica Alfa");
        assertThat(organizacionRepository.findById(organizacionA.getId()).orElseThrow().isActivo())
                .as("la sonda %s no debe desactivar la organización del token", sonda)
                .isTrue();
        assertThat(consultorioRepository.listarActivosPorOrganizacion(organizacionA.getId()))
                .as("la sonda %s no debe crear ni desactivar consultorios en el tenant del token", sonda)
                .extracting(Consultorio::getId)
                .containsExactly(consultorioA.getId());
        assertThat(medicoRepository.listarActivosPorOrganizacion(organizacionA.getId()))
                .as("la sonda %s no debe crear, renombrar ni desactivar médicos en el tenant del token", sonda)
                .extracting(Medico::getId)
                .containsExactly(medicoA.getId());
        assertThat(medicoRepository.findById(medicoA.getId()).orElseThrow().getNombre())
                .as("la sonda %s no debe modificar el nombre del médico", sonda)
                .isEqualTo("Dra. Alfa");
    }

    // ------------------------------------------------------------------
    // R8.3(a) / R-SEG-06: el listado sale del claim, no del path
    // ------------------------------------------------------------------

    @Test
    @DisplayName("GET /organizaciones devuelve exactamente la organización del token")
    void listarOrganizacionesDevuelveSoloLaDelToken() throws Exception {
        ejecutar(get("/api/v1/organizaciones"), tokenAdminA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(organizacionA.getId().toString()))
                .andExpect(jsonPath("$[0].nombre").value("Clínica Alfa"))
                .andExpect(jsonPath("$[*].id",
                        org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem(
                                organizacionB.getId().toString()))));

        ejecutar(get("/api/v1/organizaciones"), tokenAdminB)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(organizacionB.getId().toString()));
    }

    // ------------------------------------------------------------------
    // Utilidades
    // ------------------------------------------------------------------

    /**
     * Afirma el contrato completo del {@code 403} de la API.
     *
     * @param resultado resultado de la petición
     * @param ruta      ruta esperada en el campo {@code ruta} del cuerpo
     * @throws Exception si una aserción de MockMvc falla
     */
    private static void afirmar403(ResultActions resultado, String ruta) throws Exception {
        resultado
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.codigo").value(403))
                .andExpect(jsonPath("$.error").value("Forbidden"))
                .andExpect(jsonPath("$.mensaje").value(MENSAJE_ACCESO_DENEGADO))
                .andExpect(jsonPath("$.ruta").value(ruta))
                .andExpect(jsonPath("$.marcaTemporal").exists());
    }

    /**
     * Afirma el contrato del {@code 404} de un recurso ajeno.
     *
     * @param resultado resultado de la petición
     * @param ruta      ruta esperada en el campo {@code ruta}
     * @param recurso   nombre del recurso que aparecería en el mensaje si existiera
     * @param id        identificador solicitado
     * @throws Exception si una aserción de MockMvc falla
     */
    private static void afirmar404(ResultActions resultado, String ruta, String recurso, UUID id)
            throws Exception {
        resultado
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.codigo").value(404))
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.mensaje").value("No se encontró el recurso " + recurso + " con id: " + id))
                .andExpect(jsonPath("$.ruta").value(ruta));
    }

    /**
     * Devuelve el cuerpo JSON de una petición, para comparar dos respuestas de error.
     *
     * @param peticion petición ya construida
     * @return el cuerpo de la respuesta
     * @throws Exception si la petición no se puede ejecutar
     */
    private String cuerpoDe(MockHttpServletRequestBuilder peticion) throws Exception {
        return ejecutar(peticion, tokenAdminA).andReturn().getResponse().getContentAsString();
    }

    /**
     * Sustituye el identificador del mensaje por un marcador, para comparar dos {@code 404}
     * de recursos distintos sin que el id forme parte de la comparación.
     *
     * @param cuerpo JSON del cuerpo de error
     * @param id     identificador que aparece en el mensaje
     * @return el mensaje con el id reemplazado
     */
    private static String plantillaDeMensaje(String cuerpo, String id) {
        return JsonPath.read(cuerpo, "$.mensaje").toString().replace(id, "<id>");
    }

    /**
     * Cuerpo de la asignación de un consultorio a un médico.
     *
     * @param consultorioId consultorio que se asigna
     * @return cuerpo JSON de la petición
     */
    private static String cuerpoAsignacion(UUID consultorioId) {
        return """
                {"consultorioId":"%s"}
                """.formatted(consultorioId);
    }

    private static String cuerpoMedico(String consultorioId, String nombre) {
        return """
                {"consultorioId":"%s","nombre":"%s","especialidad":"Cardiología","tarifaBase":"500.00"}
                """.formatted(consultorioId, nombre);
    }

    /**
     * Cuerpo de alta de una cuenta {@code MEDICO} que apunta al médico indicado.
     *
     * @param medicoId identificador del médico que se intenta asociar
     * @return cuerpo JSON de la petición
     */
    private static String usuarioMedicoConMedicoDe(UUID medicoId) {
        return """
                {"email":"cuenta.medico@example.com","rol":"MEDICO","medicoId":"%s","nombre":"Administración"}
                """.formatted(medicoId);
    }

    /**
     * Ejecuta la petición con el token indicado.
     *
     * @param peticion petición a ejecutar
     * @param token    token Bearer del rol y tenant que se quiere ejercer
     * @return resultado de la petición
     * @throws Exception si MockMvc no puede ejecutarla
     */
    private ResultActions ejecutar(MockHttpServletRequestBuilder peticion, String token) throws Exception {
        return mockMvc.perform(peticion.header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    /**
     * Construye la petición de un método y una ruta dados.
     *
     * @param metodo verbo HTTP
     * @param ruta   ruta de la petición
     * @param cuerpo cuerpo JSON o {@code null} si la operación no lleva cuerpo
     * @return la petición lista para ejecutarse
     */
    private static MockHttpServletRequestBuilder peticion(String metodo, String ruta, String cuerpo) {
        MockHttpServletRequestBuilder constructor = switch (metodo) {
            case "GET" -> get(ruta);
            case "POST" -> post(ruta);
            case "PUT" -> put(ruta);
            case "PATCH" -> patch(ruta);
            case "DELETE" -> delete(ruta);
            default -> throw new IllegalArgumentException("Método no soportado en las pruebas: " + metodo);
        };
        if (cuerpo != null) {
            constructor.contentType(MediaType.APPLICATION_JSON).content(cuerpo);
        }
        return constructor;
    }

    /**
     * Extrae el campo {@code id} del cuerpo de una respuesta.
     *
     * @param resultado resultado de la petición
     * @return el identificador creado
     * @throws Exception si el cuerpo no puede leerse
     */
    private static String idDe(MvcResult resultado) throws Exception {
        return JsonPath.read(resultado.getResponse().getContentAsString(), "$.id");
    }

    /**
     * Sonda independiente de S3/S4: la tabla se deriva del pedido, no de las listas del test.
     * Cuerpo "{}" en las escrituras: la autorización corre antes de la validación.
     *
     * @throws Exception si una aserción de MockMvc falla
     */
    @Test
    @DisplayName("SONDA S3/S4: recepción obtiene exactamente las catorce celdas de la tabla")
    void matrizDeRecepcionSegunLaTablaS3() throws Exception {
        String org = organizacionA.getId().toString();
        String con = consultorioA.getId().toString();
        String med = medicoA.getId().toString();
        String hor = UUID.randomUUID().toString();
        String pac = UUID.randomUUID().toString();
        String usr = UUID.randomUUID().toString();
        String tabla = """
                POST   /api/v1/organizaciones                     DENEGADA
                GET    /api/v1/organizaciones                     DENEGADA
                GET    /api/v1/organizaciones/{org}               PERMITIDA
                PUT    /api/v1/organizaciones/{org}               DENEGADA
                DELETE /api/v1/organizaciones/{org}               DENEGADA
                POST   /api/v1/organizaciones/{org}/consultorios  DENEGADA
                GET    /api/v1/organizaciones/{org}/consultorios  PERMITIDA
                GET    /api/v1/consultorios/{con}                 PERMITIDA
                PUT    /api/v1/consultorios/{con}                 DENEGADA
                DELETE /api/v1/consultorios/{con}                 DENEGADA
                POST   /api/v1/consultorios/{con}/activar         DENEGADA
                POST   /api/v1/organizaciones/{org}/medicos       DENEGADA
                GET    /api/v1/organizaciones/{org}/medicos       PERMITIDA
                GET    /api/v1/medicos/{med}                      PERMITIDA
                PUT    /api/v1/medicos/{med}                      DENEGADA
                DELETE /api/v1/medicos/{med}                      DENEGADA
                POST   /api/v1/medicos/{med}/activar              DENEGADA
                POST   /api/v1/medicos/{med}/horarios             DENEGADA
                GET    /api/v1/medicos/{med}/horarios             PERMITIDA
                GET    /api/v1/horarios/{hor}                     PERMITIDA
                PUT    /api/v1/horarios/{hor}                     DENEGADA
                DELETE /api/v1/horarios/{hor}                     DENEGADA
                POST   /api/v1/medicos/{med}/consultorios         DENEGADA
                GET    /api/v1/medicos/{med}/consultorios         PERMITIDA
                DELETE /api/v1/medicos/{med}/consultorios/{con}   DENEGADA
                POST   /api/v1/organizaciones/{org}/pacientes     PERMITIDA
                GET    /api/v1/organizaciones/{org}/pacientes     PERMITIDA
                GET    /api/v1/pacientes/{pac}                    PERMITIDA
                PUT    /api/v1/pacientes/{pac}                    PERMITIDA
                DELETE /api/v1/pacientes/{pac}                    PERMITIDA
                POST   /api/v1/pacientes/{pac}/activar            PERMITIDA
                POST   /api/v1/organizaciones/{org}/usuarios      DENEGADA
                GET    /api/v1/organizaciones/{org}/usuarios      DENEGADA
                GET    /api/v1/usuarios/{usr}                     DENEGADA
                PUT    /api/v1/usuarios/{usr}                     DENEGADA
                DELETE /api/v1/usuarios/{usr}                     DENEGADA
                POST   /api/v1/usuarios/{usr}/activar             DENEGADA
                """;
        int permitidas = 0;
        int denegadas = 0;
        for (String linea : tabla.strip().split("\\n")) {
            String[] partes = linea.strip().split("\\s+");
            String metodo = partes[0];
            String ruta = partes[1].replace("{org}", org).replace("{con}", con).replace("{med}", med)
                    .replace("{hor}", hor).replace("{pac}", pac).replace("{usr}", usr);
            var resultado = ejecutar(peticion(metodo, ruta,
                    "GET".equals(metodo) || "DELETE".equals(metodo) ? null : "{}"), tokenRecepcionA);
            if ("PERMITIDA".equals(partes[2])) {
                permitidas++;
                assertThat(resultado.andReturn().getResponse().getStatus())
                        .as("S3 concede %s %s a RECEPCIONISTA: no puede ser 403", metodo, ruta)
                        .isNotEqualTo(403);
            } else {
                denegadas++;
                afirmar403(resultado, ruta);
            }
        }
        assertThat(permitidas).as("S3 concede catorce celdas a recepción").isEqualTo(14);
        assertThat(denegadas).as("las otras veintitrés quedan denegadas").isEqualTo(23);
    }

    /**
     * Sonda de S2: rol fuera del contrato responde 401 genérico aunque la ruta exista
     * y el tenant sea el correcto.
     *
     * @throws Exception si una aserción de MockMvc falla
     */
    @Test
    @DisplayName("SONDA S2: un token SUPERADMIN responde 401 genérico donde recepción sí entra")
    void rolInventadoResponde401Generico() throws Exception {
        String token = ClaveRsaDePrueba.tokenPara("SUPERADMIN", organizacionA.getId());
        ejecutar(get("/api/v1/pacientes/" + pacienteA.getId()), token)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.codigo").value(401))
                .andExpect(jsonPath("$.mensaje").value(
                        com.intoglobe.clinicas.security.SecurityErrorResponder.MENSAJE_TOKEN_INVALIDO));
    }
}
