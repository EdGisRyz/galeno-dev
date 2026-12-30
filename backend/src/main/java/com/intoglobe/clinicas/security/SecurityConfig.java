package com.intoglobe.clinicas.security;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.servlet.HandlerMapping;

import com.intoglobe.clinicas.config.CorsConfig;

import jakarta.servlet.DispatcherType;
import tools.jackson.databind.json.JsonMapper;

/**
 * Cadena de filtros cerrada de la API.
 *
 * <p>Salvo las rutas públicas, toda petición exige un token RS256 emitido por el AuthService: el
 * backend solo valida la firma, nunca emite tokens ni guarda contraseñas (ADR-008). El
 * {@code tenantId} y el {@code role} salen de los claims y el path nunca es fuente de verdad
 * (ADR-013).</p>
 *
 * <h2>Rutas públicas</h2>
 *
 * <p>La documentación ({@code /v3/api-docs/**}, {@code /swagger-ui/**}, {@code /swagger-ui.html}),
 * {@code /error} y las dos celdas del onboarding. El onboarding es la única escritura pública —quien
 * registra una clínica no tiene cuenta todavía, y el alta crea su organización y su primer
 * administrador en una transacción—, así que {@code POST /organizaciones} sigue cerrada. Verbo y
 * ruta exactos, sin comodines ni la ruta padre, porque el riesgo de un {@code permitAll} es abrir de
 * más: {@code OnboardingRutasPublicasTest} vigila los verbos, los segmentos de más y las demás
 * escrituras. La documentación se apaga por configuración, no aquí —springdoc está deshabilitado en
 * {@code application.yml} y solo el perfil {@code dev} lo enciende—, y el {@code permitAll()} de
 * {@code /error} publica el estado de un reenvío del contenedor y nunca la excepción ni la traza
 * (ADR-014).</p>
 *
 * <h2>Fallback: deny-by-default</h2>
 *
 * <p>La cadena <strong>no</strong> termina en {@code anyRequest().authenticated()} sino en
 * {@link DenyByDefaultAuthorizationManager}, que cierra toda ruta con controlador y sin regla
 * explícita para <em>todos</em> los roles: lo demás queda cerrado por omisión. Ese manager resuelve
 * la otra mitad del contrato: una ruta inexistente responde {@code 401} sin token y el {@code 404}
 * del framework con token, nunca {@code 403}; y ese {@code 404} exige que el despacho de
 * {@code ERROR} esté permitido, porque el contenedor lo reenvía a {@code /error} y el reenvío vuelve
 * a pasar por esta cadena.</p>
 *
 * <h2>Matriz de autorización por rol</h2>
 *
 * <p>La matriz de ADR-013, aplicada celda por celda en la cadena y ejercida por
 * {@code AislamientoYMatrizRbacTest}. «Propio tenant» tiene dos mitades: aquí se exige el rol y
 * {@link TenantAccessGuard} exige que el {@code organizacionId} del path coincida con el
 * {@code tenantId} del token, <strong>sin excepción para {@code ADMIN}</strong>. La lectura de la
 * organización por id es de los tres roles de personal; su {@code PUT} y su {@code DELETE}, como la
 * colección, son solo de {@code ADMIN}. Los recursos pedidos por id se filtran por organización en
 * la capa de datos: {@code 404} cuando son de otro tenant, para no revelar que existen. Un rol sin
 * permiso recibe {@code 403} con el {@code ErrorResponse} habitual, que escribe
 * {@link RestAccessDeniedHandler}.</p>
 *
 * <h2>Segunda capa: lo que esta cadena no puede aplicar</h2>
 *
 * <p>Depende del estado de la base, así que la aplican los servicios contra el {@code tenantId} y el
 * {@code medicoId} del claim. {@code HorarioMedicoService} y {@code MedicoConsultorioService}
 * responden {@code 404} por el médico o el bloque de otra organización —para no revelar que
 * existe— y {@code 403} cuando un token {@code MEDICO} opera sobre la agenda de otro médico de la
 * misma; {@code RECEPCIONISTA} solo lee esas rutas, y las de consultorios asignados ni llevan
 * {@code organizacionId} en el path. {@code UsuarioService} responde {@code 403} cuando el path no
 * es el del claim, {@code 404} por una cuenta o un médico de otra organización y aplica las dos
 * reglas de la propia cuenta. {@code CitaService} responde {@code 404} por la cita de otra
 * organización, {@code 403} cuando un token {@code MEDICO} opera la agenda de un colega o su cuenta
 * no tiene médico asociado, y {@code 403} con su propio motivo cuando un {@code MEDICO} intenta en su
 * propia cita un estado que no es la atención: ahí el estado sería válido y lo que falta es el
 * permiso, así que no es el {@code 409} de la matriz. {@code NotaConsultaService} aplica el mismo
 * criterio al expediente: {@code 404} por la nota, la cita o el paciente de otra organización,
 * {@code 403} cuando un {@code MEDICO} escribe sobre la cita de un colega —en una corrección, sobre
 * la cita de su original— y lectura sin límite de autor dentro de la organización.
 * {@code PacienteService} aplica el mismo
 * criterio: {@code 403} si el path no es el del claim (delega en
 * {@link TenantAccessGuard#exigirMismoTenant}) y {@code 404} por
 * un paciente de otra organización, que es la misma respuesta que un identificador inexistente
 * (ADR-013, ADR-021). Ninguna de esas respuestas confirma que el recurso ajeno exista.</p>
 *
 * <h2>El alta de organizaciones está bloqueada, y es deliberado</h2>
 *
 * <p>{@code POST /organizaciones} responde {@code 403} a <strong>los cuatro roles</strong> mediante
 * {@code denyAll()} (decisión de producto, 2026-10-29). No es un descuido ni una celda pendiente:
 * con el aislamiento por tenant de esta matriz, la organización recién creada quedaría
 * <em>inalcanzable</em> para quien la creó —el {@code 201} devolvía un {@code Location} que respondía
 * {@code 403} a la lectura, al alta de hijos y a la baja, porque el {@code tenantId} del token nunca
 * es la organización nueva—, dejando una fila activa huérfana. El alta de una clínica entra por el
 * onboarding público.</p>
 *
 * <p><strong>No lo «arregles» volviendo a conceder el alta a {@code ADMIN}.</strong> El controlador
 * y el service se conservan intactos para ese flujo; reabrir la celda exige una prueba de que la
 * organización creada es alcanzable.</p>
 *
 * <p>{@code PACIENTE} recibe {@code 403} en las cincuenta operaciones porque no se emiten
 * tokens {@code PACIENTE} —el rol existe en el schema, para una implementación futura—: cuando se
 * emitan necesitarán sus celdas aquí. {@code RECEPCIONISTA} tiene las suyas en la tabla; lo que no
 * tiene es escritura sobre agenda, catálogo, cuentas ni organización, y esas celdas responden
 * {@code 403} con el contrato de error. Tampoco hay rutas {@code /api/v1/auth/**} que permitir: este
 * backend no emite tokens, el emisor es un servicio externo y el cliente habla con él directamente.
 * Y CSRF sigue deshabilitado con sesión {@code STATELESS} porque el token viaja en la cabecera
 * {@code Authorization}, no en una cookie de este backend; la del refresh es del emisor, con su
 * propia protección CSRF (ADR-011).</p>
 */
@Configuration
@EnableWebSecurity
@Import(CorsConfig.class)
public class SecurityConfig {

    /** Rutas de documentación abiertas; inertes mientras springdoc esté apagado fuera de {@code dev}. */
    private static final String[] RUTAS_PUBLICAS = {
            "/v3/api-docs/**",
            "/swagger-ui/**",
            "/swagger-ui.html"
    };

    /** Ruta base de organizaciones, dueña de consultorios y médicos en las rutas anidadas. */
    private static final String RUTA_ORGANIZACIONES = "/api/v1/organizaciones";

    /** Ruta base de los consultorios pedidos por id y de su reactivación. */
    private static final String RUTA_CONSULTORIOS = "/api/v1/consultorios";

    /** Ruta base de los médicos pedidos por id y de su reactivación. */
    private static final String RUTA_MEDICOS = "/api/v1/medicos";

    /** Ruta base de los bloques de disponibilidad pedidos por id. */
    private static final String RUTA_HORARIOS = "/api/v1/horarios";

    /** Ruta base de los pacientes pedidos por id y de su reactivación. */
    private static final String RUTA_PACIENTES = "/api/v1/pacientes";

    /** Ruta base de las cuentas de usuario pedidas por id y de su reactivación. */
    private static final String RUTA_USUARIOS = "/api/v1/usuarios";

    /** Ruta base de las citas pedidas por id y de sus tres verbos de ciclo de vida. */
    private static final String RUTA_CITAS = "/api/v1/citas";

    /** Ruta base de la nota de consulta pedida por id, de su cierre y de sus correcciones. */
    private static final String RUTA_NOTAS = "/api/v1/notas";

    /** Ruta del catálogo CIE-10, de solo lectura y sin organización que acotar. */
    private static final String RUTA_CIE10 = "/api/v1/cie10";

    /** Ruta base de los medicamentos de la receta pedidos por id, y de su suspensión y reactivación. */
    private static final String RUTA_PRESCRIPCIONES = "/api/v1/prescripciones";

    /** Ruta de la retención del expediente, de solo lectura y sin organización en el path. */
    private static final String RUTA_RETENCION = "/api/v1/retencion";

    /** Ruta base del onboarding público: el alta de una clínica y el catálogo de planes. */
    private static final String RUTA_ONBOARDING = "/api/v1/onboarding";

    /**
     * Las dos rutas públicas del onboarding, con nombre propio para que la compuerta de seguridad
     * las reconozca.
     *
     * <p>No se suman a {@link #RUTAS_PUBLICAS} porque esa constante se aplica sin verbo y cada celda
     * necesita el suyo —el alta solo {@code POST} y el catálogo solo {@code GET}—. El orden es parte
     * del contrato: {@code [0]} es el alta y {@code [1]} el catálogo, y
     * {@code OnboardingRutasPublicasTest} fija ambas rutas y ambos verbos. El nombre completo es el
     * motivo que acepta {@code scripts/verificar-seguridad.sh}, que compara identificadores enteros y
     * no subcadenas.</p>
     */
    private static final String[] RUTAS_PUBLICAS_DE_ONBOARDING = {
            RUTA_ONBOARDING + "/registro-clinica",
            RUTA_ONBOARDING + "/planes"
    };

    /** Endpoint de error del contenedor, servido por {@code RestErrorController}. */
    private static final String RUTA_ERROR = "/error";

    /** Rol que administra los datos de su propia organización. */
    private static final String ROL_ADMIN = "ADMIN";

    /** Rol que lee los datos de su propia organización y escribe solo su propia agenda. */
    private static final String ROL_MEDICO = "MEDICO";

    /** Rol de personal del mostrador: consulta y administra las fichas de paciente de su tenant. */
    private static final String ROL_RECEPCIONISTA = "RECEPCIONISTA";

    /**
     * Define la única cadena de filtros de la aplicación: documentación y error públicos, la
     * matriz de autorización por rol, deny-by-default para el resto, CORS con credenciales y
     * errores de seguridad dentro del contrato {@code ErrorResponse}.
     *
     * <p>Las reglas se agrupan por módulo para que se lean como la matriz. Ninguna se solapa con
     * otra —cada una fija verbo y ruta—, así que el orden no cambia el resultado; lo que no está
     * declarado queda cerrado por {@link DenyByDefaultAuthorizationManager}, que además deja pasar
     * el {@code 404} de una ruta inexistente en lugar de disfrazarlo de {@code 403}.</p>
     *
     * @param http                  configuración de seguridad web de Spring Security
     * @param jwtAuthenticationFilter filtro que valida el token Bearer RS256
     * @param entryPoint            respuesta {@code 401} con el contrato de error
     * @param accessDeniedHandler   respuesta {@code 403} con el contrato de error
     * @param mapeosDeHandler       mapeos de MVC con los que el fallback decide si la ruta
     *                              tiene controlador (se resuelven de forma perezosa)
     * @return la cadena de filtros cerrada
     * @throws Exception si Spring Security no puede construir la cadena
     */
    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            JwtAuthenticationFilter jwtAuthenticationFilter,
            RestAuthenticationEntryPoint entryPoint,
            RestAccessDeniedHandler accessDeniedHandler,
            ObjectProvider<HandlerMapping> mapeosDeHandler) throws Exception {
        http
                .cors(Customizer.withDefaults())
                .csrf(csrf -> csrf.disable())
                .sessionManagement(sesion -> sesion.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(autorizacion -> autorizacion
                        // El reenvío de error vuelve a pasar por esta cadena: sin la regla, un 404
                        // del framework se convertiría en 403.
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        // /error responde el ErrorResponse del proyecto (404 si no hay error que
                        // representar).
                        .requestMatchers(RUTA_ERROR).permitAll()
                        .requestMatchers(RUTAS_PUBLICAS).permitAll()
                        // Onboarding: verbo y ruta exactos; un comodín o la ruta padre abrirían rutas
                        // que nadie pidió.
                        .requestMatchers(HttpMethod.POST, RUTAS_PUBLICAS_DE_ONBOARDING[0]).permitAll()
                        .requestMatchers(HttpMethod.GET, RUTAS_PUBLICAS_DE_ONBOARDING[1]).permitAll()
                        // Lecturas compartidas por los tres roles de personal de su propio tenant.
                        .requestMatchers(HttpMethod.GET, RUTA_ORGANIZACIONES + "/*/consultorios")
                        .hasAnyRole(ROL_ADMIN, ROL_MEDICO, ROL_RECEPCIONISTA)
                        .requestMatchers(HttpMethod.GET, RUTA_ORGANIZACIONES + "/*/medicos")
                        .hasAnyRole(ROL_ADMIN, ROL_MEDICO, ROL_RECEPCIONISTA)
                        .requestMatchers(HttpMethod.GET, RUTA_CONSULTORIOS + "/*")
                        .hasAnyRole(ROL_ADMIN, ROL_MEDICO, ROL_RECEPCIONISTA)
                        .requestMatchers(HttpMethod.GET, RUTA_MEDICOS + "/*")
                        .hasAnyRole(ROL_ADMIN, ROL_MEDICO, ROL_RECEPCIONISTA)
                        // Altas y mutaciones anidadas: solo ADMIN de su propio tenant.
                        .requestMatchers(HttpMethod.POST, RUTA_ORGANIZACIONES + "/*/consultorios")
                        .hasRole(ROL_ADMIN)
                        .requestMatchers(HttpMethod.POST, RUTA_ORGANIZACIONES + "/*/medicos")
                        .hasRole(ROL_ADMIN)
                        // Mutaciones por id: solo ADMIN. La reactivación se nombra aparte porque
                        // POST /consultorios/* y POST /medicos/* no la alcanzan, son dos segmentos.
                        .requestMatchers(HttpMethod.PUT, RUTA_CONSULTORIOS + "/*").hasRole(ROL_ADMIN)
                        .requestMatchers(HttpMethod.DELETE, RUTA_CONSULTORIOS + "/*").hasRole(ROL_ADMIN)
                        .requestMatchers(HttpMethod.POST, RUTA_CONSULTORIOS + "/*/activar")
                        .hasRole(ROL_ADMIN)
                        .requestMatchers(HttpMethod.PUT, RUTA_MEDICOS + "/*").hasRole(ROL_ADMIN)
                        .requestMatchers(HttpMethod.DELETE, RUTA_MEDICOS + "/*").hasRole(ROL_ADMIN)
                        .requestMatchers(HttpMethod.POST, RUTA_MEDICOS + "/*/activar")
                        .hasRole(ROL_ADMIN)
                        // Organizaciones: el alta se declara con denyAll() para que la celda quede
                        // auditada aquí, no por ausencia de regla. Colección y escrituras, solo ADMIN;
                        // lectura por id, los tres roles de personal.
                        .requestMatchers(HttpMethod.POST, RUTA_ORGANIZACIONES).denyAll()
                        .requestMatchers(HttpMethod.GET, RUTA_ORGANIZACIONES).hasRole(ROL_ADMIN)
                        .requestMatchers(HttpMethod.GET, RUTA_ORGANIZACIONES + "/*")
                        .hasAnyRole(ROL_ADMIN, ROL_MEDICO, ROL_RECEPCIONISTA)
                        .requestMatchers(HttpMethod.PUT, RUTA_ORGANIZACIONES + "/*").hasRole(ROL_ADMIN)
                        .requestMatchers(HttpMethod.DELETE, RUTA_ORGANIZACIONES + "/*").hasRole(ROL_ADMIN)
                        // Horarios: ADMIN y MEDICO escriben y RECEPCIONISTA solo lee (decisión de
                        // producto, 2026-11-16); el acotamiento lo aplica HorarioMedicoService.
                        .requestMatchers(HttpMethod.GET, RUTA_MEDICOS + "/*/horarios")
                        .hasAnyRole(ROL_ADMIN, ROL_MEDICO, ROL_RECEPCIONISTA)
                        .requestMatchers(HttpMethod.POST, RUTA_MEDICOS + "/*/horarios")
                        .hasAnyRole(ROL_ADMIN, ROL_MEDICO)
                        .requestMatchers(HttpMethod.GET, RUTA_HORARIOS + "/*")
                        .hasAnyRole(ROL_ADMIN, ROL_MEDICO, ROL_RECEPCIONISTA)
                        .requestMatchers(HttpMethod.PUT, RUTA_HORARIOS + "/*")
                        .hasAnyRole(ROL_ADMIN, ROL_MEDICO)
                        .requestMatchers(HttpMethod.DELETE, RUTA_HORARIOS + "/*")
                        .hasAnyRole(ROL_ADMIN, ROL_MEDICO)
                        // Consultorios asignados: el ADMIN los asigna y los retira; MEDICO ve los
                        // suyos y RECEPCIONISTA consulta dónde atiende.
                        .requestMatchers(HttpMethod.GET, RUTA_MEDICOS + "/*/consultorios")
                        .hasAnyRole(ROL_ADMIN, ROL_MEDICO, ROL_RECEPCIONISTA)
                        .requestMatchers(HttpMethod.POST, RUTA_MEDICOS + "/*/consultorios")
                        .hasRole(ROL_ADMIN)
                        .requestMatchers(HttpMethod.DELETE, RUTA_MEDICOS + "/*/consultorios/*")
                        .hasRole(ROL_ADMIN)
                        // Pacientes: ADMIN y RECEPCIONISTA escriben, MEDICO solo lee; el acotamiento
                        // por organización lo aplica PacienteService.
                        .requestMatchers(HttpMethod.GET, RUTA_ORGANIZACIONES + "/*/pacientes")
                        .hasAnyRole(ROL_ADMIN, ROL_MEDICO, ROL_RECEPCIONISTA)
                        .requestMatchers(HttpMethod.GET, RUTA_PACIENTES + "/*")
                        .hasAnyRole(ROL_ADMIN, ROL_MEDICO, ROL_RECEPCIONISTA)
                        .requestMatchers(HttpMethod.POST, RUTA_ORGANIZACIONES + "/*/pacientes")
                        .hasAnyRole(ROL_ADMIN, ROL_RECEPCIONISTA)
                        .requestMatchers(HttpMethod.PUT, RUTA_PACIENTES + "/*")
                        .hasAnyRole(ROL_ADMIN, ROL_RECEPCIONISTA)
                        .requestMatchers(HttpMethod.DELETE, RUTA_PACIENTES + "/*")
                        .hasAnyRole(ROL_ADMIN, ROL_RECEPCIONISTA)
                        .requestMatchers(HttpMethod.POST, RUTA_PACIENTES + "/*/activar")
                        .hasAnyRole(ROL_ADMIN, ROL_RECEPCIONISTA)
                        // Usuarios: las cuentas son exclusivas de ADMIN; el acotamiento y las reglas
                        // de la propia cuenta las aplica UsuarioService.
                        .requestMatchers(HttpMethod.GET, RUTA_ORGANIZACIONES + "/*/usuarios")
                        .hasRole(ROL_ADMIN)
                        .requestMatchers(HttpMethod.POST, RUTA_ORGANIZACIONES + "/*/usuarios")
                        .hasRole(ROL_ADMIN)
                        .requestMatchers(HttpMethod.GET, RUTA_USUARIOS + "/*").hasRole(ROL_ADMIN)
                        .requestMatchers(HttpMethod.PUT, RUTA_USUARIOS + "/*").hasRole(ROL_ADMIN)
                        .requestMatchers(HttpMethod.DELETE, RUTA_USUARIOS + "/*").hasRole(ROL_ADMIN)
                        .requestMatchers(HttpMethod.POST, RUTA_USUARIOS + "/*/activar").hasRole(ROL_ADMIN)
                        // Citas: el mostrador y la administración operan la agenda completa; el
                        // médico agenda y lee la suya propia y solo registra la atención, y esa
                        // mitad la aplica CitaService contra el vínculo y el rol del token
                        // (`exigirAgendaPropia` ya rechaza a un MEDICO que intente agendar para
                        // otro). PACIENTE no lleva celda: la ausencia la cierra el fallback.
                        .requestMatchers(HttpMethod.POST, RUTA_ORGANIZACIONES + "/*/citas")
                        .hasAnyRole(ROL_ADMIN, ROL_MEDICO, ROL_RECEPCIONISTA)
                        .requestMatchers(HttpMethod.GET, RUTA_MEDICOS + "/*/citas")
                        .hasAnyRole(ROL_ADMIN, ROL_MEDICO, ROL_RECEPCIONISTA)
                        .requestMatchers(HttpMethod.GET, RUTA_CITAS + "/*")
                        .hasAnyRole(ROL_ADMIN, ROL_MEDICO, ROL_RECEPCIONISTA)
                        .requestMatchers(HttpMethod.PATCH, RUTA_CITAS + "/*/estado")
                        .hasAnyRole(ROL_ADMIN, ROL_MEDICO, ROL_RECEPCIONISTA)
                        .requestMatchers(HttpMethod.POST, RUTA_CITAS + "/*/cancelar")
                        .hasAnyRole(ROL_ADMIN, ROL_RECEPCIONISTA)
                        .requestMatchers(HttpMethod.POST, RUTA_CITAS + "/*/reprogramar")
                        .hasAnyRole(ROL_ADMIN, ROL_RECEPCIONISTA)
                        // Expediente: el contenido clínico es exclusivo del médico, tanto para
                        // escribirlo como para leerlo —confidencialidad clínica (NOM-004)—; ni ADMIN
                        // ni RECEPCIONISTA entran, y PACIENTE queda cerrado por el fallback.
                        .requestMatchers(HttpMethod.POST, RUTA_CITAS + "/*/notas")
                        .hasRole(ROL_MEDICO)
                        .requestMatchers(HttpMethod.GET, RUTA_CITAS + "/*/notas")
                        .hasRole(ROL_MEDICO)
                        .requestMatchers(HttpMethod.GET, RUTA_PACIENTES + "/*/notas")
                        .hasRole(ROL_MEDICO)
                        .requestMatchers(HttpMethod.GET, RUTA_NOTAS + "/*")
                        .hasRole(ROL_MEDICO)
                        .requestMatchers(HttpMethod.PUT, RUTA_NOTAS + "/*").hasRole(ROL_MEDICO)
                        .requestMatchers(HttpMethod.POST, RUTA_NOTAS + "/*/cerrar")
                        .hasRole(ROL_MEDICO)
                        .requestMatchers(HttpMethod.POST, RUTA_NOTAS + "/*/correcciones")
                        .hasRole(ROL_MEDICO)
                        // Historia clínica (antecedentes): mismo criterio que el expediente, exclusiva
                        // del médico tanto para leerla como para escribirla.
                        .requestMatchers(HttpMethod.GET, RUTA_PACIENTES + "/*/historia-clinica")
                        .hasRole(ROL_MEDICO)
                        .requestMatchers(HttpMethod.PUT, RUTA_PACIENTES + "/*/historia-clinica")
                        .hasRole(ROL_MEDICO)
                        // Catálogo CIE-10: de solo lectura y sin organización que acotar; solo lo
                        // necesita quien escribe diagnósticos.
                        .requestMatchers(HttpMethod.GET, RUTA_CIE10 + "/buscar")
                        .hasRole(ROL_MEDICO)
                        // Receta estructurada: mismo criterio que el expediente, exclusiva del médico
                        // tanto para escribirla como para leerla.
                        .requestMatchers(HttpMethod.POST, RUTA_NOTAS + "/*/prescripciones")
                        .hasRole(ROL_MEDICO)
                        .requestMatchers(HttpMethod.GET, RUTA_NOTAS + "/*/prescripciones")
                        .hasRole(ROL_MEDICO)
                        .requestMatchers(HttpMethod.POST, RUTA_PRESCRIPCIONES + "/*/suspender")
                        .hasRole(ROL_MEDICO)
                        .requestMatchers(HttpMethod.POST, RUTA_PRESCRIPCIONES + "/*/reactivar")
                        .hasRole(ROL_MEDICO)
                        // Retención del expediente: administrativa, no clínica, y por eso exclusiva
                        // de ADMIN y no de MEDICO como el resto del expediente.
                        .requestMatchers(HttpMethod.GET, RUTA_RETENCION + "/candidatos-a-purga")
                        .hasRole(ROL_ADMIN)
                        // Deny-by-default (ADR-013): lo no declarado queda cerrado; una ruta
                        // inexistente conserva el 401/404.
                        .anyRequest().access(new DenyByDefaultAuthorizationManager(mapeosDeHandler)))
                .exceptionHandling(excepciones -> excepciones
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    /**
     * Expone la guardia de tenant que usan los controladores para validar el
     * {@code organizacionId} del path contra el claim (ADR-021).
     *
     * <p>Es bean de esta configuración y no {@code @Component} para que las rebanadas
     * {@code @WebMvcTest} que importan {@link SecurityConfig} tengan la misma guardia real que
     * producción, sin depender del escaneo de componentes.</p>
     *
     * @return la guardia de tenant sin estado
     */
    @Bean
    public TenantAccessGuard tenantAccessGuard() {
        return new TenantAccessGuard();
    }

    /**
     * Crea el entry point del {@code 401}.
     *
     * @param jsonMapper serializador con el que se escribe el {@code ErrorResponse}
     * @return entry point con el contrato de error de la API
     */
    @Bean
    public RestAuthenticationEntryPoint restAuthenticationEntryPoint(JsonMapper jsonMapper) {
        return new RestAuthenticationEntryPoint(jsonMapper);
    }

    /**
     * Crea el manejador del {@code 403} de la cadena de filtros.
     *
     * @param jsonMapper serializador con el que se escribe el {@code ErrorResponse}
     * @return manejador con el contrato de error de la API
     */
    @Bean
    public RestAccessDeniedHandler restAccessDeniedHandler(JsonMapper jsonMapper) {
        return new RestAccessDeniedHandler(jsonMapper);
    }

    /**
     * Crea el filtro de validación RS256 a partir de la configuración de la aplicación.
     *
     * <p>Las tres propiedades se leen del entorno y una propiedad ausente o con un placeholder sin
     * resolver se trata como no configurada: en un arranque normal no puede ocurrir, porque
     * {@link AuthKeyStartupConfig} impide arrancar sin clave en cualquier perfil.</p>
     *
     * @param entorno    entorno del que se leen {@code auth.public.key}, {@code auth.issuer} y
     *                   {@code auth.audience}
     * @param jsonMapper serializador con el que se escribe el {@code ErrorResponse} del 401
     * @param resolutor  traductor de slug a UUID, como proveedor para que las rebanadas
     *                   {@code @WebMvcTest} —que no levantan JPA— arranquen: sin resolutor, el
     *                   filtro rechaza cerrado cualquier claim con forma de slug
     * @return el filtro listo para insertarse en la cadena
     */
    @Bean
    public JwtAuthenticationFilter jwtAuthenticationFilter(Environment entorno, JsonMapper jsonMapper,
            ObjectProvider<ResolutorDeTenant> resolutor) {
        return new JwtAuthenticationFilter(
                AuthPublicKey.valorConfigurado(entorno, AuthPublicKey.PROPIEDAD_CLAVE),
                AuthPublicKey.valorConfigurado(entorno, AuthPublicKey.PROPIEDAD_ISSUER),
                AuthPublicKey.valorConfigurado(entorno, AuthPublicKey.PROPIEDAD_AUDIENCE),
                jsonMapper,
                resolutor.getIfAvailable());
    }
}
