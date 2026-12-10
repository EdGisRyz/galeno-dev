package com.intoglobe.clinicas.paginacion;

import java.util.List;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Cablea la paginación aditiva de los listados (H12, ADR-019).
 *
 * <p>Son tres piezas y ninguna toca la cadena de seguridad ni el traductor global de errores: las
 * propiedades validadas al arrancar, el resolutor que convierte {@code ?page&size&sort} en una
 * {@link PeticionDePagina}, y el registro de ese resolutor en MVC. Un controlador que quiera paginar
 * solo declara el argumento; un listado que quiera ordenar solo declara su {@link CatalogoDeOrden}.</p>
 *
 * <p>Las propiedades se leen al construir el bean, es decir durante el arranque: un valor inválido
 * detiene el contexto en vez de descubrirse con la primera petición de un cliente.</p>
 */
@Configuration
public class ConfiguracionDePaginacion {

    /**
     * Publica los tamaños de página configurados y validados.
     *
     * @param entorno entorno de la aplicación
     * @return las propiedades de paginación
     * @throws IllegalStateException si un tamaño no es un entero positivo o el máximo es menor
     */
    @Bean
    public PropiedadesDePaginacion propiedadesDePaginacion(Environment entorno) {
        return PropiedadesDePaginacion.desdeEntorno(entorno);
    }

    /**
     * Publica el resolutor del argumento de paginación.
     *
     * @param propiedades tamaños configurados
     * @return el resolutor
     */
    @Bean
    public ResolutorDePeticionDePagina resolutorDePeticionDePagina(PropiedadesDePaginacion propiedades) {
        return new ResolutorDePeticionDePagina(propiedades);
    }

    /**
     * Registra el resolutor en MVC detrás de los que ya trae el framework.
     *
     * <p>Se registra al final a propósito: un argumento propio no debe tener prioridad sobre los
     * resolutores estándar, y el tipo que atiende —{@link PeticionDePagina}— no aparece en ninguna
     * firma que no lo quiera.</p>
     *
     * @param resolutor resolutor del argumento de paginación
     * @return el configurador que lo añade a MVC
     */
    @Bean
    public WebMvcConfigurer paginacionWebConfigurer(ResolutorDePeticionDePagina resolutor) {
        return new WebMvcConfigurer() {
            @Override
            public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolutores) {
                resolutores.add(resolutor);
            }
        };
    }
}
