package com.intoglobe.clinicas.config;

import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import io.swagger.v3.oas.models.security.SecurityRequirement;

/**
 * Declara en OpenAPI el esquema de autenticación que la API ya exige en tiempo de ejecución.
 *
 * <p>Sin esto el requisito vivía solo en la cadena de filtros, así que Swagger UI no mostraba el botón
 * para autenticarse —springdoc solo lo dibuja cuando el documento declara un esquema— y el contrato
 * omitía que el token es obligatorio: un cliente que se guiara por la documentación lo descubría con
 * un {@code 401}.</p>
 *
 * <p>El esquema {@code bearerAuth} es HTTP con formato {@code JWT}, y en el diálogo de autenticación se
 * pega <strong>solo el token</strong>, sin el prefijo {@code Bearer}, que lo agrega la herramienta. El
 * requisito se aplica con un {@link OpenApiCustomizer} a todas las operaciones, para no repetir la
 * anotación en cada controlador ni arriesgar que una operación nueva quede sin declararlo. Este archivo
 * describe la seguridad, no la aplica: qué rutas son públicas se decide en {@code SecurityConfig}.</p>
 */
@Configuration
@SecurityScheme(
        name = OpenApiConfig.ESQUEMA_BEARER,
        type = SecuritySchemeType.HTTP,
        scheme = "bearer",
        bearerFormat = "JWT",
        description = "Token JWT RS256 emitido por el emisor de InToGlobe. Pegar solo el token, sin el prefijo Bearer.")
public class OpenApiConfig {

    /** Nombre del esquema de seguridad tal como aparece en el diálogo de autenticación. */
    static final String ESQUEMA_BEARER = "bearerAuth";

    /**
     * Aplica el requisito de seguridad a todas las operaciones publicadas.
     *
     * <p>Operación por operación, el olvido en una sola anotación dejaría una operación que la
     * documentación muestra como pública y el servidor rechaza con {@code 401}.</p>
     *
     * @return customizer que agrega el requisito {@code bearerAuth} a cada operación
     */
    @Bean
    OpenApiCustomizer declararSeguridadEnTodasLasOperaciones() {
        return openApi -> {
            if (openApi.getPaths() == null) {
                return;
            }
            openApi.getPaths().values().forEach(ruta -> ruta.readOperations().forEach(operacion ->
                    operacion.addSecurityItem(new SecurityRequirement().addList(ESQUEMA_BEARER))));
        };
    }
}
