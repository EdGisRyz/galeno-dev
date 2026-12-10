package com.intoglobe.clinicas.security;

import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import com.intoglobe.clinicas.model.Organizacion;
import com.intoglobe.clinicas.repository.OrganizacionRepository;

/**
 * Traduce el claim {@code tenantId} cuando llega como slug de organización (ADR-010).
 *
 * <p>El emisor identifica la organización por su slug ({@code "acme"}) y el backend guarda y compara
 * {@link UUID}: este componente salva esa diferencia y el filtro decide qué hacer si no reconoce el
 * texto. Vive fuera de {@link JwtAuthenticationFilter} por dos razones: el filtro no se acopla a JPA
 * —sus pruebas lo sustituyen por un doble— y la consulta tiene un solo dueño, así que cambiar la
 * forma de resolver el tenant no toca el filtro.</p>
 *
 * <p>Un slug vacío o nulo no se consulta y se responde «no resuelto»: falla cerrado por sí mismo y no
 * depende de que quien lo llame haya validado la entrada.</p>
 *
 * <p><strong>Lo que no hace, y es deliberado:</strong> traduce identidad, no autoriza. No se filtra
 * por {@code organizacion.activo} y el camino que trae el UUID tampoco comprueba que la organización
 * exista: qué se puede hacer con el tenant lo deciden la matriz y los servicios, no la puerta de
 * entrada. Un fallo del resolutor sí se trata como rechazo (ADR-013).</p>
 */
@Component
public class ResolutorDeTenant {

    private final OrganizacionRepository organizaciones;

    /**
     * Crea el resolutor sobre el repositorio de organizaciones.
     *
     * @param organizaciones acceso a la tabla {@code organizacion}
     */
    public ResolutorDeTenant(OrganizacionRepository organizaciones) {
        this.organizaciones = organizaciones;
    }

    /**
     * Busca el identificador de la organización dueña del slug. Se invoca una sola vez por petición:
     * quien llama no debe repetir la consulta para el mismo claim.
     *
     * @param slug texto del claim {@code tenantId}
     * @return el identificador de la organización con ese slug, o vacío si el texto está en blanco o
     *         no corresponde a ninguna
     */
    public Optional<UUID> porSlug(String slug) {
        if (!StringUtils.hasText(slug)) {
            return Optional.empty();
        }
        return organizaciones.buscarPorSlug(slug).map(Organizacion::getId);
    }
}
