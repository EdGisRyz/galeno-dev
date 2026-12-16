package com.intoglobe.clinicas.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.intoglobe.clinicas.model.Cie10Codigo;

/**
 * Acceso de solo lectura al catálogo {@link Cie10Codigo}: no hay organización que filtrar, el catálogo
 * es el mismo para todas.
 */
public interface Cie10CodigoRepository extends JpaRepository<Cie10Codigo, String> {

    /**
     * Busca por coincidencia parcial en el código o en la descripción, sin distinguir mayúsculas; es el
     * autocompletado del diagnóstico. El término ya llega con los comodines de {@code LIKE} puestos por
     * el llamador, para no acoplar el repositorio al carácter de escape.
     *
     * @param termino fragmento a buscar, con los comodines {@code %} ya incluidos
     * @return los códigos cuyo código o descripción contienen el término, ordenados por código
     */
    @Query("SELECT c FROM Cie10Codigo c WHERE LOWER(c.codigo) LIKE LOWER(:termino) "
            + "OR LOWER(c.descripcion) LIKE LOWER(:termino) ORDER BY c.codigo")
    List<Cie10Codigo> buscarPorTermino(@Param("termino") String termino);
}
