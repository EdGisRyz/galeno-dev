package com.intoglobe.clinicas.model;

import java.time.OffsetDateTime;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UuidGenerator;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * Medicamento de la receta de una nota de consulta, espejo de la tabla {@code prescripcion} de la
 * V15.
 *
 * <p>Cuelga siempre de una {@link NotaConsulta} <strong>original</strong>: no repite paciente, médico
 * ni organización, que se resuelven atravesando {@code notaConsulta.cita}. Que la nota sea una
 * original cerrada o en borrador —nunca una corrección— lo exige el servicio, no esta entidad.</p>
 *
 * <p>No hay edición de sus datos: un medicamento mal capturado se suspende y se agrega otro. Lo único
 * que cambia tras el alta es {@link #activo}, con {@link #suspender()} y {@link #reactivar()}.</p>
 */
@Entity
@Table(name = "prescripcion")
public class Prescripcion {

    @Id
    @UuidGenerator
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "nota_consulta_id", nullable = false)
    private NotaConsulta notaConsulta;

    @Column(name = "medicamento", nullable = false)
    private String medicamento;

    @Column(name = "nombre_comercial")
    private String nombreComercial;

    @Column(name = "dosis", nullable = false)
    private String dosis;

    @Column(name = "via_administracion")
    private String viaAdministracion;

    @Column(name = "frecuencia", nullable = false)
    private String frecuencia;

    @Column(name = "duracion", nullable = false)
    private String duracion;

    @Column(name = "instrucciones")
    private String instrucciones;

    /** Idempotente con {@link #suspender()}/{@link #reactivar()}, igual que {@code Medico.activo}. */
    @Column(name = "activo", nullable = false)
    private boolean activo = true;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    /** Requerido por JPA; el código de negocio usa el constructor de abajo. */
    protected Prescripcion() {
    }

    public Prescripcion(NotaConsulta notaConsulta, String medicamento, String nombreComercial,
            String dosis, String viaAdministracion, String frecuencia, String duracion,
            String instrucciones) {
        this.notaConsulta = notaConsulta;
        this.medicamento = medicamento;
        this.nombreComercial = nombreComercial;
        this.dosis = dosis;
        this.viaAdministracion = viaAdministracion;
        this.frecuencia = frecuencia;
        this.duracion = duracion;
        this.instrucciones = instrucciones;
    }

    /** Suspender un medicamento ya suspendido no cambia nada: idempotente, como {@code Medico.desactivar()}. */
    public void suspender() {
        this.activo = false;
    }

    /** Reactivar uno ya activo no cambia nada: idempotente, como {@code Medico.activar()}. */
    public void reactivar() {
        this.activo = true;
    }

    public UUID getId() {
        return id;
    }

    public NotaConsulta getNotaConsulta() {
        return notaConsulta;
    }

    public String getMedicamento() {
        return medicamento;
    }

    public String getNombreComercial() {
        return nombreComercial;
    }

    public String getDosis() {
        return dosis;
    }

    public String getViaAdministracion() {
        return viaAdministracion;
    }

    public String getFrecuencia() {
        return frecuencia;
    }

    public String getDuracion() {
        return duracion;
    }

    public String getInstrucciones() {
        return instrucciones;
    }

    public boolean isActivo() {
        return activo;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    /**
     * Solo por identificador persistente: dos transitorias no son iguales y dos referencias al mismo
     * registro sí, aunque una sea un proxy.
     */
    @Override
    public final boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof Prescripcion otra)) {
            return false;
        }
        return getId() != null && getId().equals(otra.getId());
    }

    /** De la clase y no de campos mutables: no cambia cuando Hibernate asigna el UUID ni al suspender. */
    @Override
    public final int hashCode() {
        return Prescripcion.class.hashCode();
    }

    /** Omite el medicamento y sus indicaciones: terminan en un log y son dato clínico. */
    @Override
    public String toString() {
        return "Prescripcion{id=" + id
                + ", activo=" + activo
                + ", createdAt=" + createdAt
                + '}';
    }
}
