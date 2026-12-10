package com.intoglobe.clinicas.model;

import java.time.OffsetDateTime;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UuidGenerator;

import com.intoglobe.clinicas.security.cifrado.ApiKeyCifradaConverter;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

/**
 * Configuración de un tenant (organización): credenciales de integración y estado de WhatsApp. Espejo
 * columna por columna de la tabla {@code configuracion_tenant} de la migración V1.
 *
 * <p>Reglas que materializa este modelo:</p>
 * <ul>
 *   <li>La relación con {@link Organizacion} es 1-1, unidireccional y obligatoria porque
 *       {@code organizacion_id} es NOT NULL + UNIQUE; la navegación inversa no existe.</li>
 *   <li>Las cuatro API keys son datos sensibles: los getters existen para el sprint que las consuma y
 *       {@link #toString()} nunca las expone. Se guardan <strong>cifradas</strong> y se leen
 *       descifradas por {@link ApiKeyCifradaConverter}, así que el campo en memoria siempre lleva el
 *       valor en claro y ningún servicio tiene que acordarse de cifrar (ADR-017).</li>
 *   <li>La tabla no tiene {@code activo} ni {@code updated_at}: no hay borrado lógico; la baja ocurre
 *       por cascada al eliminar la organización.</li>
 *   <li>No hay setters ni métodos de dominio de escritura: la entidad se puebla por sus dos
 *       constructores de negocio, uno para el alta sin credenciales y otro para el payload completo.
 *       Tampoco lleva validaciones Jakarta: la validación vivirá en el DTO que administre los
 *       valores.</li>
 * </ul>
 */
@Entity
@Table(name = "configuracion_tenant")
public class ConfiguracionTenant {

    @Id
    @UuidGenerator
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organizacion_id", nullable = false, unique = true)
    private Organizacion organizacion;

    @Convert(converter = ApiKeyCifradaConverter.class)
    @Column(name = "notif_api_key")
    private String notifApiKey;

    @Convert(converter = ApiKeyCifradaConverter.class)
    @Column(name = "storage_api_key")
    private String storageApiKey;

    @Convert(converter = ApiKeyCifradaConverter.class)
    @Column(name = "payment_api_key")
    private String paymentApiKey;

    @Convert(converter = ApiKeyCifradaConverter.class)
    @Column(name = "audit_api_key")
    private String auditApiKey;

    @Column(name = "whatsapp_conectado", nullable = false)
    private boolean whatsappConectado = false;

    @Column(name = "whatsapp_numero", length = 20)
    private String whatsappNumero;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    /**
     * Constructor requerido por JPA. No debe usarse desde código de negocio;
     * para crear una configuración utilice
     * {@link #ConfiguracionTenant(Organizacion)}.
     */
    protected ConfiguracionTenant() {
    }

    /**
     * Crea la configuración de una organización.
     *
     * <p>Deja WhatsApp desconectado y sin número, y las cuatro API keys en {@code null}: sus valores se
     * asignarán cuando exista el sprint que los administre.</p>
     *
     * @param organizacion organización dueña de la configuración (obligatoria)
     */
    public ConfiguracionTenant(Organizacion organizacion) {
        this.organizacion = organizacion;
    }

    /**
     * Crea la configuración de una organización a partir del payload completo.
     *
     * <p>Es el único camino para poblar las columnas de credenciales y WhatsApp, porque la entidad no
     * expone setters: cada escritura nace de una construcción explícita.</p>
     *
     * @param organizacion       organización dueña de la configuración (obligatoria)
     * @param notifApiKey        clave de la API de notificaciones (opcional)
     * @param storageApiKey      clave de la API de almacenamiento (opcional)
     * @param paymentApiKey      clave de la API de pagos (opcional)
     * @param auditApiKey        clave de la API de auditoría (opcional)
     * @param whatsappConectado  si el canal de WhatsApp está conectado
     * @param whatsappNumero     número de WhatsApp (opcional, máx. 20 caracteres)
     */
    public ConfiguracionTenant(Organizacion organizacion, String notifApiKey, String storageApiKey,
            String paymentApiKey, String auditApiKey, boolean whatsappConectado, String whatsappNumero) {
        this.organizacion = organizacion;
        this.notifApiKey = notifApiKey;
        this.storageApiKey = storageApiKey;
        this.paymentApiKey = paymentApiKey;
        this.auditApiKey = auditApiKey;
        this.whatsappConectado = whatsappConectado;
        this.whatsappNumero = whatsappNumero;
    }

    public UUID getId() {
        return id;
    }

    public Organizacion getOrganizacion() {
        return organizacion;
    }

    public String getNotifApiKey() {
        return notifApiKey;
    }

    public String getStorageApiKey() {
        return storageApiKey;
    }

    public String getPaymentApiKey() {
        return paymentApiKey;
    }

    public String getAuditApiKey() {
        return auditApiKey;
    }

    /** Getter JavaBeans para el primitivo {@code whatsappConectado}. */
    public boolean isWhatsappConectado() {
        return whatsappConectado;
    }

    public String getWhatsappNumero() {
        return whatsappNumero;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    /**
     * Igualdad basada SOLO en el identificador persistente: dos instancias transitorias nunca son
     * iguales, y dos referencias al mismo registro lo son aunque una sea un proxy de Hibernate, porque
     * se compara leyendo el {@code id} mediante el getter.
     */
    @Override
    public final boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof ConfiguracionTenant otra)) {
            return false;
        }
        return getId() != null && getId().equals(otra.getId());
    }

    /**
     * Hash estable durante todo el ciclo de vida de la entidad: se calcula de la clase y no de
     * {@code id} ni de campos mutables, así que no cambia cuando Hibernate asigna el UUID.
     */
    @Override
    public final int hashCode() {
        return ConfiguracionTenant.class.hashCode();
    }

    /**
     * Representación sin datos sensibles: omite las cuatro API keys, porque su filtración a logs sería
     * un incidente de seguridad.
     */
    @Override
    public String toString() {
        return "ConfiguracionTenant{id=" + id
                + ", whatsappConectado=" + whatsappConectado
                + ", whatsappNumero='" + whatsappNumero + '\''
                + ", createdAt=" + createdAt
                + '}';
    }
}
