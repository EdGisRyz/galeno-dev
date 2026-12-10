package com.intoglobe.clinicas.model;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Locale;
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
 * Paciente atendido en una organización. Espejo columna por columna de la tabla {@code paciente} —la de
 * V1 más las seis columnas de la ficha que agregó V8— (schema congelado).
 *
 * <ul>
 *   <li>La organización es un {@code @ManyToOne} perezoso y unidireccional: el listado no necesita sus
 *       datos y cargarlos de forma anticipada produciría un N+1 en cada consulta.</li>
 *   <li>La baja es lógica: {@code cita.paciente_id} y {@code adjunto.paciente_id} son {@code NO ACTION}
 *       en V1 —la base bloquearía el borrado— y, si no lo hiciera, se perdería el historial clínico.
 *       {@link #activar()} existe para el paciente que vuelve, porque recrearlo partiría su historial.</li>
 *   <li>{@link #sexo} es {@link String} de un carácter y no un enum: los valores {@code 'M', 'F', 'O'}
 *       los impone el CHECK {@code paciente_sexo_check} de V1. {@link #notas} no declara longitud porque
 *       la columna es {@code TEXT}: fijar un máximo inventaría una restricción que la base no tiene.</li>
 *   <li>{@link #fechaNacimiento} es {@link LocalDate} porque la columna es {@code DATE} sin hora ni zona;
 *       {@link #createdAt} es {@link OffsetDateTime} porque es {@code TIMESTAMP WITH TIME ZONE} y
 *       {@code LocalDateTime} perdería el desplazamiento.</li>
 *   <li>La ficha administrativa se agrega con
 *       {@link #registrarFicha(String, String, String, String, String, String)} y no con el constructor:
 *       la ficha puede faltar y no forma parte de la identidad con la que el paciente se crea.</li>
 *   <li>{@link #curp} se guarda <strong>canónica</strong> por {@link #normalizarCurp(String)}: recortada
 *       y en mayúsculas, para que {@code sasc850101mdfrrn01} y {@code SASC850101MDFRRN01} sean el mismo
 *       paciente; el vacío se guarda como {@code null} para que dos pacientes sin CURP no colisionen en
 *       la restricción única, cuya forma en mayúsculas fija el CHECK
 *       {@code paciente_curp_mayusculas_check} de V9.</li>
 *   <li>La validación de entrada vive en el DTO de petición, nunca en esta entidad.</li>
 * </ul>
 */
@Entity
@Table(name = "paciente")
public class Paciente {

    @Id
    @UuidGenerator
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organizacion_id", nullable = false)
    private Organizacion organizacion;

    @Column(name = "nombre", length = 160, nullable = false)
    private String nombre;

    @Column(name = "telefono", length = 20)
    private String telefono;

    @Column(name = "fecha_nacimiento")
    private LocalDate fechaNacimiento;

    /** Sexo registrado, un carácter; el CHECK {@code paciente_sexo_check} de V1 limita a {@code 'M', 'F', 'O'}. */
    @Column(name = "sexo", length = 1)
    private String sexo;

    @Column(name = "email", length = 180)
    private String email;

    /** Notas libres. La columna es {@code TEXT}: sin límite declarado en V1. */
    @Column(name = "notas")
    private String notas;

    /**
     * CURP opcional, {@code VARCHAR(18)} y única por organización
     * ({@code paciente_organizacion_id_curp_key}); se guarda canónica con {@link #normalizarCurp(String)}.
     */
    @Column(name = "curp", length = 18)
    private String curp;

    @Column(name = "ocupacion", length = 120)
    private String ocupacion;

    @Column(name = "domicilio", length = 240)
    private String domicilio;

    @Column(name = "nombre_responsable", length = 160)
    private String nombreResponsable;

    @Column(name = "telefono_responsable", length = 20)
    private String telefonoResponsable;

    @Column(name = "parentesco", length = 40)
    private String parentesco;

    @Column(name = "activo", nullable = false)
    private boolean activo = true;

    /**
     * Fecha de creación asignada por Hibernate al insertar: {@code TIMESTAMP WITH TIME ZONE} en V1, de ahí
     * {@link OffsetDateTime}, y {@code updatable = false} para que ninguna actualización la reescriba.
     */
    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    /** Constructor requerido por JPA; el código de negocio usa
     * {@link #Paciente(Organizacion, String, String, LocalDate, String, String, String)}. */
    protected Paciente() {
    }

    /**
     * Crea un paciente nuevo con {@code activo = true} y {@code createdAt} tomado del reloj ahora: no es
     * parámetro porque el cliente no puede fijarlo.
     *
     * @param organizacion    organización a la que pertenece el paciente (obligatoria)
     * @param nombre          nombre del paciente (obligatorio, 1..160 caracteres)
     * @param telefono        teléfono de contacto (opcional, máx. 20 caracteres)
     * @param fechaNacimiento fecha de nacimiento (opcional, {@code DATE})
     * @param sexo            sexo registrado (opcional, uno de {@code 'M', 'F', 'O'})
     * @param email           correo electrónico (opcional, máx. 180 caracteres)
     * @param notas           notas libres (opcional, columna {@code TEXT})
     */
    public Paciente(Organizacion organizacion, String nombre, String telefono, LocalDate fechaNacimiento,
            String sexo, String email, String notas) {
        this.organizacion = organizacion;
        this.nombre = nombre;
        this.telefono = telefono;
        this.fechaNacimiento = fechaNacimiento;
        this.sexo = sexo;
        this.email = email;
        this.notas = notas;
    }

    /**
     * Un {@code null} en cualquier opcional borra el valor anterior (el PUT es un reemplazo). Nunca
     * modifica {@code id}, {@code activo}, {@code createdAt} ni {@code organizacion}: actualizar a un
     * inactivo no lo reactiva, la fecha de alta no se reescribe y mover al paciente de organización
     * dejaría su historial clínico en otra clínica.
     *
     * @param nombre          nuevo nombre (obligatorio, 1..160 caracteres)
     * @param telefono        nuevo teléfono o {@code null} para borrarlo
     * @param fechaNacimiento nueva fecha de nacimiento o {@code null} para borrarla
     * @param sexo            nuevo sexo o {@code null} para borrarlo
     * @param email           nuevo correo o {@code null} para borrarlo
     * @param notas           nuevas notas o {@code null} para borrarlas
     */
    public void actualizarDatos(String nombre, String telefono, LocalDate fechaNacimiento, String sexo,
            String email, String notas) {
        this.nombre = nombre;
        this.telefono = telefono;
        this.fechaNacimiento = fechaNacimiento;
        this.sexo = sexo;
        this.email = email;
        this.notas = notas;
    }

    /**
     * Es una operación aparte del constructor y no una ampliación de su firma: el paciente se crea con los
     * siete datos que lo identifican y la ficha se completa después —o nunca, porque los seis campos son
     * opcionales—. Un {@code null} en cualquiera borra el valor anterior, y nunca se tocan {@code id},
     * {@code organizacion}, {@code activo} ni {@code createdAt}.
     *
     * @param curp               CURP del paciente, o {@code null} si no se registró; se guarda
     *                           canónica (recortada y en mayúsculas)
     * @param ocupacion          ocupación del paciente, o {@code null}
     * @param domicilio          domicilio del paciente, o {@code null}
     * @param nombreResponsable  nombre del responsable, o {@code null}
     * @param telefonoResponsable teléfono del responsable, o {@code null}
     * @param parentesco         parentesco del responsable con el paciente, o {@code null}
     */
    public void registrarFicha(String curp, String ocupacion, String domicilio, String nombreResponsable,
            String telefonoResponsable, String parentesco) {
        this.curp = normalizarCurp(curp);
        this.ocupacion = ocupacion;
        this.domicilio = domicilio;
        this.nombreResponsable = nombreResponsable;
        this.telefonoResponsable = telefonoResponsable;
        this.parentesco = parentesco;
    }

    /**
     * Es la única definición de «la misma CURP» del módulo —la usan la entidad al escribir, el DTO antes de
     * validar y el servicio al comprobar si está ocupada—: sin un único lugar, guardar en mayúsculas y
     * buscar en minúsculas daría dos respuestas a la misma pregunta. Solo recorta y cambia la caja, y el
     * vacío pasa a {@code null} para que los pacientes sin CURP no colisionen en la restricción única. Es
     * idempotente, así que las capas pueden llamarla sin coordinarse.
     *
     * @param curp CURP tal como llegó del cliente, o {@code null}
     * @return la CURP recortada y en mayúsculas, o {@code null} si la entrada era nula o vacía
     */
    public static String normalizarCurp(String curp) {
        if (curp == null) {
            return null;
        }
        var recortada = curp.strip();
        return recortada.isEmpty() ? null : recortada.toUpperCase(Locale.ROOT);
    }

    /** Baja lógica e idempotente: desactivar un paciente ya inactivo no produce error. */
    public void desactivar() {
        this.activo = false;
    }

    /**
     * Es idempotente: activar uno ya activo no produce error ni duplica la fila. Existe porque un paciente
     * que vuelve después de meses debe seguir siendo el mismo registro, y crearlo de nuevo partiría su
     * historial entre dos identificadores.
     */
    public void activar() {
        this.activo = true;
    }

    public UUID getId() {
        return id;
    }

    public Organizacion getOrganizacion() {
        return organizacion;
    }

    public String getNombre() {
        return nombre;
    }

    public String getTelefono() {
        return telefono;
    }

    public LocalDate getFechaNacimiento() {
        return fechaNacimiento;
    }

    public String getSexo() {
        return sexo;
    }

    public String getEmail() {
        return email;
    }

    public String getNotas() {
        return notas;
    }

    public String getCurp() {
        return curp;
    }

    public String getOcupacion() {
        return ocupacion;
    }

    public String getDomicilio() {
        return domicilio;
    }

    public String getNombreResponsable() {
        return nombreResponsable;
    }

    public String getTelefonoResponsable() {
        return telefonoResponsable;
    }

    public String getParentesco() {
        return parentesco;
    }

    /** Getter JavaBeans para el primitivo {@code activo}. */
    public boolean isActivo() {
        return activo;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    /**
     * Igualdad SOLO por identificador persistente: dos instancias transitorias nunca son iguales y dos
     * referencias al mismo registro sí, aunque una sea un proxy de Hibernate, porque se compara leyendo el
     * {@code id} con el getter.
     */
    @Override
    public final boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof Paciente otro)) {
            return false;
        }
        return getId() != null && getId().equals(otro.getId());
    }

    /**
     * Hash estable durante todo el ciclo de vida: se calcula a partir de la clase y no de {@code id} ni
     * de campos mutables, así que no cambia cuando Hibernate asigna el UUID ni cuando
     * {@link #actualizarDatos(String, String, LocalDate, String, String, String)} cambia los datos.
     */
    @Override
    public final int hashCode() {
        return Paciente.class.hashCode();
    }

    /**
     * Representación legible que omite la organización, el correo y las notas: leer la organización
     * forzaría la asociación perezosa —y podría lanzar {@code LazyInitializationException} fuera de una
     * transacción—, y el correo y las notas son datos que no deben acabar en un log.
     */
    @Override
    public String toString() {
        return "Paciente{id=" + id
                + ", nombre='" + nombre + '\''
                + ", activo=" + activo
                + ", createdAt=" + createdAt
                + '}';
    }
}
