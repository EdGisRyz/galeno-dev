package com.intoglobe.clinicas.paginacion;

import java.util.List;

import org.springframework.data.domain.Page;
import org.springframework.http.HttpHeaders;

/**
 * Resultado de un listado paginado: la ventana de contenido, el total del filtro y su posición
 * (ADR-019).
 *
 * <p><strong>Por qué el cuerpo no es esto.</strong> El contrato que consume el frontend es un
 * arreglo; envolverlo en un objeto {@code {content, total, ...}} habría roto ese contrato sin
 * necesidad. Por eso este tipo no se serializa: el controlador publica {@link #contenido()} como
 * cuerpo, exactamente igual que antes, y el resto de los datos viaja en las cabeceras de
 * {@link #cabeceras()}. Un cliente actual no cambia; uno nuevo puede paginar sin cambiar el cuerpo.</p>
 *
 * @param contenido filas de la respuesta, ya mapeadas a su representación de salida
 * @param total     registros que cumplen el filtro, no los de la página
 * @param paginada  si el cliente pidió una ventana
 * @param pagina    número de página servido, desde cero
 * @param tamano    filas por página servidas; la colección completa cuando no hay ventana
 * @param <T>       tipo de las filas
 */
public record Pagina<T>(List<T> contenido, long total, boolean paginada, int pagina, int tamano) {

    /** Cabecera con el total de registros del filtro. Estándar de facto de los listados paginados. */
    public static final String CABECERA_TOTAL = "X-Total-Count";

    /** Cabecera con el número de página servido, desde cero. */
    public static final String CABECERA_PAGINA = "X-Page";

    /** Cabecera con las filas por página servidas. */
    public static final String CABECERA_TAMANO = "X-Page-Size";

    /** Cabecera con el número de páginas que caben en el total con este tamaño. */
    public static final String CABECERA_TOTAL_DE_PAGINAS = "X-Page-Count";

    public Pagina {
        contenido = contenido == null ? List.of() : List.copyOf(contenido);
        if (total < contenido.size()) {
            throw new IllegalArgumentException(
                    "El total (" + total + ") no puede ser menor que el contenido (" + contenido.size() + ")");
        }
    }

    /**
     * Resultado de un listado sin ventana: la colección completa, que es una sola página.
     *
     * @param contenido filas completas del listado
     * @param <T>       tipo de las filas
     * @return la página completa
     */
    public static <T> Pagina<T> completa(List<T> contenido) {
        List<T> filas = contenido == null ? List.of() : contenido;
        return new Pagina<>(filas, filas.size(), false, 0, filas.size());
    }

    /**
     * Resultado de una consulta paginada del repositorio.
     *
     * <p>El total sale del {@code count} que Spring Data ejecuta junto con la ventana: es el del
     * filtro, no el de las filas devueltas. Con {@code Pageable.unpaged} —el caso de un orden pedido
     * sin ventana— la página resultante no es paginada y el tamaño es el de la colección.</p>
     *
     * @param origen    página devuelta por el repositorio, de la que se toma el total y la posición
     * @param contenido filas ya mapeadas a su representación de salida
     * @param <T>       tipo de las filas
     * @return la página con su contenido mapeado
     */
    public static <T> Pagina<T> desde(Page<?> origen, List<T> contenido) {
        return new Pagina<>(contenido, origen.getTotalElements(),
                origen.getPageable().isPaged(), origen.getNumber(), origen.getSize());
    }

    /**
     * Número de páginas que caben en el total con el tamaño servido.
     *
     * @return el número de páginas, o {@code 0} si no hay contenido
     */
    public int totalDePaginas() {
        if (tamano <= 0) {
            return 0;
        }
        return (int) ((total + tamano - 1) / tamano);
    }

    /**
     * Cabeceras que describen la ventana servida.
     *
     * <p>Viajan en todas las respuestas del listado, también cuando no se pidió ventana: un cliente
     * que no cambia el cuerpo de su petición igual puede saber cuántos registros hay y, a partir de
     * ahí, decidir si pagina. Describen el filtro y la ventana, no la fila: no añaden ningún campo del
     * expediente y, con ventana, el total es del filtro y no de lo que se expuso.</p>
     *
     * @return las cabeceras de paginación
     */
    public HttpHeaders cabeceras() {
        HttpHeaders cabeceras = new HttpHeaders();
        cabeceras.set(CABECERA_TOTAL, Long.toString(total));
        cabeceras.set(CABECERA_PAGINA, Integer.toString(pagina));
        cabeceras.set(CABECERA_TAMANO, Integer.toString(tamano));
        cabeceras.set(CABECERA_TOTAL_DE_PAGINAS, Integer.toString(totalDePaginas()));
        return cabeceras;
    }
}
