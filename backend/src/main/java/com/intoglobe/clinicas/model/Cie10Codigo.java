package com.intoglobe.clinicas.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Catálogo CIE-10, espejo de la tabla {@code cie10_codigo} de la V14. No cuelga de ninguna
 * organización —el catálogo es el mismo para todas— y es de solo lectura: lo siembra la migración y
 * ninguna ruta lo escribe.
 */
@Entity
@Table(name = "cie10_codigo")
public class Cie10Codigo {

    @Id
    @Column(name = "codigo", nullable = false, updatable = false, length = 10)
    private String codigo;

    @Column(name = "descripcion", nullable = false)
    private String descripcion;

    /** Requerido por JPA. */
    protected Cie10Codigo() {
    }

    public String getCodigo() {
        return codigo;
    }

    public String getDescripcion() {
        return descripcion;
    }

    @Override
    public final boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof Cie10Codigo otro)) {
            return false;
        }
        return codigo != null && codigo.equals(otro.codigo);
    }

    @Override
    public final int hashCode() {
        return Cie10Codigo.class.hashCode();
    }

    @Override
    public String toString() {
        return "Cie10Codigo{codigo='" + codigo + "'}";
    }
}
