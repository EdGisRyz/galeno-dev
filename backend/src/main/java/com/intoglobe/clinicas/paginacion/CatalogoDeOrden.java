package com.intoglobe.clinicas.paginacion;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.springframework.data.domain.Sort;

/**
 * Lista blanca de los campos por los que un listado se puede ordenar (H12, ADR-019).
 *
 * <p>Un {@code sort} del cliente nunca llega a la consulta como texto: se compara contra este
 * catálogo y solo entonces se convierte en un {@link Sort} de Spring Data. Un campo que no esté aquí
 * no se ignora en silencio —eso dejaría al cliente creyendo que ordenó— ni se pasa al repositorio
 * —eso sería una inyección de {@code ORDER BY}—: se rechaza con
 * {@link PeticionDePaginaInvalidaException}, que el traductor publica como {@code 400}.</p>
 *
 * <p><strong>Qué entra en el catálogo.</strong> Solo columnas de la propia entidad: ordenar por una
 * asociación perezosa obligaría a un {@code JOIN} por cada fila de la página, y ordenar por una
 * expresión arbitraria es una consulta que nadie ha medido. El conjunto por omisión es el que usa
 * hoy el listado (nombre ascendente) más los campos que la pantalla puede necesitar.</p>
 *
 * <p><strong>El desempate por {@code id} no es decorativo.</strong> Dos pacientes pueden llamarse
 * igual, y {@code ORDER BY nombre} no dice en qué orden salen los empates: entre dos páginas
 * consecutivas el motor podría devolver la misma fila dos veces y saltarse otra. Añadir el
 * identificador como último criterio hace el orden total y la paginación reproducible; es la única
 * diferencia de orden frente al listado anterior y solo se observa en filas con el mismo nombre.</p>
 */
public final class CatalogoDeOrden {

    /** Campo que cierra el orden para hacerlo total; tiene que ser ordenable. */
    public static final String CAMPO_DE_DESEMPATE = "id";

    /** Formato de un criterio: {@code campo} o {@code campo,asc|desc}. */
    public static final String MENSAJE_FORMA =
            "El parámetro 'sort' no admite más de dos partes: use 'campo' o 'campo,asc|desc', "
                    + "por ejemplo sort=nombre,desc";

    /** Mensaje del criterio vacío. */
    public static final String MENSAJE_CRITERIO_VACIO =
            "El parámetro 'sort' no admite un criterio vacío: use 'campo' o 'campo,asc|desc', "
                    + "por ejemplo sort=nombre,desc";

    /** Mensaje de la dirección que no es {@code asc} ni {@code desc}. */
    public static final String MENSAJE_DIRECCION_INVALIDA =
            "El parámetro 'sort' solo admite las direcciones 'asc' y 'desc' (por ejemplo, "
                    + "sort=nombre,desc)";

    private static final String SEPARADOR = ",";
    private static final String DIRECCION_ASCENDENTE = "asc";
    private static final String DIRECCION_DESCENDENTE = "desc";

    private final List<String> campos;
    private final Sort.Order porDefecto;

    private CatalogoDeOrden(List<String> campos, Sort.Order porDefecto) {
        this.campos = campos;
        this.porDefecto = porDefecto;
    }

    /**
     * Declara los campos ordenables de un listado.
     *
     * @param direccionPorDefecto dirección del orden por omisión
     * @param campoPorDefecto     campo del orden por omisión; tiene que estar en la lista
     * @param camposOrdenables    columnas de la entidad que se pueden usar en {@code sort}
     * @return el catálogo
     * @throws IllegalArgumentException si falta un campo, hay duplicados o el desempate no es
     *                                  ordenable; es un error de programación y detiene el arranque
     */
    public static CatalogoDeOrden de(Sort.Direction direccionPorDefecto, String campoPorDefecto,
            String... camposOrdenables) {
        Set<String> declarados = new LinkedHashSet<>();
        for (String campo : camposOrdenables) {
            if (campo == null || campo.isBlank() || campo.indexOf(',') >= 0) {
                throw new IllegalArgumentException(
                        "Un campo ordenable no puede estar vacío ni contener comas: " + campo);
            }
            if (!declarados.add(campo)) {
                throw new IllegalArgumentException("El campo ordenable '" + campo + "' está repetido");
            }
        }
        if (!declarados.contains(CAMPO_DE_DESEMPATE)) {
            throw new IllegalArgumentException(
                    "El catálogo de orden debe declarar '" + CAMPO_DE_DESEMPATE + "' como campo ordenable: "
                            + "es el desempate que hace reproducible la paginación");
        }
        if (!declarados.contains(campoPorDefecto)) {
            throw new IllegalArgumentException(
                    "El campo por omisión '" + campoPorDefecto + "' no está entre los ordenables");
        }
        return new CatalogoDeOrden(List.copyOf(declarados),
                new Sort.Order(direccionPorDefecto, campoPorDefecto));
    }

    /**
     * Campos ordenables, en el orden en que se declaran; es lo que publica el mensaje del {@code 400}.
     *
     * @return los campos permitidos
     */
    public List<String> camposOrdenables() {
        return campos;
    }

    /**
     * Traduce los criterios del cliente a un {@link Sort} validado.
     *
     * @param criterios valores crudos de {@code sort}, cada uno {@code campo} o {@code campo,asc|desc}
     * @return el orden a aplicar; nunca vacío
     * @throws PeticionDePaginaInvalidaException si un campo no está permitido o la dirección es inválida
     */
    public Sort orden(List<String> criterios) {
        List<Sort.Order> ordenes = new ArrayList<>();
        for (String criterio : criterios) {
            ordenes.add(interpretar(criterio));
        }
        if (ordenes.isEmpty()) {
            ordenes.add(porDefecto);
        }
        if (ordenes.stream().noneMatch(orden -> CAMPO_DE_DESEMPATE.equals(orden.getProperty()))) {
            ordenes.add(Sort.Order.asc(CAMPO_DE_DESEMPATE));
        }
        return Sort.by(ordenes);
    }

    private Sort.Order interpretar(String criterio) {
        String[] partes = criterio.split(SEPARADOR, -1);
        if (partes.length > 2) {
            throw new PeticionDePaginaInvalidaException(MENSAJE_FORMA);
        }
        String campo = partes[0].trim();
        if (campo.isEmpty()) {
            throw new PeticionDePaginaInvalidaException(MENSAJE_CRITERIO_VACIO);
        }
        if (!campos.contains(campo)) {
            throw new PeticionDePaginaInvalidaException("El parámetro 'sort' no admite el campo '" + campo
                    + "'. Los campos ordenables son: " + String.join(", ", campos));
        }
        return new Sort.Order(direccion(partes), campo);
    }

    private static Sort.Direction direccion(String[] partes) {
        if (partes.length == 1) {
            return Sort.Direction.ASC;
        }
        String direccion = partes[1].trim();
        if (DIRECCION_ASCENDENTE.equalsIgnoreCase(direccion)) {
            return Sort.Direction.ASC;
        }
        if (DIRECCION_DESCENDENTE.equalsIgnoreCase(direccion)) {
            return Sort.Direction.DESC;
        }
        throw new PeticionDePaginaInvalidaException(MENSAJE_DIRECCION_INVALIDA);
    }
}
