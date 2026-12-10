package com.intoglobe.clinicas.paginacion;

import java.util.Arrays;
import java.util.List;

import org.springframework.core.MethodParameter;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Resuelve el argumento {@link PeticionDePagina} de un controlador a partir de {@code ?page&size&sort}
 * (H12, ADR-019).
 *
 * <p>Existe para que el controlador no parsee nada: declara el parámetro, lo recibe ya validado y lo
 * pasa al servicio. La lectura de los parámetros y sus reglas viven en un solo lugar, así que las
 * otras listas (médicos, usuarios, consultorios) se paginan añadiendo el argumento a su método, sin
 * copiar el parseo ni volver a decidir qué es un {@code size} válido.</p>
 *
 * <p>Un valor inválido lanza {@link PeticionDePaginaInvalidaException}, que el traductor del paquete
 * publica como {@code 400}; la petición no llega al servicio. No se usan parámetros {@code Integer}
 * del controlador aunque Spring los convertiría: un {@code page=abc} respondería con el mensaje
 * genérico del conversor y un {@code page=-1} llegaría hasta el servicio, y aquí los dos casos
 * comparten un único mensaje que dice qué se esperaba.</p>
 */
public class ResolutorDePeticionDePagina implements HandlerMethodArgumentResolver {

    private final PropiedadesDePaginacion propiedades;

    /**
     * Crea el resolutor con los tamaños configurados.
     *
     * @param propiedades tamaños por omisión y máximo
     */
    public ResolutorDePeticionDePagina(PropiedadesDePaginacion propiedades) {
        this.propiedades = propiedades;
    }

    @Override
    public boolean supportsParameter(MethodParameter parametro) {
        return PeticionDePagina.class.equals(parametro.getParameterType());
    }

    @Override
    public PeticionDePagina resolveArgument(MethodParameter parametro, ModelAndViewContainer contenedor,
            NativeWebRequest peticionWeb, WebDataBinderFactory fabrica) {
        HttpServletRequest peticion = peticionWeb.getNativeRequest(HttpServletRequest.class);
        if (peticion == null) {
            return PeticionDePagina.sinParametros();
        }
        return PeticionDePagina.desde(
                peticion.getParameter(PeticionDePagina.PARAMETRO_PAGINA),
                peticion.getParameter(PeticionDePagina.PARAMETRO_TAMANO),
                criteriosDeOrden(peticion),
                propiedades);
    }

    private static List<String> criteriosDeOrden(HttpServletRequest peticion) {
        String[] valores = peticion.getParameterValues(PeticionDePagina.PARAMETRO_ORDEN);
        return valores == null ? List.of() : Arrays.asList(valores);
    }
}
