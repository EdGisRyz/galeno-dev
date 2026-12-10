package com.intoglobe.clinicas.paginacion;

import java.time.OffsetDateTime;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.intoglobe.clinicas.dto.response.ErrorResponse;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Traduce una petición de página inválida a {@code 400} con el {@link ErrorResponse} de la casa
 * (H12, ADR-019).
 *
 * <p>La validación de {@code ?page&size&sort} ocurre al resolver el argumento del controlador, antes
 * de que exista un cuerpo que validar con Bean Validation: no es un error de un DTO y no lo produce
 * ningún servicio. El cuerpo, el estado y la forma del mensaje son los del traductor global, de modo
 * que el cliente no distingue este {@code 400} de cualquier otro de la API.</p>
 *
 * <p>El consejo es propio del paquete porque la paginación se va a reutilizar en las demás listas
 * (médicos, usuarios, consultorios) y su contrato de error viaja con ella. El único tipo que atiende
 * es exclusivo de este paquete, así que no puede tapar el manejo de ninguna otra excepción: el
 * traductor global sigue siendo el único que decide los demás estados.</p>
 */
@RestControllerAdvice
public class TraductorDeErroresDePaginacion {

    /**
     * Responde {@code 400} con el motivo concreto del rechazo.
     *
     * @param excepcion excepción con el mensaje seguro para el cliente
     * @param peticion  petición que originó el error (de ella se toma la ruta real)
     * @return respuesta {@code 400} con {@link ErrorResponse}
     */
    @ExceptionHandler(PeticionDePaginaInvalidaException.class)
    public ResponseEntity<ErrorResponse> manejarPeticionDePaginaInvalida(
            PeticionDePaginaInvalidaException excepcion, HttpServletRequest peticion) {
        HttpStatus estado = HttpStatus.BAD_REQUEST;
        return ResponseEntity.status(estado)
                .body(new ErrorResponse(
                        OffsetDateTime.now(),
                        estado.value(),
                        estado.getReasonPhrase(),
                        excepcion.getMessage(),
                        peticion.getRequestURI()));
    }
}
