package com.intoglobe.clinicas.exception;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import com.intoglobe.clinicas.dto.response.ErrorResponse;
import com.intoglobe.clinicas.security.SecurityErrorResponder;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Traduce las excepciones conocidas de la API al {@link ErrorResponse} único de la plataforma. Los
 * mensajes son resúmenes de negocio en español y nunca incluyen stacktraces ni detalles del parser
 * de JSON: no se filtra implementación al cliente (ADR-013).
 *
 * <p><strong>409 es conflicto con el estado, 400 es petición mal formada.</strong> En los conflictos el
 * mensaje es parte de la regla —dice qué choca y qué hacer—, mientras que el {@code 400} de validación
 * publica el texto de la restricción o el nombre del campo. También traduce las excepciones de
 * autorización de Spring Security ({@link AccessDeniedException} y {@link AuthorizationDeniedException})
 * al mismo {@code 403} de la cadena de filtros: son las que lanza una denegación producida
 * <em>dentro</em> de un controlador, como la de {@link com.intoglobe.clinicas.security.TenantAccessGuard}.
 * Sin este mapeo Spring respondería con su formato por defecto.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger REGISTRO = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private static final Map<String, String> MENSAJES_POR_CODIGO = Map.of(
            "NotBlank", "no puede estar vacío",
            "NotNull", "es obligatorio",
            "Size", "tiene una longitud fuera del rango permitido");

    /** Nombre del atributo que toda restricción de Jakarta Validation declara. */
    private static final String ATRIBUTO_MENSAJE = "message";

    private static final String MENSAJE_CUERPO_INVALIDO =
            "El cuerpo de la petición no es válido o está mal formado";

    /**
     * Restricción de unicidad del correo dentro de la organización
     * ({@code usuario_organizacion_id_email_key}, migración V2). Su nombre es único en el esquema y
     * por eso sirve para saber si un error de integridad es el correo repetido o cualquier otra cosa.
     */
    private static final String RESTRICCION_CORREO_UNICO_POR_ORGANIZACION =
            "usuario_organizacion_id_email_key";

    /**
     * Restricción de unicidad de la CURP dentro de la organización
     * ({@code paciente_organizacion_id_curp_key}, migración V8). Es la última frontera: el servicio
     * comprueba la CURP antes de guardar, pero dos altas simultáneas pueden pasar las dos la
     * comprobación.
     */
    private static final String RESTRICCION_CURP_UNICA_POR_ORGANIZACION =
            "paciente_organizacion_id_curp_key";

    /**
     * Responde 404 cuando la organización solicitada no existe.
     *
     * @param excepcion excepción de negocio con el mensaje seguro
     * @param peticion  petición que originó el error
     * @return respuesta 404 con {@link ErrorResponse}
     */
    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<ErrorResponse> manejarNoEncontrado(
            ResourceNotFoundException excepcion, HttpServletRequest peticion) {
        return construir(HttpStatus.NOT_FOUND, excepcion.getMessage(), peticion);
    }

    /**
     * Responde 403 cuando un {@code MEDICO} opera sobre la agenda de un colega o su cuenta no tiene médico
     * asociado. No se traduce como {@code AccessDeniedException} porque esa respuesta usa el mensaje
     * genérico de seguridad y aquí el motivo debe llegar al cliente: sin él no puede distinguir un permiso
     * que le falta de un vínculo que su administración debe crear.
     *
     * @param excepcion excepción de negocio con el mensaje seguro
     * @param peticion  petición que originó el error
     * @return respuesta 403 con {@link ErrorResponse}
     */
    @ExceptionHandler(AgendaDeOtroMedicoException.class)
    public ResponseEntity<ErrorResponse> manejarAgendaDeOtroMedico(
            AgendaDeOtroMedicoException excepcion, HttpServletRequest peticion) {
        return construir(HttpStatus.FORBIDDEN, excepcion.getMessage(), peticion);
    }

    /**
     * Responde 403 cuando un {@code MEDICO} escribe la nota de la cita de un colega. Tiene mensaje propio
     * porque el de la agenda nombraría otra cosa: aquí lo que falta no es una cita propia, sino el permiso
     * sobre el expediente de esa consulta.
     *
     * @param excepcion excepción de negocio con el mensaje seguro
     * @param peticion  petición que originó el error
     * @return respuesta 403 con {@link ErrorResponse}
     */
    @ExceptionHandler(NotaDeOtroMedicoException.class)
    public ResponseEntity<ErrorResponse> manejarNotaDeOtroMedico(
            NotaDeOtroMedicoException excepcion, HttpServletRequest peticion) {
        return construir(HttpStatus.FORBIDDEN, excepcion.getMessage(), peticion);
    }

    /**
     * Responde 403 cuando una cuenta intenta darse de baja o cambiarse el rol a sí misma. No se traduce
     * como {@code AccessDeniedException} porque esa respuesta usa el mensaje genérico de seguridad y
     * aquí el motivo debe llegar al cliente: es la única forma de que entienda que lo haga otra cuenta.
     *
     * @param excepcion excepción de negocio con el mensaje seguro
     * @param peticion  petición que originó el error
     * @return respuesta 403 con {@link ErrorResponse}
     */
    @ExceptionHandler(OperacionSobreLaPropiaCuentaException.class)
    public ResponseEntity<ErrorResponse> manejarOperacionSobreLaPropiaCuenta(
            OperacionSobreLaPropiaCuentaException excepcion, HttpServletRequest peticion) {
        return construir(HttpStatus.FORBIDDEN, excepcion.getMessage(), peticion);
    }

    /**
     * Responde 403 cuando un rol pide sobre una cita una operación que no le toca —marcar un estado que no
     * es la atención, o cualquiera de los verbos del ciclo que no le corresponde—. No es el 409 de
     * {@link TransicionDeEstadoNoPermitidaException}: el estado pedido puede ser válido para otro rol, y lo
     * que falta es el permiso, así que el mensaje explica el rol y la operación en lugar de la matriz.
     *
     * @param excepcion excepción de negocio con el mensaje seguro
     * @param peticion  petición que originó el error
     * @return respuesta 403 con {@link ErrorResponse}
     */
    @ExceptionHandler(OperacionDeCitaNoPermitidaParaElRolException.class)
    public ResponseEntity<ErrorResponse> manejarOperacionDeCitaNoPermitidaParaElRol(
            OperacionDeCitaNoPermitidaParaElRolException excepcion, HttpServletRequest peticion) {
        return construir(HttpStatus.FORBIDDEN, excepcion.getMessage(), peticion);
    }

    /**
     * Responde 409 cuando el correo ya está ocupado dentro de la organización: la petición está bien
     * formada y lo que choca es el estado, y el mensaje explica que el mismo correo sí puede existir
     * en otra organización.
     *
     * @param excepcion excepción de negocio con el mensaje seguro
     * @param peticion  petición que originó el error
     * @return respuesta 409 con {@link ErrorResponse}
     */
    @ExceptionHandler(CorreoDuplicadoEnOrganizacionException.class)
    public ResponseEntity<ErrorResponse> manejarCorreoDuplicado(
            CorreoDuplicadoEnOrganizacionException excepcion, HttpServletRequest peticion) {
        return construir(HttpStatus.CONFLICT, excepcion.getMessage(), peticion);
    }

    /**
     * Responde 409 cuando la CURP ya está ocupada dentro de la organización: como el correo repetido,
     * el formato lo validó el DTO y lo que choca es el estado.
     *
     * @param excepcion excepción de negocio con el mensaje seguro
     * @param peticion  petición que originó el error
     * @return respuesta 409 con {@link ErrorResponse}
     */
    @ExceptionHandler(CurpDuplicadaEnOrganizacionException.class)
    public ResponseEntity<ErrorResponse> manejarCurpDuplicada(
            CurpDuplicadaEnOrganizacionException excepcion, HttpServletRequest peticion) {
        return construir(HttpStatus.CONFLICT, excepcion.getMessage(), peticion);
    }

    /**
     * Responde 409 cuando la operación dejaría a la organización sin ninguna cuenta administradora
     * activa. El mensaje propio es parte de la regla: el administrador necesita saber que es la última
     * y que debe nombrar otra antes de continuar.
     *
     * @param excepcion excepción de negocio con el mensaje seguro
     * @param peticion  petición que originó el error
     * @return respuesta 409 con {@link ErrorResponse}
     */
    @ExceptionHandler(UltimaAdministradoraException.class)
    public ResponseEntity<ErrorResponse> manejarUltimaAdministradora(
            UltimaAdministradoraException excepcion, HttpServletRequest peticion) {
        return construir(HttpStatus.CONFLICT, excepcion.getMessage(), peticion);
    }

    /**
     * Responde 409 cuando la operación intenta retirar de un médico un consultorio que no se puede
     * retirar. Cubre las dos reglas: el consultorio principal y el que todavía tiene bloques de horario
     * suyos —la clave {@code horario_medico_consultorio_asignado_fkey} de la migración V6 lo impediría
     * con un error de integridad, que llegaría al cliente como 500—.
     *
     * @param excepcion excepción de negocio con el mensaje seguro
     * @param peticion  petición que originó el error
     * @return respuesta 409 con {@link ErrorResponse}
     */
    @ExceptionHandler(ConsultorioNoRetirableException.class)
    public ResponseEntity<ErrorResponse> manejarConsultorioNoRetirable(
            ConsultorioNoRetirableException excepcion, HttpServletRequest peticion) {
        return construir(HttpStatus.CONFLICT, excepcion.getMessage(), peticion);
    }

    /**
     * Responde 409 cuando se intenta dar de baja el consultorio principal de un médico activo: la
     * primera mitad de la invariante «un médico activo tiene un consultorio principal activo». Si el
     * único médico que lo tiene como principal está inactivo, la baja se permite.
     *
     * @param excepcion excepción de negocio con el mensaje seguro
     * @param peticion  petición que originó el error
     * @return respuesta 409 con {@link ErrorResponse}
     */
    @ExceptionHandler(ConsultorioPrincipalConMedicoActivoException.class)
    public ResponseEntity<ErrorResponse> manejarConsultorioPrincipalConMedicoActivo(
            ConsultorioPrincipalConMedicoActivoException excepcion, HttpServletRequest peticion) {
        return construir(HttpStatus.CONFLICT, excepcion.getMessage(), peticion);
    }

    /**
     * Responde 409 cuando se intenta reactivar un médico cuyo consultorio principal está dado de baja:
     * sin este rechazo, el estado incoherente se colaría dando de baja el consultorio de un médico
     * inactivo y reactivando después al médico.
     *
     * @param excepcion excepción de negocio con el mensaje seguro
     * @param peticion  petición que originó el error
     * @return respuesta 409 con {@link ErrorResponse}
     */
    @ExceptionHandler(MedicoConConsultorioPrincipalInactivoException.class)
    public ResponseEntity<ErrorResponse> manejarMedicoConConsultorioPrincipalInactivo(
            MedicoConConsultorioPrincipalInactivoException excepcion, HttpServletRequest peticion) {
        return construir(HttpStatus.CONFLICT, excepcion.getMessage(), peticion);
    }

    /**
     * Responde 409 cuando se intenta crear o modificar un bloque de la agenda de un médico dado de
     * baja. Borrar un bloque no pasa por aquí: limpiar datos de un médico que ya no atiende tiene que
     * ser posible.
     *
     * @param excepcion excepción de negocio con el mensaje seguro
     * @param peticion  petición que originó el error
     * @return respuesta 409 con {@link ErrorResponse}
     */
    @ExceptionHandler(AgendaDeMedicoInactivoException.class)
    public ResponseEntity<ErrorResponse> manejarAgendaDeMedicoInactivo(
            AgendaDeMedicoInactivoException excepcion, HttpServletRequest peticion) {
        return construir(HttpStatus.CONFLICT, excepcion.getMessage(), peticion);
    }

    /**
     * Responde 409 cuando se intenta crear un bloque —o moverlo— a un consultorio dado de baja: la
     * petición está bien formada y el consultorio existe, y lo que choca es su estado.
     *
     * @param excepcion excepción de negocio con el mensaje seguro
     * @param peticion  petición que originó el error
     * @return respuesta 409 con {@link ErrorResponse}
     */
    @ExceptionHandler(ConsultorioInactivoParaBloqueException.class)
    public ResponseEntity<ErrorResponse> manejarConsultorioInactivoParaBloque(
            ConsultorioInactivoParaBloqueException excepcion, HttpServletRequest peticion) {
        return construir(HttpStatus.CONFLICT, excepcion.getMessage(), peticion);
    }

    /**
     * Responde 409 cuando el bloque de horario apunta a un consultorio que no está asignado al médico:
     * la regla «primero asignar, después agendar». La clave
     * {@code horario_medico_consultorio_asignado_fkey} de la V6 lo impediría con un error de integridad
     * que llegaría como 500, y el mensaje dice qué hacer.
     *
     * @param excepcion excepción de negocio con el mensaje seguro
     * @param peticion  petición que originó el error
     * @return respuesta 409 con {@link ErrorResponse}
     */
    @ExceptionHandler(ConsultorioNoAsignadoAlMedicoException.class)
    public ResponseEntity<ErrorResponse> manejarConsultorioNoAsignadoAlMedico(
            ConsultorioNoAsignadoAlMedicoException excepcion, HttpServletRequest peticion) {
        return construir(HttpStatus.CONFLICT, excepcion.getMessage(), peticion);
    }

    /**
     * Responde 400 cuando la actualización intenta reasignar el consultorio de un médico a otro
     * distinto del actual: depende del estado de la base —compara el consultorio enviado con el
     * persistido—, así que no es expresable con anotaciones del DTO.
     *
     * @param excepcion excepción de negocio con el mensaje seguro
     * @param peticion  petición que originó el error
     * @return respuesta 400 con {@link ErrorResponse}
     */
    @ExceptionHandler(CambioDeConsultorioNoPermitidoException.class)
    public ResponseEntity<ErrorResponse> manejarCambioDeConsultorioNoPermitido(
            CambioDeConsultorioNoPermitidoException excepcion, HttpServletRequest peticion) {
        return construir(HttpStatus.BAD_REQUEST, excepcion.getMessage(), peticion);
    }

    /**
     * Responde 400 cuando el bloque de disponibilidad tiene el rango horario invertido o vacío: compara
     * dos campos del cuerpo, así que no es expresable con anotaciones del DTO.
     *
     * @param excepcion excepción de negocio con el mensaje seguro
     * @param peticion  petición que originó el error
     * @return respuesta 400 con {@link ErrorResponse}
     */
    @ExceptionHandler(RangoHorarioInvalidoException.class)
    public ResponseEntity<ErrorResponse> manejarRangoHorarioInvalido(
            RangoHorarioInvalidoException excepcion, HttpServletRequest peticion) {
        return construir(HttpStatus.BAD_REQUEST, excepcion.getMessage(), peticion);
    }

    /**
     * Responde 400 cuando la duración de consulta no pertenece al conjunto permitido: el schema declara
     * el CHECK, pero un choque contra él llegaría como error de integridad.
     *
     * @param excepcion excepción de negocio con el mensaje seguro
     * @param peticion  petición que originó el error
     * @return respuesta 400 con {@link ErrorResponse}
     */
    @ExceptionHandler(DuracionConsultaInvalidaException.class)
    public ResponseEntity<ErrorResponse> manejarDuracionConsultaInvalida(
            DuracionConsultaInvalidaException excepcion, HttpServletRequest peticion) {
        return construir(HttpStatus.BAD_REQUEST, excepcion.getMessage(), peticion);
    }

    /**
     * Responde 400 cuando una cuenta con rol {@code MEDICO} no indica su médico: la obligación depende
     * de otro campo del cuerpo, y {@code @NotNull} sobre {@code medicoId} rechazaría también a los
     * roles que legítimamente no atienden.
     *
     * @param excepcion excepción de negocio con el mensaje seguro
     * @param peticion  petición que originó el error
     * @return respuesta 400 con {@link ErrorResponse}
     */
    @ExceptionHandler(MedicoRequeridoException.class)
    public ResponseEntity<ErrorResponse> manejarMedicoRequerido(
            MedicoRequeridoException excepcion, HttpServletRequest peticion) {
        return construir(HttpStatus.BAD_REQUEST, excepcion.getMessage(), peticion);
    }

    /**
     * Responde 409 cuando una restricción de unicidad por organización rechazó la escritura: cubre el
     * correo de una cuenta ({@code usuario_organizacion_id_email_key}) y la CURP de un paciente
     * ({@code paciente_organizacion_id_curp_key}). El servicio comprueba las dos antes de escribir,
     * pero dos peticiones simultáneas pueden pasar la comprobación, y entonces la última palabra la
     * tiene el esquema: el cliente debe recibir el mismo 409, no un 500.
     *
     * <p><strong>Es la única rama que atiende {@code DataIntegrityViolationException} para esas dos
     * unicidades:</strong> si la restricción violada es cualquier otra —una clave foránea, otro
     * {@code UNIQUE}, un {@code CHECK}— se relanza intacta. Traducirla en bloque a 409 convertiría en
     * conflicto de negocio cualquier fallo de integridad de cualquier módulo. El reconocimiento se hace
     * sobre el texto del error porque el nombre aparece igual en PostgreSQL y en H2 en modo PostgreSQL,
     * sin atar el traductor al proveedor.</p>
     *
     * @param excepcion error de integridad lanzado al escribir
     * @param peticion  petición que originó el error
     * @return respuesta 409 con {@link ErrorResponse} si la restricción es una de las dos unicidades
     * @throws DataIntegrityViolationException si la restricción violada es cualquier otra
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ErrorResponse> manejarUnicidadDuplicadaEnCarrera(
            DataIntegrityViolationException excepcion, HttpServletRequest peticion) {
        if (violaAlgunaUnicidad(excepcion, RESTRICCION_CORREO_UNICO_POR_ORGANIZACION)) {
            return construir(HttpStatus.CONFLICT,
                    "Ya existe una cuenta con ese correo en esta organización. El correo es único dentro "
                            + "de la organización, aunque el mismo correo pueda tener cuentas independientes "
                            + "en otras organizaciones",
                    peticion);
        }
        if (violaAlgunaUnicidad(excepcion, RESTRICCION_CURP_UNICA_POR_ORGANIZACION)) {
            return construir(HttpStatus.CONFLICT,
                    "Ya existe un paciente con esa CURP en esta organización. La CURP es única dentro "
                            + "de la organización, aunque el mismo paciente pueda estar registrado en "
                            + "otras organizaciones. Si el paciente con esa CURP fue dado de baja, hay que "
                            + "reactivarlo en lugar de registrarlo de nuevo",
                    peticion);
        }
        // Cualquier otra violación de integridad conserva su comportamiento: no se traduce aquí.
        throw excepcion;
    }

    /**
     * Responde 400 cuando el bloque de disponibilidad se solapa con otro del mismo médico y día: compara
     * el bloque enviado con los ya agendados, así que no es expresable con anotaciones del DTO.
     *
     * @param excepcion excepción de negocio con el mensaje seguro
     * @param peticion  petición que originó el error
     * @return respuesta 400 con {@link ErrorResponse}
     */
    @ExceptionHandler(SolapamientoDeHorarioException.class)
    public ResponseEntity<ErrorResponse> manejarSolapamientoDeHorario(
            SolapamientoDeHorarioException excepcion, HttpServletRequest peticion) {
        return construir(HttpStatus.BAD_REQUEST, excepcion.getMessage(), peticion);
    }

    /**
     * Responde 400 con un resumen en español de los campos inválidos. Cada entrada es el mensaje que la
     * restricción declara, si declara uno, o el resumen por código con el nombre del campo. La
     * diferencia importa: una regla de clase se reporta sobre el nombre de un método
     * —{@code responsableInformadoCuandoHayParentesco}— y ese texto en la cara de quien consume la API
     * no dice nada, mientras que una restricción con mensaje propio ya está explicada.
     *
     * <p>Se comparan el valor y el valor por defecto del atributo: un mensaje heredado del default de la
     * anotación no es una decisión de este proyecto. Solo {@code PacienteRequest} declara {@code message}
     * hoy (su {@code @AssertTrue} de parentesco); el resto cae en {@link #MENSAJES_POR_CODIGO}.
     *
     * @param excepcion excepción con el resultado del Bean Validation
     * @param peticion  petición que originó el error
     * @return respuesta 400 con {@link ErrorResponse}
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> manejarValidacion(
            MethodArgumentNotValidException excepcion, HttpServletRequest peticion) {
        Object objetivo = excepcion.getBindingResult().getTarget();
        String resumen = excepcion.getBindingResult().getFieldErrors().stream()
                .map(error -> describirCampoInvalido(error, objetivo))
                .distinct()
                .collect(Collectors.joining("; "));
        if (resumen.isBlank()) {
            resumen = "La petición contiene datos inválidos";
        }
        return construir(HttpStatus.BAD_REQUEST, resumen, peticion);
    }

    /**
     * Texto de una entrada del resumen: el mensaje de la restricción o, si no declara uno, el resumen
     * por código con el nombre del campo al frente.
     *
     * @param error    error de campo del Bean Validation
     * @param objetivo cuerpo ya deserializado sobre el que se validó, o {@code null}
     * @return texto que se publica para ese campo
     */
    private static String describirCampoInvalido(FieldError error, Object objetivo) {
        String declarado = mensajeDeclarado(error, objetivo);
        if (declarado != null) {
            return declarado;
        }
        return "El campo " + error.getField() + " "
                + MENSAJES_POR_CODIGO.getOrDefault(error.getCode(), "es inválido");
    }

    /**
     * Mensaje que la restricción declara, o {@code null} si no declara ninguno. Se lee la anotación que
     * corresponde al código del error —que Spring nombra con el tipo de la restricción— y se compara su
     * valor con el default de la propia anotación. Los campos anidados o indexados se dejan fuera: la
     * anotación no está en el objeto que llega aquí. Cualquier fallo de reflexión cae al resumen por
     * código, que es el comportamiento anterior.
     *
     * @param error    error de campo del Bean Validation
     * @param objetivo cuerpo ya deserializado sobre el que se validó, o {@code null}
     * @return mensaje declarado por la restricción, o {@code null}
     */
    private static String mensajeDeclarado(FieldError error, Object objetivo) {
        String campo = error.getField();
        String codigo = error.getCode();
        if (objetivo == null || codigo == null || campo == null || campo.isBlank()
                || campo.indexOf('.') >= 0 || campo.indexOf('[') >= 0) {
            return null;
        }
        for (Annotation anotacion : anotacionesDeLaPropiedad(objetivo.getClass(), campo)) {
            if (!anotacion.annotationType().getSimpleName().equals(codigo)) {
                continue;
            }
            try {
                Method atributo = anotacion.annotationType().getMethod(ATRIBUTO_MENSAJE);
                Object valor = atributo.invoke(anotacion);
                Object porDefecto = atributo.getDefaultValue();
                if (valor instanceof String texto && !texto.isBlank() && !texto.equals(porDefecto)) {
                    return texto;
                }
            } catch (ReflectiveOperationException | RuntimeException excepcion) {
                // Una restricción sin atributo `message` —o una lectura imposible— no aporta texto:
                // se usa el resumen por código, que es lo que el cliente recibía antes.
                return null;
            }
        }
        return null;
    }

    /**
     * Anotaciones que la validación puede haber leído para una propiedad. Se recogen las tres formas en
     * que se declara un campo —el componente de un {@code record}, del que javac copia la anotación al
     * campo y al accesor, y el método {@code isAlgo()} sobre el que se escribe una restricción de
     * clase— para no depender de cómo se declaró cada DTO.
     *
     * @param tipo  clase del cuerpo validado
     * @param campo nombre del campo o de la propiedad tal como lo reporta Spring
     * @return anotaciones encontradas, posiblemente vacías
     */
    private static List<Annotation> anotacionesDeLaPropiedad(Class<?> tipo, String campo) {
        List<Annotation> anotaciones = new ArrayList<>();
        try {
            anotaciones.addAll(List.of(tipo.getDeclaredField(campo).getAnnotations()));
        } catch (NoSuchFieldException | RuntimeException excepcion) {
            // La propiedad puede no ser un campo: sigue con el accesor.
        }
        try {
            anotaciones.addAll(List.of(tipo.getDeclaredMethod(campo).getAnnotations()));
        } catch (NoSuchMethodException | RuntimeException excepcion) {
            // No es un accesor de `record`; sigue con las formas `getX` / `isX`.
        }
        String capitalizado = Character.toUpperCase(campo.charAt(0)) + campo.substring(1);
        for (String prefijo : new String[] {"get", "is"}) {
            try {
                anotaciones.addAll(List.of(tipo.getDeclaredMethod(prefijo + capitalizado).getAnnotations()));
            } catch (NoSuchMethodException | RuntimeException excepcion) {
                // La propiedad no se declara con ese prefijo.
            }
        }
        return anotaciones;
    }

    /**
     * Responde 400 cuando el cuerpo no puede leerse: JSON mal formado, enum o fecha con formato
     * inválido. El detalle del parser no se expone.
     *
     * @param excepcion excepción de lectura del cuerpo (no se expone su detalle)
     * @param peticion  petición que originó el error
     * @return respuesta 400 con {@link ErrorResponse}
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> manejarCuerpoIlegible(
            HttpMessageNotReadableException excepcion, HttpServletRequest peticion) {
        return construir(HttpStatus.BAD_REQUEST, MENSAJE_CUERPO_INVALIDO, peticion);
    }

    /**
     * Responde 400 cuando un parámetro de path no se puede convertir al tipo esperado, por ejemplo un
     * UUID inválido.
     *
     * @param excepcion excepción con el nombre del parámetro inválido
     * @param peticion  petición que originó el error
     * @return respuesta 400 con {@link ErrorResponse}
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ErrorResponse> manejarTipoInvalido(
            MethodArgumentTypeMismatchException excepcion, HttpServletRequest peticion) {
        return construir(HttpStatus.BAD_REQUEST,
                "El parámetro '" + excepcion.getName() + "' tiene un formato inválido", peticion);
    }

    /**
     * Responde 400 cuando falta un parámetro de consulta obligatorio. Sin este mapeo el cliente recibiría
     * el cuerpo de error del framework en vez del contrato de la casa, y el parámetro ausente es un defecto
     * de la petición —como el de formato inválido— y no un conflicto con el estado.
     *
     * @param excepcion excepción con el nombre del parámetro ausente
     * @param peticion  petición que originó el error
     * @return respuesta 400 con {@link ErrorResponse}
     */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ErrorResponse> manejarParametroAusente(
            MissingServletRequestParameterException excepcion, HttpServletRequest peticion) {
        return construir(HttpStatus.BAD_REQUEST,
                "El parámetro '" + excepcion.getParameterName() + "' es obligatorio", peticion);
    }

    /**
     * Responde 403 cuando el usuario está autenticado pero no autorizado. Cubre {@link AccessDeniedException}
     * y su subtipo {@link AuthorizationDeniedException}, que es el que envuelve una decisión negativa de
     * {@code @PreAuthorize}. El mensaje es la constante compartida con {@code RestAccessDeniedHandler}
     * para que el 403 de la cadena de filtros y el del controlador sean indistinguibles, y no reexpone el
     * detalle de la regla que falló.
     *
     * @param excepcion excepción de autorización (no se expone su mensaje)
     * @param peticion  petición que originó el error
     * @return respuesta 403 con {@link ErrorResponse}
     */
    @ExceptionHandler({AccessDeniedException.class, AuthorizationDeniedException.class})
    public ResponseEntity<ErrorResponse> manejarAccesoDenegado(
            AccessDeniedException excepcion, HttpServletRequest peticion) {
        // Se registra el evento con método y ruta, nunca el token ni sus claims (ADR-014).
        REGISTRO.warn("Acceso denegado en {} {}: {}",
                peticion.getMethod(), peticion.getRequestURI(), excepcion.getClass().getSimpleName());
        return construir(HttpStatus.FORBIDDEN, SecurityErrorResponder.MENSAJE_ACCESO_DENEGADO, peticion);
    }

    /**
     * Responde 400 cuando la cita pedida no cae en ningún bloque de horario del médico: la petición está
     * bien formada y los recursos están dados de alta, lo que falta es la disponibilidad que le da franja
     * y duración.
     *
     * @param excepcion excepción de negocio con el mensaje seguro
     * @param peticion  petición que originó el error
     * @return respuesta 400 con {@link ErrorResponse}
     */
    @ExceptionHandler(CitaFueraDeHorarioException.class)
    public ResponseEntity<ErrorResponse> manejarCitaFueraDeHorario(
            CitaFueraDeHorarioException excepcion, HttpServletRequest peticion) {
        return construir(HttpStatus.BAD_REQUEST, excepcion.getMessage(), peticion);
    }

    /**
     * Responde 400 cuando la fecha de la cita no es futura. El rechazo es de datos y no de estado: los
     * recursos existen y están activos; lo que no sirve es el instante pedido.
     *
     * @param excepcion excepción de negocio con el mensaje seguro
     * @param peticion  petición que originó el error
     * @return respuesta 400 con {@link ErrorResponse}
     */
    @ExceptionHandler(CitaEnElPasadoException.class)
    public ResponseEntity<ErrorResponse> manejarCitaEnElPasado(
            CitaEnElPasadoException excepcion, HttpServletRequest peticion) {
        return construir(HttpStatus.BAD_REQUEST, excepcion.getMessage(), peticion);
    }

    /**
     * Responde 400 cuando la cita se solapa con otra cita viva del mismo médico: la comparación es contra
     * las filas ya agendadas, así que no es expresable con anotaciones del DTO ni con el solapamiento de
     * bloques de horario, que habla de días y horas locales.
     *
     * @param excepcion excepción de negocio con el mensaje seguro
     * @param peticion  petición que originó el error
     * @return respuesta 400 con {@link ErrorResponse}
     */
    @ExceptionHandler(SolapamientoDeCitasException.class)
    public ResponseEntity<ErrorResponse> manejarSolapamientoDeCitas(
            SolapamientoDeCitasException excepcion, HttpServletRequest peticion) {
        return construir(HttpStatus.BAD_REQUEST, excepcion.getMessage(), peticion);
    }

    /**
     * Responde 400 cuando se intenta cancelar cambiando el estado. La petición está mal dirigida y no es
     * que el estado la impida: la cancelación tiene su propio verbo porque exige un motivo que el cambio
     * de estado no transporta.
     *
     * @param excepcion excepción de protocolo con el mensaje seguro
     * @param peticion  petición que originó el error
     * @return respuesta 400 con {@link ErrorResponse}
     */
    @ExceptionHandler(CancelacionPorCambioDeEstadoException.class)
    public ResponseEntity<ErrorResponse> manejarCancelacionPorCambioDeEstado(
            CancelacionPorCambioDeEstadoException excepcion, HttpServletRequest peticion) {
        return construir(HttpStatus.BAD_REQUEST, excepcion.getMessage(), peticion);
    }

    /**
     * Responde 400 cuando la agenda se pide con el rango invertido o vacío: el rango semiabierto no puede
     * devolver nada y una lista vacía ocultaría que el cliente invirtió los extremos.
     *
     * @param excepcion excepción de negocio con el mensaje seguro
     * @param peticion  petición que originó el error
     * @return respuesta 400 con {@link ErrorResponse}
     */
    @ExceptionHandler(RangoDeAgendaInvalidoException.class)
    public ResponseEntity<ErrorResponse> manejarRangoDeAgendaInvalido(
            RangoDeAgendaInvalidoException excepcion, HttpServletRequest peticion) {
        return construir(HttpStatus.BAD_REQUEST, excepcion.getMessage(), peticion);
    }

    /**
     * Responde 400 cuando el expediente se pide sin rango o con el rango invertido. Es rechazo propio y no
     * el de la agenda: el mensaje habla de las fechas del expediente, no de bloques de horario.
     *
     * @param excepcion excepción de negocio con el mensaje seguro
     * @param peticion  petición que originó el error
     * @return respuesta 400 con {@link ErrorResponse}
     */
    @ExceptionHandler(RangoDeHistorialInvalidoException.class)
    public ResponseEntity<ErrorResponse> manejarRangoDeHistorialInvalido(
            RangoDeHistorialInvalidoException excepcion, HttpServletRequest peticion) {
        return construir(HttpStatus.BAD_REQUEST, excepcion.getMessage(), peticion);
    }

    /**
     * Responde 409 cuando agendar tocaría un paciente, un médico o un consultorio dados de baja: la
     * petición está bien formada y el recurso existe, y el mensaje dice cuál reactivar.
     *
     * @param excepcion excepción de negocio con el mensaje seguro
     * @param peticion  petición que originó el error
     * @return respuesta 409 con {@link ErrorResponse}
     */
    @ExceptionHandler(RecursoInactivoParaCitaException.class)
    public ResponseEntity<ErrorResponse> manejarRecursoInactivoParaCita(
            RecursoInactivoParaCitaException excepcion, HttpServletRequest peticion) {
        return construir(HttpStatus.CONFLICT, excepcion.getMessage(), peticion);
    }

    /**
     * Responde 409 cuando el estado actual de la cita no admite la operación: una arista fuera de la
     * matriz, cualquier cambio sobre una cita terminal y la reprogramación de una cita muerta o ya
     * reemplazada. Es el mismo hecho —el ciclo de la cita ya pasó por ahí— en los tres casos.
     *
     * @param excepcion excepción de negocio con el mensaje seguro
     * @param peticion  petición que originó el error
     * @return respuesta 409 con {@link ErrorResponse}
     */
    @ExceptionHandler(TransicionDeEstadoNoPermitidaException.class)
    public ResponseEntity<ErrorResponse> manejarTransicionDeEstadoNoPermitida(
            TransicionDeEstadoNoPermitidaException excepcion, HttpServletRequest peticion) {
        return construir(HttpStatus.CONFLICT, excepcion.getMessage(), peticion);
    }

    /**
     * Responde 409 cuando se edita una nota ya cerrada: la petición está bien y lo que cambió es el estado del
     * registro. El mensaje no se limita a negar la edición: dice que la enmienda es otra fila.
     *
     * @param excepcion excepción de negocio con el mensaje seguro
     * @param peticion  petición que originó el error
     * @return respuesta 409 con {@link ErrorResponse}
     */
    @ExceptionHandler(NotaCerradaException.class)
    public ResponseEntity<ErrorResponse> manejarNotaCerrada(
            NotaCerradaException excepcion, HttpServletRequest peticion) {
        return construir(HttpStatus.CONFLICT, excepcion.getMessage(), peticion);
    }

    /**
     * Responde 409 cuando la nota destino de una corrección no es un original cerrado: el borrador se edita
     * directamente y una corrección se agrega siempre a su original.
     *
     * @param excepcion excepción de negocio con el mensaje seguro
     * @param peticion  petición que originó el error
     * @return respuesta 409 con {@link ErrorResponse}
     */
    @ExceptionHandler(NotaNoCerradaException.class)
    public ResponseEntity<ErrorResponse> manejarNotaNoCerrada(
            NotaNoCerradaException excepcion, HttpServletRequest peticion) {
        return construir(HttpStatus.CONFLICT, excepcion.getMessage(), peticion);
    }

    /**
     * Responde 409 cuando la cita ya tiene su nota original. La restricción de la tabla es la garantía y el
     * servicio traduce su violación aquí para que el cliente lea que la enmienda es una corrección.
     *
     * @param excepcion excepción de negocio con el mensaje seguro
     * @param peticion  petición que originó el error
     * @return respuesta 409 con {@link ErrorResponse}
     */
    @ExceptionHandler(ConflictoDeNotaOriginalException.class)
    public ResponseEntity<ErrorResponse> manejarConflictoDeNotaOriginal(
            ConflictoDeNotaOriginalException excepcion, HttpServletRequest peticion) {
        return construir(HttpStatus.CONFLICT, excepcion.getMessage(), peticion);
    }

    /**
     * Responde 409 cuando se escribe una nota sobre una cita que no está atendida: una nota documenta una
     * atención que ocurrió, así que el estado de la cita es una regla propia del alta.
     *
     * @param excepcion excepción de negocio con el mensaje seguro
     * @param peticion  petición que originó el error
     * @return respuesta 409 con {@link ErrorResponse}
     */
    @ExceptionHandler(CitaNoAtendidaException.class)
    public ResponseEntity<ErrorResponse> manejarCitaNoAtendida(
            CitaNoAtendidaException excepcion, HttpServletRequest peticion) {
        return construir(HttpStatus.CONFLICT, excepcion.getMessage(), peticion);
    }

    /**
     * Responde 409 cuando se marca atendida una cita que todavía no empezó: el estado es válido y lo que no
     * ha llegado es el momento, y una atención declarada por adelantado deja al expediente documentando una
     * consulta que no ocurrió.
     *
     * @param excepcion excepción de negocio con el mensaje seguro
     * @param peticion  petición que originó el error
     * @return respuesta 409 con {@link ErrorResponse}
     */
    @ExceptionHandler(CitaAtendidaEnElFuturoException.class)
    public ResponseEntity<ErrorResponse> manejarCitaAtendidaEnElFuturo(
            CitaAtendidaEnElFuturoException excepcion, HttpServletRequest peticion) {
        return construir(HttpStatus.CONFLICT, excepcion.getMessage(), peticion);
    }

    /**
     * Responde 400 cuando el código CIE-10 del diagnóstico no existe en el catálogo: la petición está
     * bien formada y el recurso al que apunta —la nota, la cita— existe; lo que no existe es el código.
     *
     * @param excepcion excepción de negocio con el mensaje seguro
     * @param peticion  petición que originó el error
     * @return respuesta 400 con {@link ErrorResponse}
     */
    @ExceptionHandler(Cie10InvalidoException.class)
    public ResponseEntity<ErrorResponse> manejarCie10Invalido(
            Cie10InvalidoException excepcion, HttpServletRequest peticion) {
        return construir(HttpStatus.BAD_REQUEST, excepcion.getMessage(), peticion);
    }

    /**
     * Responde 409 cuando se agrega un medicamento a una nota que no es un original en borrador: cerrada
     * ya es registro clínico, y una corrección no admite receta propia.
     *
     * @param excepcion excepción de negocio con el mensaje seguro
     * @param peticion  petición que originó el error
     * @return respuesta 409 con {@link ErrorResponse}
     */
    @ExceptionHandler(PrescripcionSobreNotaNoEditableException.class)
    public ResponseEntity<ErrorResponse> manejarPrescripcionSobreNotaNoEditable(
            PrescripcionSobreNotaNoEditableException excepcion, HttpServletRequest peticion) {
        return construir(HttpStatus.CONFLICT, excepcion.getMessage(), peticion);
    }

    /**
     * Construye la respuesta de error uniforme a partir del estado HTTP.
     *
     * @param estado  estado HTTP de la respuesta
     * @param mensaje mensaje seguro para el cliente
     * @param peticion petición que originó el error (de ella se toma la ruta real)
     * @return respuesta con el cuerpo {@link ErrorResponse}
     */
    private static ResponseEntity<ErrorResponse> construir(
            HttpStatus estado, String mensaje, HttpServletRequest peticion) {
        var cuerpo = new ErrorResponse(
                OffsetDateTime.now(),
                estado.value(),
                estado.getReasonPhrase(),
                mensaje,
                peticion.getRequestURI());
        return ResponseEntity.status(estado).body(cuerpo);
    }

    /**
     * Indica si el error de integridad proviene de alguna de las restricciones de unicidad indicadas.
     * Recorre la cadena de causas porque el mensaje útil está en la excepción de JDBC o del proveedor, y
     * los nombres de las restricciones son únicos en el esquema, así que encontrar uno identifica la
     * violación sin ambigüedad.
     *
     * @param excepcion    error de integridad lanzado al escribir
     * @param restricciones nombres de restricción que se quieren reconocer
     * @return {@code true} si la violación es de alguna de esas restricciones
     */
    private static boolean violaAlgunaUnicidad(Throwable excepcion, String... restricciones) {
        for (var actual = excepcion; actual != null; actual = actual.getCause()) {
            var mensaje = actual.getMessage();
            if (mensaje != null && java.util.Arrays.stream(restricciones).anyMatch(mensaje::contains)) {
                return true;
            }
            if (actual.getCause() == actual) {
                break;
            }
        }
        return false;
    }
}
