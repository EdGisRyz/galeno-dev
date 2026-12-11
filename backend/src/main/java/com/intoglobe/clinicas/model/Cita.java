package com.intoglobe.clinicas.model;

import java.time.OffsetDateTime;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UuidGenerator;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * Cita de un paciente con un médico en un consultorio, espejo de la tabla {@code cita}: la de V1 más las
 * columnas y los CHECK de la V12.
 *
 * <p>Una cita no se borra ni se mueve —cuatro tablas la referencian y el expediente cuelga de ella—: su
 * baja es el estado y su reprogramación es otra cita enlazada por {@link #citaOrigen}. Las asociaciones
 * son {@code LAZY} y unidireccionales porque ningún listado necesita los datos completos de las otras
 * tablas, y la relación inversa produciría un N+1.</p>
 */
@Entity
@Table(name = "cita")
public class Cita {

    @Id
    @UuidGenerator
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organizacion_id", nullable = false)
    private Organizacion organizacion;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "paciente_id", nullable = false)
    private Paciente paciente;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "medico_id", nullable = false)
    private Medico medico;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "consultorio_id", nullable = false)
    private Consultorio consultorio;

    /** Inmutable: reprogramar crea otra cita enlazada en lugar de mover la que ya ocurrió. */
    @Column(name = "fecha_hora", nullable = false, updatable = false)
    private OffsetDateTime fechaHora;

    /** Minutos de la cita, heredados del bloque de horario del médico; la columna no declara CHECK. */
    @Column(name = "duracion_min", nullable = false)
    private short duracionMin;

    /** Nace en {@code SIN_CONFIRMAR} como el DEFAULT de la columna: el estado inicial no lo elige el cliente. */
    @Enumerated(EnumType.STRING)
    @Column(name = "estado", length = 20, nullable = false)
    private EstadoCita estado = EstadoCita.SIN_CONFIRMAR;

    /** Motivo de la consulta; el de la cancelación va en {@link #motivoCancelacion}: uno es clínico y el otro no. */
    @Column(name = "motivo")
    private String motivo;

    /** Columna propia de la V12: escribirla en {@link #motivo} mezclaría dos datos. */
    @Column(name = "motivo_cancelacion")
    private String motivoCancelacion;

    @Column(name = "cancelada_en")
    private OffsetDateTime canceladaEn;

    /** Categoría del rol que canceló, no la cuenta: el usuario concreto queda en la auditoría. */
    @Enumerated(EnumType.STRING)
    @Column(name = "cancelada_por", length = 20)
    private CanceladaPor canceladaPor;

    /** Cita que esta reemplazó; nula en la primera agendación. No es única: la cadena es un árbol, no una fila. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "cita_origen_id")
    private Cita citaOrigen;

    /** La pone Hibernate al insertar, no el cliente: por eso un 201 necesita el flush para poder devolverla. */
    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    /** Requerido por JPA; el código de negocio usa el constructor de abajo. */
    protected Cita() {
    }

    /** Primera agendación: sin cita de origen, porque no reemplaza a ninguna. */
    public Cita(Organizacion organizacion, Paciente paciente, Medico medico, Consultorio consultorio,
            OffsetDateTime fechaHora, short duracionMin, String motivo) {
        this(organizacion, paciente, medico, consultorio, fechaHora, duracionMin, motivo, null);
    }

    /**
     * El vínculo con el origen se fija al crear la fila y no después: cambiarlo reescribiría la cadena de
     * atenciones.
     */
    public Cita(Organizacion organizacion, Paciente paciente, Medico medico, Consultorio consultorio,
            OffsetDateTime fechaHora, short duracionMin, String motivo, Cita citaOrigen) {
        this.organizacion = organizacion;
        this.paciente = paciente;
        this.medico = medico;
        this.consultorio = consultorio;
        this.fechaHora = fechaHora;
        this.duracionMin = duracionMin;
        this.motivo = motivo;
        this.citaOrigen = citaOrigen;
    }

    /**
     * Cancelar es un estado con sus tres columnas y no un cambio de estado: exige datos que un cambio de
     * estado no tiene. No toca {@link #motivo}, que es el motivo clínico de la consulta.
     */
    public void cancelar(String motivoCancelacion, OffsetDateTime canceladaEn,
            CanceladaPor canceladaPor) {
        this.estado = EstadoCita.CANCELADA;
        this.motivoCancelacion = motivoCancelacion;
        this.canceladaEn = canceladaEn;
        this.canceladaPor = canceladaPor;
    }

    /**
     * No la mueve ni la copia: la cita viva es la nueva y esta conserva su fecha y su médico como registro
     * de lo que pasó.
     */
    public void marcarReagendada() {
        this.estado = EstadoCita.REAGENDADA;
    }

    /**
     * Solo el estado: renegociar aquí fecha o consultorio convertiría una confirmación en una
     * reprogramación silenciosa.
     */
    public void confirmar() {
        this.estado = EstadoCita.CONFIRMADA;
    }

    /** Se permite sobre una cita ya pasada: la consulta ocurre antes de que alguien la registre en pantalla. */
    public void marcarAtendida() {
        this.estado = EstadoCita.ATENDIDA;
    }

    /** Aparte de la cancelación: una libera el hueco y la otra deja constancia de que el paciente no llegó. */
    public void marcarNoAsistio() {
        this.estado = EstadoCita.NO_ASISTIO;
    }

    public UUID getId() {
        return id;
    }

    public Organizacion getOrganizacion() {
        return organizacion;
    }

    public Paciente getPaciente() {
        return paciente;
    }

    public Medico getMedico() {
        return medico;
    }

    public Consultorio getConsultorio() {
        return consultorio;
    }

    public OffsetDateTime getFechaHora() {
        return fechaHora;
    }

    public short getDuracionMin() {
        return duracionMin;
    }

    public EstadoCita getEstado() {
        return estado;
    }

    public String getMotivo() {
        return motivo;
    }

    public String getMotivoCancelacion() {
        return motivoCancelacion;
    }

    public OffsetDateTime getCanceladaEn() {
        return canceladaEn;
    }

    public CanceladaPor getCanceladaPor() {
        return canceladaPor;
    }

    public Cita getCitaOrigen() {
        return citaOrigen;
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
        if (!(obj instanceof Cita otra)) {
            return false;
        }
        return getId() != null && getId().equals(otra.getId());
    }

    /**
     * De la clase y no de campos mutables: no cambia cuando Hibernate asigna el UUID ni cuando cambia el
     * estado.
     */
    @Override
    public final int hashCode() {
        return Cita.class.hashCode();
    }

    /**
     * Omite las asociaciones —leerlas forzaría la carga perezosa— y los motivos: termina en un log y son
     * dato clínico.
     */
    @Override
    public String toString() {
        return "Cita{id=" + id
                + ", fechaHora=" + fechaHora
                + ", estado=" + estado
                + '}';
    }
}
