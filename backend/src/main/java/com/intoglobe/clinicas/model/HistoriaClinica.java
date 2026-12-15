package com.intoglobe.clinicas.model;

import java.time.OffsetDateTime;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.annotations.UuidGenerator;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

/**
 * Antecedentes del paciente —heredofamiliares, personales patológicos y personales no patológicos—,
 * espejo columna por columna de la tabla {@code historia_clinica} de la V14.
 *
 * <p>Es una fila por paciente, no por cita ni por nota: NOM-004-SSA3-2012 pide estos antecedentes una
 * sola vez, y repetirlos en cada {@link NotaConsulta} no agregaría nada. La relación con
 * {@link Paciente} es 1-1, unidireccional y obligatoria, igual que {@link ConfiguracionTenant} lo es
 * con {@link Organizacion}.</p>
 *
 * <p>No nace con el paciente: la fila se crea en la primera edición que haga un médico (alta
 * perezosa, como el borrador de {@link NotaConsulta}), así que las tres columnas de antecedentes son
 * {@code NULL}-ables hasta que alguien las llena.</p>
 */
@Entity
@Table(name = "historia_clinica")
public class HistoriaClinica {

    @Id
    @UuidGenerator
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "paciente_id", nullable = false, unique = true)
    private Paciente paciente;

    @Column(name = "antecedentes_heredofamiliares")
    private String antecedentesHeredofamiliares;

    @Column(name = "antecedentes_personales_patologicos")
    private String antecedentesPersonalesPatologicos;

    @Column(name = "antecedentes_personales_no_patologicos")
    private String antecedentesPersonalesNoPatologicos;

    /** Quién escribió la última edición; el nombre vive en {@code usuario} y no se copia aquí. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "autor_id", nullable = false)
    private Usuario autor;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    /** Requerido por JPA; el código de negocio usa el constructor de abajo. */
    protected HistoriaClinica() {
    }

    /**
     * Crea la historia clínica de un paciente, vacía: las tres columnas de antecedentes nacen en
     * {@code null} y se llenan con {@link #actualizarAntecedentes}.
     *
     * @param paciente paciente dueño de la historia clínica (obligatorio)
     * @param autor    cuenta que la crea (obligatorio)
     */
    public HistoriaClinica(Paciente paciente, Usuario autor) {
        this.paciente = paciente;
        this.autor = autor;
    }

    /**
     * Reescribe los tres antecedentes y a quien firma la edición. No hay borrador ni cierre como en
     * {@link NotaConsulta}: los antecedentes se actualizan según evoluciona el paciente, y la fecha de
     * {@code updated_at} ya dice cuándo fue la última vez.
     *
     * @param autor                                cuenta que firma esta edición
     * @param antecedentesHeredofamiliares          antecedentes heredofamiliares, o {@code null}
     * @param antecedentesPersonalesPatologicos     antecedentes personales patológicos, o {@code null}
     * @param antecedentesPersonalesNoPatologicos   antecedentes personales no patológicos
     *                                              (incluidas alergias), o {@code null}
     */
    public void actualizarAntecedentes(Usuario autor, String antecedentesHeredofamiliares,
            String antecedentesPersonalesPatologicos, String antecedentesPersonalesNoPatologicos) {
        this.autor = autor;
        this.antecedentesHeredofamiliares = antecedentesHeredofamiliares;
        this.antecedentesPersonalesPatologicos = antecedentesPersonalesPatologicos;
        this.antecedentesPersonalesNoPatologicos = antecedentesPersonalesNoPatologicos;
    }

    public UUID getId() {
        return id;
    }

    public Paciente getPaciente() {
        return paciente;
    }

    public String getAntecedentesHeredofamiliares() {
        return antecedentesHeredofamiliares;
    }

    public String getAntecedentesPersonalesPatologicos() {
        return antecedentesPersonalesPatologicos;
    }

    public String getAntecedentesPersonalesNoPatologicos() {
        return antecedentesPersonalesNoPatologicos;
    }

    public Usuario getAutor() {
        return autor;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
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
        if (!(obj instanceof HistoriaClinica otra)) {
            return false;
        }
        return getId() != null && getId().equals(otra.getId());
    }

    /** De la clase y no de campos mutables: no cambia cuando Hibernate asigna el UUID ni al editar. */
    @Override
    public final int hashCode() {
        return HistoriaClinica.class.hashCode();
    }

    /** Omite los tres antecedentes: terminan en un log y son dato clínico. */
    @Override
    public String toString() {
        return "HistoriaClinica{id=" + id
                + ", createdAt=" + createdAt
                + ", updatedAt=" + updatedAt
                + '}';
    }
}
