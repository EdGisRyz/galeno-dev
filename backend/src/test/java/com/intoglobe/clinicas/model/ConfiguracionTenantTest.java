package com.intoglobe.clinicas.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Contrato de {@link ConfiguracionTenant} sobre las cuatro API keys (H4, ADR-017).
 *
 * <p>El cifrado en la base vive en {@code ApiKeyCifradaConverter}, no en la entidad: el campo en
 * memoria —y por tanto el getter— lleva el valor en claro. Lo que la entidad sí garantiza es que el
 * valor en claro <strong>no se escape por el registro</strong>: {@code toString()} es el método que
 * acaba en un log cuando alguien registra la entidad, y no puede llevar la clave ni recortada.</p>
 */
class ConfiguracionTenantTest {

    private static final String NOTIF_API_KEY = "sk-vitalix-notif-8f3a9c1d";
    private static final String STORAGE_API_KEY = "sk-vitalix-storage-2b7e4a90";
    private static final String PAYMENT_API_KEY = "sk-vitalix-payment-5c1d8e3f";
    private static final String AUDIT_API_KEY = "sk-vitalix-audit-9a4f6b27";

    @Test
    @DisplayName("toString() no expone ninguna de las cuatro API keys, ni entera ni recortada")
    void toStringNoExponeLasApiKeys() {
        ConfiguracionTenant configuracion = new ConfiguracionTenant(
                organizacion(), NOTIF_API_KEY, STORAGE_API_KEY, PAYMENT_API_KEY, AUDIT_API_KEY, true, "+5491155550000");

        String representacion = configuracion.toString();

        assertThat(representacion)
                .contains("ConfiguracionTenant{")
                .contains("+5491155550000")
                .as("una key en un log es un incidente de seguridad")
                .doesNotContain(NOTIF_API_KEY)
                .doesNotContain(STORAGE_API_KEY)
                .doesNotContain(PAYMENT_API_KEY)
                .doesNotContain(AUDIT_API_KEY)
                .doesNotContain("vitalix")
                .doesNotContain("8f3a9c1d");
        for (String key : new String[] {NOTIF_API_KEY, STORAGE_API_KEY, PAYMENT_API_KEY, AUDIT_API_KEY}) {
            for (int inicio = 0; inicio + 8 <= key.length(); inicio++) {
                assertThat(representacion)
                        .as("la representación no puede llevar ni un fragmento de una key")
                        .doesNotContain(key.substring(inicio, inicio + 8));
            }
        }
    }

    @Test
    @DisplayName("Los getters devuelven el texto en claro: el cifrado es de la columna, no del objeto")
    void losGettersDevuelvenElTextoEnClaro() {
        ConfiguracionTenant configuracion = new ConfiguracionTenant(
                organizacion(), NOTIF_API_KEY, STORAGE_API_KEY, PAYMENT_API_KEY, AUDIT_API_KEY, false, null);

        assertThat(configuracion.getNotifApiKey()).isEqualTo(NOTIF_API_KEY);
        assertThat(configuracion.getStorageApiKey()).isEqualTo(STORAGE_API_KEY);
        assertThat(configuracion.getPaymentApiKey()).isEqualTo(PAYMENT_API_KEY);
        assertThat(configuracion.getAuditApiKey()).isEqualTo(AUDIT_API_KEY);
    }

    @Test
    @DisplayName("Una configuración sin keys se representa sin inventar valores ni lanzar")
    void unaConfiguracionSinKeysSeRepresenta() {
        ConfiguracionTenant configuracion = new ConfiguracionTenant(organizacion());

        assertThat(configuracion.getNotifApiKey()).isNull();
        assertThat(configuracion.toString())
                .contains("ConfiguracionTenant{")
                .doesNotContain("apiKey")
                .doesNotContain("ApiKey");
    }

    private static Organizacion organizacion() {
        return new Organizacion("Clínica de prueba", PlanTipo.SOLO, null);
    }
}
