package com.intoglobe.clinicas.model;

import java.math.BigDecimal;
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
 * Nota de consulta de una cita, espejo de la tabla {@code nota_consulta} de la V13 y de las columnas
 * clínicas estructuradas que agrega la V14.
 *
 * <p>Solo la original lleva cita; la corrección la deja nula y llega a la cita, a la organización y al
 * paciente por {@link #correccionDe}, así que esos datos no se duplican en la fila. No hay baja lógica ni
 * reescritura de un registro cerrado: una nota clínica se corrige con otra nota.</p>
 *
 * <p>Los signos vitales son opcionales —NOM-004 los pide "según se requiera"—, mientras que el
 * diagnóstico y el tratamiento son obligatorios en toda nota de evolución, igual que {@link #contenido}.
 * La corrección ({@link #NotaConsulta(Usuario, String, NotaConsulta)}) no los recibe a propósito: su
 * contrato ({@code CorreccionNotaRequest}) solo enmienda el texto libre, no los datos estructurados de la
 * nota que corrige.</p>
 */
@Entity
@Table(name = "nota_consulta")
public class NotaConsulta {

    @Id
    @UuidGenerator
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** Nula en una corrección: el {@code CHECK} de exclusividad mutua impide la fila sin dueño y la que tiene
     * los dos valores. */
    @ManyToOne(fetch = FetchType.LAZY, optional = true)
    @JoinColumn(name = "cita_id", nullable = true)
    private Cita cita;

    /** Quién responde por el registro; el nombre vive en {@code usuario} y no se copia aquí. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "autor_id", nullable = false)
    private Usuario autor;

    /** Texto libre sin límite porque la columna es {@code TEXT}; la obligatoriedad la exige el DTO. */
    @Column(name = "contenido", nullable = false)
    private String contenido;

    /** {@code null} = borrador editable; con valor = inmutable, y cualquier cambio posterior es otra fila. */
    @Column(name = "cerrada_en")
    private OffsetDateTime cerradaEn;

    /** Apunta al registro corregido; nula en una original, y es la única vía de la corrección a su cita. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "correccion_de")
    private NotaConsulta correccionDe;

    /** Talla en centímetros; {@code null} cuando esta nota no la registró. */
    @Column(name = "talla_cm", precision = 5, scale = 2)
    private BigDecimal tallaCm;

    /** Peso en kilogramos; {@code null} cuando esta nota no lo registró. */
    @Column(name = "peso_kg", precision = 5, scale = 2)
    private BigDecimal pesoKg;

    /** Temperatura en grados Celsius; {@code null} cuando esta nota no la registró. */
    @Column(name = "temperatura_c", precision = 4, scale = 1)
    private BigDecimal temperaturaC;

    /** Tensión arterial sistólica en mmHg; {@code null} cuando esta nota no la registró. */
    @Column(name = "ta_sistolica")
    private Short taSistolica;

    /** Tensión arterial diastólica en mmHg; {@code null} cuando esta nota no la registró. */
    @Column(name = "ta_diastolica")
    private Short taDiastolica;

    /** Frecuencia cardiaca en latidos por minuto; {@code null} cuando esta nota no la registró. */
    @Column(name = "frecuencia_cardiaca")
    private Short frecuenciaCardiaca;

    /** Frecuencia respiratoria en respiraciones por minuto; {@code null} cuando esta nota no la registró. */
    @Column(name = "frecuencia_respiratoria")
    private Short frecuenciaRespiratoria;

    /** Código del catálogo; opcional porque no toda consulta cierra en un diagnóstico codificable. */
    @ManyToOne(fetch = FetchType.LAZY, optional = true)
    @JoinColumn(name = "diagnostico_cie10")
    private Cie10Codigo diagnosticoCie10;

    /**
     * Diagnóstico en texto libre. Obligatorio en una original —el DTO lo exige con {@code @NotBlank}—,
     * pero nullable en la columna: como {@link #cita}, una corrección no lo recibe y nace con él en
     * {@code null}.
     */
    @Column(name = "diagnostico_texto")
    private String diagnosticoTexto;

    /** Tratamiento e indicaciones; mismo criterio de obligatoriedad que {@link #diagnosticoTexto}. */
    @Column(name = "tratamiento")
    private String tratamiento;

    /** La pone Hibernate al insertar, no el cliente: la retención se cuenta sobre esta marca. */
    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    /** Requerido por JPA; el código de negocio usa los dos constructores de abajo. */
    protected NotaConsulta() {
    }

    /** La original: nace en borrador y ocupa el único hueco de su cita. */
    public NotaConsulta(Cita cita, Usuario autor, String contenido,
            BigDecimal tallaCm, BigDecimal pesoKg, BigDecimal temperaturaC,
            Short taSistolica, Short taDiastolica, Short frecuenciaCardiaca, Short frecuenciaRespiratoria,
            Cie10Codigo diagnosticoCie10, String diagnosticoTexto, String tratamiento) {
        this.cita = cita;
        this.autor = autor;
        this.contenido = contenido;
        this.tallaCm = tallaCm;
        this.pesoKg = pesoKg;
        this.temperaturaC = temperaturaC;
        this.taSistolica = taSistolica;
        this.taDiastolica = taDiastolica;
        this.frecuenciaCardiaca = frecuenciaCardiaca;
        this.frecuenciaRespiratoria = frecuenciaRespiratoria;
        this.diagnosticoCie10 = diagnosticoCie10;
        this.diagnosticoTexto = diagnosticoTexto;
        this.tratamiento = tratamiento;
    }

    /**
     * La corrección: no recibe cita a propósito, porque la base no acepta una corrección con {@code cita_id}
     * y su cita se lee de la original. Tampoco recibe signos vitales, diagnóstico ni tratamiento: su
     * contrato ({@code CorreccionNotaRequest}) solo enmienda el texto libre, así que esas columnas nacen en
     * {@code null} en la fila de la corrección y el dato estructurado vigente sigue siendo el de la
     * original.
     */
    public NotaConsulta(Usuario autor, String contenido, NotaConsulta original) {
        this.autor = autor;
        this.contenido = contenido;
        this.correccionDe = original;
    }

    /**
     * Deriva la corrección: nace con la cita nula y su cita se lee de esta original, que no se reescribe. Si
     * el registro corrigible está cerrado lo decide el servicio, que responde 409.
     */
    public NotaConsulta corregir(Usuario autor, String contenido) {
        return new NotaConsulta(autor, contenido, this);
    }

    /**
     * Reescribe el contenido y los datos clínicos estructurados juntos: es la misma operación de edición
     * del borrador, y separarla en dos solo arriesgaría dejar la nota a medio actualizar. Si el registro
     * está cerrado lo decide el servicio, que responde 409, y esta operación no toca cita, autor,
     * corrección ni cierre.
     */
    public void actualizarDatosClinicos(String contenido,
            BigDecimal tallaCm, BigDecimal pesoKg, BigDecimal temperaturaC,
            Short taSistolica, Short taDiastolica, Short frecuenciaCardiaca, Short frecuenciaRespiratoria,
            Cie10Codigo diagnosticoCie10, String diagnosticoTexto, String tratamiento) {
        this.contenido = contenido;
        this.tallaCm = tallaCm;
        this.pesoKg = pesoKg;
        this.temperaturaC = temperaturaC;
        this.taSistolica = taSistolica;
        this.taDiastolica = taDiastolica;
        this.frecuenciaCardiaca = frecuenciaCardiaca;
        this.frecuenciaRespiratoria = frecuenciaRespiratoria;
        this.diagnosticoCie10 = diagnosticoCie10;
        this.diagnosticoTexto = diagnosticoTexto;
        this.tratamiento = tratamiento;
    }

    /**
     * No reescribe la marca existente: cerrar dos veces es idempotente y movería la fecha sobre la que se
     * cuenta la retención.
     */
    public void cerrar(OffsetDateTime cerradaEn) {
        if (this.cerradaEn == null) {
            this.cerradaEn = cerradaEn;
        }
    }

    public UUID getId() {
        return id;
    }

    public Cita getCita() {
        return cita;
    }

    public Usuario getAutor() {
        return autor;
    }

    public String getContenido() {
        return contenido;
    }

    public OffsetDateTime getCerradaEn() {
        return cerradaEn;
    }

    public NotaConsulta getCorreccionDe() {
        return correccionDe;
    }

    public BigDecimal getTallaCm() {
        return tallaCm;
    }

    public BigDecimal getPesoKg() {
        return pesoKg;
    }

    public BigDecimal getTemperaturaC() {
        return temperaturaC;
    }

    public Short getTaSistolica() {
        return taSistolica;
    }

    public Short getTaDiastolica() {
        return taDiastolica;
    }

    public Short getFrecuenciaCardiaca() {
        return frecuenciaCardiaca;
    }

    public Short getFrecuenciaRespiratoria() {
        return frecuenciaRespiratoria;
    }

    public Cie10Codigo getDiagnosticoCie10() {
        return diagnosticoCie10;
    }

    public String getDiagnosticoTexto() {
        return diagnosticoTexto;
    }

    public String getTratamiento() {
        return tratamiento;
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
        if (!(obj instanceof NotaConsulta otra)) {
            return false;
        }
        return getId() != null && getId().equals(otra.getId());
    }

    /** De la clase y no de campos mutables: no cambia cuando Hibernate asigna el UUID ni cuando se cierra. */
    @Override
    public final int hashCode() {
        return NotaConsulta.class.hashCode();
    }

    /**
     * Omite las asociaciones —leerlas forzaría la carga perezosa— y el contenido: termina en un log y es
     * dato clínico.
     */
    @Override
    public String toString() {
        return "NotaConsulta{id=" + id
                + ", cerradaEn=" + cerradaEn
                + ", createdAt=" + createdAt
                + '}';
    }
}
