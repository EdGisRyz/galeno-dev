package com.intoglobe.clinicas.service;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;

import com.intoglobe.clinicas.exception.AgendaDeOtroMedicoException;
import com.intoglobe.clinicas.exception.CitaNoAtendidaException;
import com.intoglobe.clinicas.exception.NotaCerradaException;
import com.intoglobe.clinicas.exception.NotaNoCerradaException;
import com.intoglobe.clinicas.exception.ResourceNotFoundException;
import com.intoglobe.clinicas.model.CanceladaPor;
import com.intoglobe.clinicas.model.Cita;
import com.intoglobe.clinicas.model.Consultorio;
import com.intoglobe.clinicas.model.EstadoCita;
import com.intoglobe.clinicas.model.Medico;
import com.intoglobe.clinicas.model.NotaConsulta;
import com.intoglobe.clinicas.model.Organizacion;
import com.intoglobe.clinicas.model.Paciente;
import com.intoglobe.clinicas.model.PlanTipo;
import com.intoglobe.clinicas.model.RolUsuario;
import com.intoglobe.clinicas.model.Usuario;
import com.intoglobe.clinicas.repository.CitaRepository;
import com.intoglobe.clinicas.repository.NotaConsultaRepository;
import com.intoglobe.clinicas.repository.UsuarioRepository;
import com.intoglobe.clinicas.security.AuthenticatedUser;
import com.intoglobe.clinicas.security.MedicoDelActor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Pruebas unitarias de {@link NotaConsultaService}: las reglas de escritura del expediente —alta sobre una
 * cita atendida, edición solo del borrador, cierre idempotente y corrección como registro nuevo— sin
 * contexto de Spring.
 *
 * <p>Los tres repositorios se simulan y las entidades con aspecto de registro persistido son espías de
 * Mockito: la identidad la asigna Hibernate y el módulo prohíbe poblar por reflexión. Lo que se fija aquí es
 * el comportamiento observable de cada regla: qué se escribe, qué se rechaza, con qué excepción y —en todo
 * rechazo— que no se guardó ni se mutó el registro.</p>
 *
 * <p>El mapeo de status vive en el traductor de errores y el alcance por rol en la matriz de seguridad, y cada
 * uno se ejercita en su capa. El alta duplicada es la excepción: la rechaza la restricción única de la V13 y
 * aquí solo se comprueba que el servicio no la convierte en otro error.</p>
 */
@ExtendWith(MockitoExtension.class)
class NotaConsultaServiceTest {

    private static final UUID ORGANIZACION_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID USUARIO_ID = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final UUID CITA_ID = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final UUID MEDICO_ID = UUID.fromString("66666666-6666-4666-8666-666666666666");
    private static final UUID NOTA_ID = UUID.fromString("88888888-8888-4888-8888-888888888888");
    private static final UUID CORRECCION_ID =
            UUID.fromString("99999999-9999-4999-8999-999999999999");

    /** Colega de la misma organización: su cita es la que un médico no puede documentar. */
    private static final UUID OTRO_MEDICO_ID = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");

    /** Cuenta que firmó la original: puede no ser la que firma la corrección. */
    private static final UUID AUTOR_ID = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");

    private static final OffsetDateTime FECHA_DE_LA_CITA =
            OffsetDateTime.of(2027, 3, 1, 9, 0, 0, 0, ZoneOffset.UTC);

    /** Cierre de la original de las pruebas: es el estado que habilita corregirla. */
    private static final OffsetDateTime CIERRE =
            OffsetDateTime.of(2027, 3, 1, 18, 0, 0, 0, ZoneOffset.UTC);

    private static final short DURACION_MIN = 30;
    private static final String MOTIVO = "Cita de control";
    private static final String CONTENIDO = "Paciente con dolor lumbar de dos semanas";
    private static final String CONTENIDO_NUEVO = "Paciente con dolor lumbar de un mes";
    private static final String CORRECCION = "Se corrige la evolución: el dolor inició hace un mes";
    private static final String MEDICO_ROLE = "MEDICO";

    /** Estados que no documentan una atención: el alta solo se acepta sobre una cita atendida. */
    private static final List<EstadoCita> ESTADOS_SIN_ATENCION = List.of(EstadoCita.SIN_CONFIRMAR,
            EstadoCita.CONFIRMADA, EstadoCita.CANCELADA, EstadoCita.REAGENDADA,
            EstadoCita.NO_ASISTIO);

    /** Roles que no escriben contenido clínico ni siquiera en su propia organización. */
    private static final List<String> ROLES_SIN_ESCRITURA = List.of("ADMIN", "RECEPCIONISTA",
            "PACIENTE");

    @Mock
    private NotaConsultaRepository notaConsultaRepository;

    @Mock
    private CitaRepository citaRepository;

    @Mock
    private UsuarioRepository usuarioRepository;

    private NotaConsultaService notaConsultaService;

    @BeforeEach
    void construirElServicio() {
        notaConsultaService = new NotaConsultaService(notaConsultaRepository, citaRepository,
                usuarioRepository, new MedicoDelActor(usuarioRepository));
    }

    // ─────────────────────────────────────────
    // Alta
    // ─────────────────────────────────────────

    @Test
    @DisplayName("el alta guarda la nota del médico de la cita con el autor del token y en borrador")
    void crear_guardaLaNotaConElAutorDelTokenYEnBorrador() {
        var escenario = escenario(EstadoCita.ATENDIDA, MEDICO_ID);
        alojarLaCita(escenario.cita());
        alojarElVinculoDelMedico();
        alojarLaCuentaDelToken(escenario.cuentaDelToken());
        alojarElAlta();

        var creada = notaConsultaService.crear(CITA_ID, actor(), CONTENIDO);

        assertThat(creada.getCita())
                .as("la nota se ancla a la cita, que es de donde se derivan paciente y organización")
                .isSameAs(escenario.cita());
        assertThat(creada.getAutor())
                .as("el autor sale del token y nunca del cuerpo de la petición")
                .isSameAs(escenario.cuentaDelToken());
        assertThat(creada.getContenido()).isEqualTo(CONTENIDO);
        assertThat(creada.getCerradaEn())
                .as("toda nota nace borrador: el cierre lo pide su propio verbo")
                .isNull();
        assertThat(creada.getCorreccionDe())
                .as("una original no corrige a nadie")
                .isNull();
        verify(usuarioRepository).buscarPorIdYOrganizacion(USUARIO_ID, ORGANIZACION_ID);
        verify(notaConsultaRepository).saveAndFlush(any(NotaConsulta.class));
    }

    @Test
    @DisplayName("el alta rechaza una cita que no se atendió, sin guardar")
    void crear_rechazaUnaCitaQueNoSeAtendioSinGuardar() {
        for (EstadoCita estado : ESTADOS_SIN_ATENCION) {
            var escenario = escenario(estado, MEDICO_ID);
            alojarLaCita(escenario.cita());
            alojarElVinculoDelMedico();

            assertThatThrownBy(() -> notaConsultaService.crear(CITA_ID, actor(), CONTENIDO))
                    .as("una nota documenta una atención que ocurrió, y la cita está en %s", estado)
                    .isInstanceOf(CitaNoAtendidaException.class)
                    .hasMessageContaining(estado.name())
                    .hasMessageContaining("ATENDIDA");
        }
        afirmarQueNoGuardo();
    }

    @Test
    @DisplayName("el alta rechaza la cita de otro médico, sin guardar")
    void crear_rechazaLaCitaDeOtroMedicoSinGuardar() {
        var escenario = escenario(EstadoCita.ATENDIDA, OTRO_MEDICO_ID);
        alojarLaCita(escenario.cita());
        alojarElVinculoDelMedico();

        assertThatThrownBy(() -> notaConsultaService.crear(CITA_ID, actor(), CONTENIDO))
                .as("el expediente pertenece al paciente, pero lo escribe el médico de esa cita")
                .isInstanceOf(AgendaDeOtroMedicoException.class);
        afirmarQueNoGuardo();
    }

    @Test
    @DisplayName("el alta responde como inexistente la cita de otra organización, sin guardar")
    void crear_rechazaUnaCitaDeOtraOrganizacionSinGuardar() {
        when(citaRepository.buscarPorIdYOrganizacion(CITA_ID, ORGANIZACION_ID))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> notaConsultaService.crear(CITA_ID, actor(), CONTENIDO))
                .as("un 403 confirmaría que esa cita existe en otra clínica")
                .isInstanceOf(ResourceNotFoundException.class);
        afirmarQueNoGuardo();
    }

    @Test
    @DisplayName("la segunda original de la misma cita la rechaza la unicidad, sin otro error de por medio")
    void crear_dejaElRechazoDeLaSegundaOriginalALaRestriccionUnica() {
        var escenario = escenario(EstadoCita.ATENDIDA, MEDICO_ID);
        alojarLaCita(escenario.cita());
        alojarElVinculoDelMedico();
        alojarLaCuentaDelToken(escenario.cuentaDelToken());
        when(notaConsultaRepository.saveAndFlush(any(NotaConsulta.class)))
                .thenThrow(new DataIntegrityViolationException("could not execute statement "
                        + "[Unique index or primary key violation: \"public."
                        + "uq_nota_consulta_cita_original_index_9 on public.nota_consulta(cita_id) "
                        + "values (X'44', 1)\"]"));

        assertThatThrownBy(() -> notaConsultaService.crear(CITA_ID, actor(), CONTENIDO))
                .as("una sola original por cita: la restricción es la última palabra y el traductor "
                        + "publica ese rechazo como conflicto, no como error interno")
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("uq_nota_consulta_cita_original");
    }

    // ─────────────────────────────────────────
    // Edición del borrador
    // ─────────────────────────────────────────

    @Test
    @DisplayName("la edición escribe el contenido del borrador y no toca el resto de la nota")
    void actualizar_escribeElContenidoDelBorradorYSoloEso() {
        var escenario = escenario(EstadoCita.ATENDIDA, MEDICO_ID);
        var borrador = nota(escenario, CONTENIDO);
        alojarLaNota(NOTA_ID, borrador);
        alojarElVinculoDelMedico();
        alojarLaEdicion();

        var actualizada = notaConsultaService.actualizar(NOTA_ID, actor(), CONTENIDO_NUEVO);

        assertThat(actualizada.getContenido()).isEqualTo(CONTENIDO_NUEVO);
        assertThat(actualizada.getCita()).isSameAs(escenario.cita());
        assertThat(actualizada.getAutor())
                .as("editar el texto no cambia quién respondió por el registro")
                .isSameAs(escenario.otroAutor());
        assertThat(actualizada.getCorreccionDe()).isNull();
        assertThat(actualizada.getCerradaEn()).isNull();
    }

    @Test
    @DisplayName("la edición de una nota cerrada es un conflicto, sin guardar ni reescribir el contenido")
    void actualizar_rechazaUnaNotaCerradaSinGuardar() {
        var escenario = escenario(EstadoCita.ATENDIDA, MEDICO_ID);
        var cerrada = notaCerrada(escenario, CONTENIDO);
        alojarLaNota(NOTA_ID, cerrada);
        alojarElVinculoDelMedico();

        assertThatThrownBy(() -> notaConsultaService.actualizar(NOTA_ID, actor(), CONTENIDO_NUEVO))
                .as("lo cerrado no se reescribe y el mensaje dice cómo se enmienda")
                .isInstanceOf(NotaCerradaException.class)
                .hasMessageContaining("corrección");
        assertThat(cerrada.getContenido())
                .as("un rechazo no puede dejar el contenido a medio escribir")
                .isEqualTo(CONTENIDO);
        assertThat(cerrada.getCerradaEn().toInstant()).isEqualTo(CIERRE.toInstant());
        afirmarQueNoGuardo();
    }

    @Test
    @DisplayName("la edición de un borrador que es corrección comprueba la propiedad contra su original")
    void actualizar_sobreUnaCorreccionCompruebaLaPropiedadEnSuOriginal() {
        var escenario = escenario(EstadoCita.ATENDIDA, MEDICO_ID);
        var original = notaCerrada(escenario, CONTENIDO);
        var correccion = correccion(escenario, CORRECCION, original);
        alojarLaNota(CORRECCION_ID, correccion);
        alojarElVinculoDelMedico();
        alojarLaEdicion();

        var actualizada = notaConsultaService.actualizar(CORRECCION_ID, actor(), CONTENIDO_NUEVO);

        assertThat(actualizada.getContenido()).isEqualTo(CONTENIDO_NUEVO);
        assertThat(actualizada.getCorreccionDe())
                .as("la corrección sigue apuntando a su original")
                .isSameAs(original);
        assertThat(actualizada.getCita())
                .as("la corrección no lleva cita propia")
                .isNull();
    }

    @Test
    @DisplayName("la edición de un borrador de otro médico es un rechazo de propiedad, sin guardar")
    void actualizar_rechazaLaNotaDeOtroMedicoSinGuardar() {
        var escenario = escenario(EstadoCita.ATENDIDA, OTRO_MEDICO_ID);
        var borrador = nota(escenario, CONTENIDO);
        alojarLaNota(NOTA_ID, borrador);
        alojarElVinculoDelMedico();

        assertThatThrownBy(() -> notaConsultaService.actualizar(NOTA_ID, actor(), CONTENIDO_NUEVO))
                .as("la propiedad se comprueba contra la cita de la nota")
                .isInstanceOf(AgendaDeOtroMedicoException.class);
        assertThat(borrador.getContenido()).isEqualTo(CONTENIDO);
        afirmarQueNoGuardo();
    }

    // ─────────────────────────────────────────
    // Cierre
    // ─────────────────────────────────────────

    @Test
    @DisplayName("el cierre marca la fecha del servidor sin tocar el contenido")
    void cerrar_marcaLaFechaSinTocarElContenido() {
        var escenario = escenario(EstadoCita.ATENDIDA, MEDICO_ID);
        var borrador = nota(escenario, CONTENIDO);
        alojarLaNota(NOTA_ID, borrador);
        alojarElVinculoDelMedico();
        alojarLaEdicion();

        var cerrada = notaConsultaService.cerrar(NOTA_ID, actor());

        assertThat(cerrada.getCerradaEn()).isNotNull();
        assertThat(cerrada.getContenido())
                .as("cerrar no es editar: el contenido queda como se escribió")
                .isEqualTo(CONTENIDO);
        verify(notaConsultaRepository).save(any(NotaConsulta.class));
    }

    @Test
    @DisplayName("el cierre es idempotente: la segunda vez conserva la marca de la primera")
    void cerrar_dosVecesConservaLaPrimeraMarca() {
        var escenario = escenario(EstadoCita.ATENDIDA, MEDICO_ID);
        var borrador = nota(escenario, CONTENIDO);
        alojarLaNota(NOTA_ID, borrador);
        alojarElVinculoDelMedico();
        alojarLaEdicion();

        var primeraVez = notaConsultaService.cerrar(NOTA_ID, actor());
        var marcaOriginal = primeraVez.getCerradaEn();
        var segundaVez = notaConsultaService.cerrar(NOTA_ID, actor());

        assertThat(segundaVez).isSameAs(primeraVez);
        assertThat(segundaVez.getCerradaEn())
                .as("la fecha de cierre cuenta la retención: repetir el verbo no la mueve")
                .isEqualTo(marcaOriginal);
        assertThat(segundaVez.getContenido()).isEqualTo(CONTENIDO);
    }

    @Test
    @DisplayName("el cierre de una nota ya cerrada no mueve la marca que tenía")
    void cerrar_sobreUnaNotaYaCerradaNoMueveLaMarca() {
        var escenario = escenario(EstadoCita.ATENDIDA, MEDICO_ID);
        var cerrada = notaCerrada(escenario, CONTENIDO);
        alojarLaNota(NOTA_ID, cerrada);
        alojarElVinculoDelMedico();
        alojarLaEdicion();

        var devuelta = notaConsultaService.cerrar(NOTA_ID, actor());

        assertThat(devuelta.getCerradaEn())
                .as("la marca existente se conserva: reescribirla correría el plazo de retención")
                .isEqualTo(CIERRE);
        assertThat(devuelta.getContenido()).isEqualTo(CONTENIDO);
    }

    // ─────────────────────────────────────────
    // Corrección
    // ─────────────────────────────────────────
    @Test
    @DisplayName("la corrección de una cerrada crea la fila nueva firmada por el médico, sin tocar el original")
    void corregir_creaLaFilaNuevaFirmadaPorElMedicoDeLaCitaSinTocarElOriginal() {
        var escenario = escenario(EstadoCita.ATENDIDA, MEDICO_ID);
        var original = notaCerrada(escenario, CONTENIDO);
        alojarLaNota(NOTA_ID, original);
        alojarElVinculoDelMedico();
        alojarLaCuentaDelToken(escenario.cuentaDelToken());
        alojarElAlta();

        var nueva = notaConsultaService.corregir(NOTA_ID, actor(), CORRECCION);

        assertThat(nueva.getCita())
                .as("la corrección no repite la cita: la base no acepta una corrección con cita_id")
                .isNull();
        assertThat(nueva.getCorreccionDe())
                .as("la fila nueva apunta al registro que corrige")
                .isSameAs(original);
        assertThat(nueva.getAutor())
                .as("firma quien atiende hoy la cita, aunque no sea el autor del original")
                .isSameAs(escenario.cuentaDelToken());
        assertThat(escenario.cuentaDelToken().getId())
                .as("el autor del original es otra cuenta: no se exige autoría")
                .isNotEqualTo(AUTOR_ID);
        assertThat(nueva.getContenido()).isEqualTo(CORRECCION);
        assertThat(nueva.getCerradaEn())
                .as("la corrección nace borrador y se cierra por su propio verbo")
                .isNull();
        assertThat(original.getContenido())
                .as("el original nunca se reescribe: la historia es la fila nueva")
                .isEqualTo(CONTENIDO);
        assertThat(original.getCerradaEn().toInstant()).isEqualTo(CIERRE.toInstant());
        verify(notaConsultaRepository, never()).save(any(NotaConsulta.class));
        verify(notaConsultaRepository).saveAndFlush(any(NotaConsulta.class));
    }

    @Test
    @DisplayName("la corrección de un borrador es un conflicto, sin guardar")
    void corregir_rechazaUnBorradorSinGuardar() {
        var escenario = escenario(EstadoCita.ATENDIDA, MEDICO_ID);
        var borrador = nota(escenario, CONTENIDO);
        alojarLaNota(NOTA_ID, borrador);
        alojarElVinculoDelMedico();

        assertThatThrownBy(() -> notaConsultaService.corregir(NOTA_ID, actor(), CORRECCION))
                .as("lo que se corrige es el original cerrado; el borrador se edita directamente")
                .isInstanceOf(NotaNoCerradaException.class)
                .hasMessageContaining("borrador");
        afirmarQueNoGuardo();
    }

    @Test
    @DisplayName("una corrección no corrige a otra corrección: siempre se corrige la original")
    void corregir_rechazaCorregirUnaCorreccionSinGuardar() {
        var escenario = escenario(EstadoCita.ATENDIDA, MEDICO_ID);
        var original = notaCerrada(escenario, CONTENIDO);
        var correccionCerrada = correccionCerrada(escenario, CORRECCION, original);
        alojarLaNota(CORRECCION_ID, correccionCerrada);
        alojarElVinculoDelMedico();

        assertThatThrownBy(() -> notaConsultaService.corregir(CORRECCION_ID, actor(), CORRECCION))
                .as("corregir la corrección dejaría el expediente con dos cadenas paralelas")
                .isInstanceOf(NotaNoCerradaException.class)
                .hasMessageContaining("original");
        assertThat(correccionCerrada.getContenido()).isEqualTo(CORRECCION);
        afirmarQueNoGuardo();
    }

    @Test
    @DisplayName("la corrección de la cita de otro médico es un rechazo de propiedad, sin guardar")
    void corregir_rechazaLaNotaDeOtroMedicoSinGuardar() {
        var escenario = escenario(EstadoCita.ATENDIDA, OTRO_MEDICO_ID);
        var original = notaCerrada(escenario, CONTENIDO);
        alojarLaNota(NOTA_ID, original);
        alojarElVinculoDelMedico();

        assertThatThrownBy(() -> notaConsultaService.corregir(NOTA_ID, actor(), CORRECCION))
                .as("en una corrección la cita se lee a través de la original")
                .isInstanceOf(AgendaDeOtroMedicoException.class);
        afirmarQueNoGuardo();
    }

    @Test
    @DisplayName("la corrección de una nota inexistente es un inexistente")
    void corregir_rechazaUnaNotaInexistente() {
        when(notaConsultaRepository.buscarPorIdYOrganizacion(NOTA_ID, ORGANIZACION_ID))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> notaConsultaService.corregir(NOTA_ID, actor(), CORRECCION))
                .isInstanceOf(ResourceNotFoundException.class);
        afirmarQueNoGuardo();
    }

    // ─────────────────────────────────────────
    // Roles y rechazos
    // ─────────────────────────────────────────

    @Test
    @DisplayName("quien no atiende no escribe el expediente: ni administración, ni recepción, ni paciente")
    void losRolesQueNoAtiendenNoEscribenElExpediente() {
        for (String rol : ROLES_SIN_ESCRITURA) {
            assertThatThrownBy(() -> notaConsultaService.crear(CITA_ID, actor(rol), CONTENIDO))
                    .as("el expediente es dato clínico y %s no lo crea", rol)
                    .isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> notaConsultaService.actualizar(NOTA_ID, actor(rol), CONTENIDO))
                    .as("%s no edita la nota de una consulta", rol)
                    .isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> notaConsultaService.cerrar(NOTA_ID, actor(rol)))
                    .as("%s no cierra la nota de una consulta", rol)
                    .isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> notaConsultaService.corregir(NOTA_ID, actor(rol), CORRECCION))
                    .as("%s no firma correcciones", rol)
                    .isInstanceOf(AccessDeniedException.class);
        }
        verifyNoInteractions(notaConsultaRepository, citaRepository);
    }

    @Test
    @DisplayName("un rechazo no escribe ni deja a medio escribir el registro")
    void unRechazoNoEscribeNiMutaElRegistro() {
        var escenario = escenario(EstadoCita.ATENDIDA, MEDICO_ID);
        var cerrada = notaCerrada(escenario, CONTENIDO);
        var borrador = nota(escenario, CORRECCION);
        alojarElVinculoDelMedico();
        when(notaConsultaRepository.buscarPorIdYOrganizacion(NOTA_ID, ORGANIZACION_ID))
                .thenReturn(Optional.of(cerrada));
        when(notaConsultaRepository.buscarPorIdYOrganizacion(CORRECCION_ID, ORGANIZACION_ID))
                .thenReturn(Optional.of(borrador));

        assertThatThrownBy(() -> notaConsultaService.actualizar(NOTA_ID, actor(), CONTENIDO_NUEVO))
                .isInstanceOf(NotaCerradaException.class);
        assertThatThrownBy(() -> notaConsultaService.corregir(CORRECCION_ID, actor(),
                CONTENIDO_NUEVO))
                .isInstanceOf(NotaNoCerradaException.class);

        assertThat(cerrada.getContenido()).isEqualTo(CONTENIDO);
        assertThat(cerrada.getCerradaEn().toInstant()).isEqualTo(CIERRE.toInstant());
        assertThat(borrador.getContenido()).isEqualTo(CORRECCION);
        assertThat(borrador.getCerradaEn()).isNull();
        afirmarQueNoGuardo();
    }

    // ─────────────────────────────────────────
    // Auxiliares
    // ─────────────────────────────────────────

    /** Cita y cuentas de una prueba: la cita deriva la organización y el paciente que la nota no repite. */
    private record Escenario(Cita cita, Usuario cuentaDelToken, Usuario otroAutor) {
    }

    /**
     * Monta la cita en el estado pedido con el médico indicado. El médico se simula porque el servicio lee su
     * identificador para decidir la propiedad; la cita y las demás entidades no exponen identidad aquí.
     */
    private static Escenario escenario(EstadoCita estado, UUID medicoId) {
        var organizacion = new Organizacion("Clínica de pruebas", PlanTipo.SOLO, null);
        var paciente = new Paciente(organizacion, "Paciente de pruebas", null, null, null, null, null);
        var consultorio = new Consultorio(organizacion, "Consultorio de pruebas", null, null);
        var medico = spy(new Medico(organizacion, consultorio, "Dra. de pruebas", null, null, null,
                new BigDecimal("600.00")));
        lenient().doReturn(medicoId).when(medico).getId();
        var cita = new Cita(organizacion, paciente, medico, consultorio, FECHA_DE_LA_CITA,
                DURACION_MIN, MOTIVO);
        switch (estado) {
            case SIN_CONFIRMAR -> {
                // La columna ya nace en este estado: no hay operación que aplicar.
            }
            case CONFIRMADA -> cita.confirmar();
            case ATENDIDA -> cita.marcarAtendida();
            case NO_ASISTIO -> cita.marcarNoAsistio();
            case CANCELADA -> cita.cancelar("Reprogramada por viaje", FECHA_DE_LA_CITA,
                    CanceladaPor.ADMIN);
            case REAGENDADA -> cita.marcarReagendada();
        }
        return new Escenario(cita,
                usuario(organizacion, medico, USUARIO_ID, "medica@prueba.test"),
                usuario(organizacion, medico, AUTOR_ID, "autora@prueba.test"));
    }

    private static Usuario usuario(Organizacion organizacion, Medico medico, UUID id, String email) {
        var cuenta = spy(new Usuario(organizacion, medico, "Dra. de pruebas", null, email,
                RolUsuario.MEDICO, UUID.randomUUID()));
        lenient().doReturn(id).when(cuenta).getId();
        return cuenta;
    }

    /** La original la firma otra cuenta médica: la corrección no exige ser el autor. */
    private static NotaConsulta nota(Escenario escenario, String contenido) {
        return new NotaConsulta(escenario.cita(), escenario.otroAutor(), contenido);
    }

    private static NotaConsulta notaCerrada(Escenario escenario, String contenido) {
        var nota = nota(escenario, contenido);
        nota.cerrar(CIERRE);
        return nota;
    }

    /** La corrección nace con la cita nula y llega a ella por su original. */
    private static NotaConsulta correccion(Escenario escenario, String contenido,
            NotaConsulta original) {
        return new NotaConsulta(escenario.cuentaDelToken(), contenido, original);
    }

    private static NotaConsulta correccionCerrada(Escenario escenario, String contenido,
            NotaConsulta original) {
        var correccion = correccion(escenario, contenido, original);
        correccion.cerrar(CIERRE.plusHours(1));
        return correccion;
    }

    private static AuthenticatedUser actor() {
        return actor(MEDICO_ROLE);
    }

    private static AuthenticatedUser actor(String rol) {
        return new AuthenticatedUser(USUARIO_ID, "medica@prueba.test", rol, ORGANIZACION_ID, null);
    }

    private void alojarLaCita(Cita cita) {
        when(citaRepository.buscarPorIdYOrganizacion(CITA_ID, ORGANIZACION_ID))
                .thenReturn(Optional.of(cita));
    }

    private void alojarLaNota(UUID id, NotaConsulta nota) {
        when(notaConsultaRepository.buscarPorIdYOrganizacion(id, ORGANIZACION_ID))
                .thenReturn(Optional.of(nota));
    }

    /** La cuenta no trae el claim del médico: la propiedad cae al vínculo de la cuenta, como en producción. */
    private void alojarElVinculoDelMedico() {
        when(usuarioRepository.buscarMedicoIdDeLaCuentaAutenticada(USUARIO_ID, ORGANIZACION_ID))
                .thenReturn(Optional.of(MEDICO_ID));
    }

    private void alojarLaCuentaDelToken(Usuario cuenta) {
        when(usuarioRepository.buscarPorIdYOrganizacion(USUARIO_ID, ORGANIZACION_ID))
                .thenReturn(Optional.of(cuenta));
    }

    /** Alta y corrección insertan, y el flush es lo que deja la fila con su identidad. */
    private void alojarElAlta() {
        when(notaConsultaRepository.saveAndFlush(any(NotaConsulta.class)))
                .thenAnswer(invocacion -> invocacion.getArgument(0));
    }

    private void alojarLaEdicion() {
        when(notaConsultaRepository.save(any(NotaConsulta.class)))
                .thenAnswer(invocacion -> invocacion.getArgument(0));
    }

    /** Ninguna operación rechazada puede escribir, y el alta y la corrección no comparten verbo de guardado. */
    private void afirmarQueNoGuardo() {
        verify(notaConsultaRepository, never()).save(any(NotaConsulta.class));
        verify(notaConsultaRepository, never()).saveAndFlush(any(NotaConsulta.class));
    }
}
