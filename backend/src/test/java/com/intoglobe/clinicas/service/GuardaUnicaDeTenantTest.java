package com.intoglobe.clinicas.service;

import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import com.intoglobe.clinicas.security.AuthenticatedUser;
import com.intoglobe.clinicas.security.TenantAccessGuard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Pruebas de la <strong>definición única</strong> de la regla de tenant (H10, R-SEG-04, D5).
 *
 * <p>La regla «el {@code organizacionId} del path tiene que ser el {@code tenantId} del token, sin
 * excepción de rol» estaba copiada en {@code OrganizacionService}, {@code UsuarioService} y
 * {@code PacienteService}, además de en {@link TenantAccessGuard}. Hoy hay una sola definición
 * —{@link TenantAccessGuard#exigirMismoTenant(UUID, UUID)}— y esta clase fija lo que esa
 * definición tiene que hacer, que es exactamente lo que hacían las copias: permitir el mismo
 * tenant y denegar el ajeno con {@link AccessDeniedException}, que el manejador global traduce a
 * {@code 403} con el contrato de error.</p>
 *
 * <p><strong>Por qué vive en el paquete {@code service}.</strong> Lo que se prueba aquí es la
 * forma que usan los servicios: la llamada estática, con el tenant que ya recibieron como
 * parámetro y sin depender del {@code SecurityContext}. Esa es la razón por la que la guarda
 * dejó de leerse en tres sitios: la comparación es pura y se comparte sin arrastrar la petición.
 * El camino de los controladores —{@code exigirTenantDeLaRuta}, que sí toma el claim del contexto—
 * se prueba en {@code TenantAccessGuardTest}; aquí solo se comprueba que los dos caminos son la
 * misma regla, no dos parecidas.</p>
 */
class GuardaUnicaDeTenantTest {

    private static final UUID TENANT = UUID.fromString("3f1c2b7a-8d4e-4a9b-9c1f-2e6d5a7b8c90");
    private static final UUID OTRO_TENANT = UUID.fromString("0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d");
    private static final UUID USUARIO = UUID.fromString("9f0d2c4a-1b2e-4c7d-9a11-5b7f3e2d1a01");

    /** Texto exacto que produce la regla; el cliente nunca lo ve, pero la suite lo fija. */
    private static final String MENSAJE = "El organizacionId de la ruta no corresponde al tenant del token";

    private final TenantAccessGuard guardia = new TenantAccessGuard();

    @AfterEach
    void limpiarContexto() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("La guarda permite el mismo tenant y devuelve el del claim, no el del path")
    void exigirMismoTenant_shouldAllowTheSameTenant() {
        var resultado = TenantAccessGuard.exigirMismoTenant(TENANT, TENANT);

        assertThat(resultado)
                .as("quien llama propaga la autoridad del token, no un valor del path")
                .isEqualTo(TENANT);
    }

    @Test
    @DisplayName("La guarda deniega el path de otro tenant con 403, también para ADMIN")
    void exigirMismoTenant_shouldDeny_whenThePathIsFromAnotherTenant() {
        assertThatThrownBy(() -> TenantAccessGuard.exigirMismoTenant(OTRO_TENANT, TENANT))
                .as("no existe un rol de plataforma: la regla no mira el rol")
                .isInstanceOf(AccessDeniedException.class)
                .hasMessage(MENSAJE);
    }

    @Test
    @DisplayName("La guarda deniega un path sin organización en lugar de dejarlo pasar")
    void exigirMismoTenant_shouldDeny_whenThePathHasNoOrganization() {
        assertThatThrownBy(() -> TenantAccessGuard.exigirMismoTenant(null, TENANT))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessage(MENSAJE);
    }

    @Test
    @DisplayName("La guarda falla cerrado cuando el token no trae organización")
    void exigirMismoTenant_shouldDeny_whenTheTokenHasNoOrganization() {
        assertThatThrownBy(() -> TenantAccessGuard.exigirMismoTenant(null, null))
                .as("un token sin tenant no puede habilitar ningún path, ni siquiera uno vacío")
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("La forma de los servicios y la de los controladores son la misma regla, no dos copias")
    void exigirTenantDeLaRuta_shouldBeTheSameRuleAsTheServices() {
        autenticar(TENANT);

        assertThat(guardia.exigirTenantDeLaRuta(TENANT))
                .as("el mismo tenant pasa por los dos caminos y devuelve el claim")
                .isEqualTo(TenantAccessGuard.exigirMismoTenant(TENANT, TENANT));

        assertThatThrownBy(() -> guardia.exigirTenantDeLaRuta(OTRO_TENANT))
                .as("el rechazo del controlador y el del servicio son indistinguibles para el cliente")
                .isInstanceOf(AccessDeniedException.class)
                .hasMessage(MENSAJE);
    }

    /**
     * Publica en el contexto un principal del contrato de claims, como lo haría
     * {@code JwtAuthenticationFilter}.
     *
     * @param tenant organización del token
     */
    private static void autenticar(UUID tenant) {
        var usuario = new AuthenticatedUser(USUARIO, "ana.torres@clinicasanrafael.test", "ADMIN", tenant, null);
        SecurityContextHolder.getContext()
                .setAuthentication(new UsernamePasswordAuthenticationToken(usuario, null, usuario.autoridades()));
    }
}
