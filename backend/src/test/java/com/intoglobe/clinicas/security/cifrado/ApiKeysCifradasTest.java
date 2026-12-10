package com.intoglobe.clinicas.security.cifrado;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import com.intoglobe.clinicas.model.ConfiguracionTenant;
import com.intoglobe.clinicas.model.Organizacion;
import com.intoglobe.clinicas.model.PlanTipo;
import com.intoglobe.clinicas.repository.ConfiguracionTenantRepository;

import jakarta.persistence.EntityManager;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Las API keys de un tenant viajan cifradas a la base y vuelven en claro al código (H4, ADR-017).
 *
 * <p>La prueba no se queda en que el getter devuelva lo mismo —eso ya lo haría un converter que no
 * cifrara nada—: lee la <strong>columna cruda</strong> con {@code JdbcTemplate} después de guardar y
 * comprueba que no contiene el texto original ni su prefijo, que empieza con la versión {@code v1:} y
 * que el cuerpo es base64 del tamaño correcto. También comprueba que el {@code toString()} de la
 * entidad no expone la clave: el dato cifrado en la base no sirve de nada si la clave se va al log.</p>
 *
 * <p>Contexto completo a propósito: la comprobación de arranque de la llave maestra es del contexto
 * de la aplicación, y esta clase es la que demuestra que con una llave válida la aplicación arranca
 * y persiste. La transacción revierte todo al terminar, así que la base compartida de la suite no
 * queda con filas de esta prueba.</p>
 */
@SpringBootTest(properties = "galeno.cifrado.llave-maestra=" + LlaveMaestraDePrueba.VALOR)
@ActiveProfiles("test")
@Transactional
class ApiKeysCifradasTest {

    private static final Map<String, String> KEYS_EN_CLARO = keysEnClaro();

    @Autowired
    private ConfiguracionTenantRepository configuracionTenantRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManager entityManager;

    @ParameterizedTest(name = "la columna {0} no guarda la key en claro")
    @CsvSource({
            "notif_api_key, sk-vitalix-notif-8f3a9c1d",
            "storage_api_key, sk-vitalix-storage-2b7e4a90",
            "payment_api_key, sk-vitalix-payment-5c1d8e3f",
            "audit_api_key, sk-vitalix-audit-9a4f6b27"
    })
    @DisplayName("Al guardar un tenant, la columna cruda no contiene la key en claro")
    void laColumnaCrudaNoContieneLaKeyEnClaro(String columna, String textoEnClaro) {
        UUID organizacionId = guardarTenantConLasCuatroKeys();

        String cruda = valorCrudo(organizacionId, columna);

        assertThat(cruda)
                .as("la columna %s no puede contener el texto original", columna)
                .isNotNull()
                .doesNotContain(textoEnClaro)
                .doesNotContain("vitalix")
                .startsWith("v1:");
        assertThat(cruda.substring("v1:".length()))
                .as("el cuerpo es base64 y mide iv + texto cifrado + tag")
                .matches("[A-Za-z0-9+/]+={0,2}")
                .hasSizeGreaterThanOrEqualTo(CifradoDeApiKeys.BYTES_MINIMOS_DE_CUERPO);
    }

    @Test
    @DisplayName("Las cuatro columnas crudas son cifrados distintos, no el mismo texto repetido")
    void lasCuatroColumnasSonCifradosDistintos() {
        UUID organizacionId = guardarTenantConLasCuatroKeys();

        Map<String, String> crudas = new LinkedHashMap<>();
        for (String columna : KEYS_EN_CLARO.keySet()) {
            crudas.put(columna, valorCrudo(organizacionId, columna));
        }

        assertThat(crudas.values())
                .as("cada columna tiene su IV y su texto: ningún valor crudo se repite")
                .doesNotHaveDuplicates();
    }

    @Test
    @DisplayName("El getter devuelve la key en claro después de leer la fila de la base")
    void elGetterDevuelveLaKeyEnClaroTrasLeerLaFila() {
        UUID organizacionId = guardarTenantConLasCuatroKeys();
        entityManager.clear();

        ConfiguracionTenant leida = configuracionTenantRepository.findById(
                configuracionTenantRepository.buscarPorOrganizacionId(organizacionId).orElseThrow().getId())
                .orElseThrow();

        assertThat(leida.getNotifApiKey()).isEqualTo(KEYS_EN_CLARO.get("notif_api_key"));
        assertThat(leida.getStorageApiKey()).isEqualTo(KEYS_EN_CLARO.get("storage_api_key"));
        assertThat(leida.getPaymentApiKey()).isEqualTo(KEYS_EN_CLARO.get("payment_api_key"));
        assertThat(leida.getAuditApiKey()).isEqualTo(KEYS_EN_CLARO.get("audit_api_key"));
        assertThat(leida.toString())
                .as("el toString() nunca puede exponer una key")
                .doesNotContain(KEYS_EN_CLARO.get("notif_api_key"))
                .doesNotContain("vitalix");
    }

    @Test
    @DisplayName("Una fila sin keys se guarda y se lee con nulos: no hay nada que cifrar")
    void unaFilaSinKeysSeGuardaConNulos() {
        Organizacion organizacion = persistirOrganizacion("Clínica Sin Keys");
        ConfiguracionTenant sinKeys = new ConfiguracionTenant(organizacion);
        configuracionTenantRepository.saveAndFlush(sinKeys);
        entityManager.clear();

        ConfiguracionTenant leida = configuracionTenantRepository.findById(sinKeys.getId()).orElseThrow();

        assertThat(leida.getNotifApiKey()).isNull();
        assertThat(leida.getStorageApiKey()).isNull();
        assertThat(leida.getPaymentApiKey()).isNull();
        assertThat(leida.getAuditApiKey()).isNull();
        assertThat(valorCrudo(organizacion.getId(), "notif_api_key")).isNull();
    }

    /**
     * Guarda una organización con las cuatro keys en claro y devuelve su identificador.
     *
     * @return identificador de la organización persistida
     */
    private UUID guardarTenantConLasCuatroKeys() {
        Organizacion organizacion = persistirOrganizacion("Clínica Cifrada");
        ConfiguracionTenant configuracion = new ConfiguracionTenant(organizacion,
                KEYS_EN_CLARO.get("notif_api_key"),
                KEYS_EN_CLARO.get("storage_api_key"),
                KEYS_EN_CLARO.get("payment_api_key"),
                KEYS_EN_CLARO.get("audit_api_key"),
                false, null);
        configuracionTenantRepository.saveAndFlush(configuracion);
        return organizacion.getId();
    }

    private Organizacion persistirOrganizacion(String nombre) {
        Organizacion organizacion = new Organizacion(nombre, PlanTipo.SOLO, null);
        entityManager.persist(organizacion);
        entityManager.flush();
        return organizacion;
    }

    /**
     * Lee una columna de la fila recién insertada, sin pasar por el mapeo de la entidad.
     *
     * @param organizacionId organización dueña de la configuración
     * @param columna        nombre de la columna de API key
     * @return el valor tal como está guardado en la base
     */
    private String valorCrudo(UUID organizacionId, String columna) {
        return jdbcTemplate.queryForObject(
                "select " + columna + " from configuracion_tenant where organizacion_id = ?",
                String.class, organizacionId);
    }

    private static Map<String, String> keysEnClaro() {
        Map<String, String> keys = new LinkedHashMap<>();
        keys.put("notif_api_key", "sk-vitalix-notif-8f3a9c1d");
        keys.put("storage_api_key", "sk-vitalix-storage-2b7e4a90");
        keys.put("payment_api_key", "sk-vitalix-payment-5c1d8e3f");
        keys.put("audit_api_key", "sk-vitalix-audit-9a4f6b27");
        return keys;
    }
}
