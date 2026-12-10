package com.intoglobe.clinicas.paginacion;

import java.util.List;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/**
 * Petición de página de un listado, ya validada: {@code ?page&size&sort} convertido en algo que un
 * servicio puede pasar a Spring Data (H12, ADR-019).
 *
 * <p><strong>Aditiva por construcción.</strong> Sin parámetros la petición está «sin paginar» y el
 * listado devuelve la colección completa, que es lo que el frontend consume hoy. La ventana solo
 * existe si el cliente la pide, y aun entonces el cuerpo de la respuesta sigue siendo un arreglo: lo
 * que cambia es cuántas filas trae y las cabeceras {@code X-Total-Count} y compañía
 * ({@link Pagina#cabeceras()}), no la forma del cuerpo.</p>
 *
 * <p><strong>Qué activa la ventana.</strong> {@code page} o {@code size} la activan; {@code sort}
 * por sí solo no, porque pedir un orden no es pedir un recorte: la colección completa sale ordenada.
 * Sin tamaño explícito se usa {@link PropiedadesDePaginacion#tamanoPorOmision()}, y sin página se
 * empieza en la primera. Un parámetro <em>presente y en blanco</em> no cae al valor por omisión: se
 * rechaza con {@link PeticionDePaginaInvalidaException}, igual que una propiedad en blanco aborta el
 * arranque (ADR-018).</p>
 *
 * <p><strong>El orden no es texto libre.</strong> Los criterios llegan tal cual y los valida el
 * {@link CatalogoDeOrden} del listado al construir el {@link Sort}: un campo fuera de la lista
 * blanca o una dirección que no sea {@code asc} ni {@code desc} se rechazan con {@code 400} y nunca
 * llegan a la consulta. Esta clase no decide qué se puede ordenar; cada listado declara su catálogo.</p>
 *
 * @param paginada si el cliente pidió una ventana
 * @param pagina   número de página, desde cero; {@code 0} cuando no hay ventana
 * @param tamano   filas por página; {@code 0} cuando no hay ventana
 * @param orden    criterios {@code campo} o {@code campo,asc|desc} en el orden pedido
 */
public record PeticionDePagina(boolean paginada, int pagina, int tamano, List<String> orden) {

    /** Nombre del parámetro del número de página. */
    public static final String PARAMETRO_PAGINA = "page";

    /** Nombre del parámetro del tamaño de página. */
    public static final String PARAMETRO_TAMANO = "size";

    /** Nombre del parámetro repetible del orden. */
    public static final String PARAMETRO_ORDEN = "sort";

    /** Mensaje del {@code page} inválido: cubre el no numérico, el negativo y el vacío. */
    public static final String MENSAJE_PAGINA_INVALIDA =
            "El parámetro '" + PARAMETRO_PAGINA + "' debe ser un número entero mayor o igual a 0";

    /**
     * Inicio del mensaje del {@code size} inválido; el máximo configurado se añade al final para que
     * el cliente sepa hasta dónde puede pedir sin consultar la documentación.
     */
    public static final String MENSAJE_TAMANO_INVALIDO =
            "El parámetro '" + PARAMETRO_TAMANO + "' debe ser un número entero entre 1 y ";

    public PeticionDePagina {
        orden = orden == null ? List.of() : List.copyOf(orden);
        if (!paginada) {
            pagina = 0;
            tamano = 0;
        }
    }
    /**
     * Petición sin parámetros: la que corresponde a un listado pedido tal como era antes de existir la
     * paginación.
     *
     * @return la petición que devuelve la colección completa en el orden del catálogo
     */
    public static PeticionDePagina sinParametros() {
        return new PeticionDePagina(false, 0, 0, List.of());
    }

    /**
     * Interpreta y valida los parámetros de la petición.
     *
     * @param page         valor crudo de {@code page}, o {@code null} si no viajó
     * @param size         valor crudo de {@code size}, o {@code null} si no viajó
     * @param sort         valores crudos de {@code sort}, uno por parámetro repetido; puede ser
     *                     {@code null} o vacío
     * @param propiedades  tamaños configurados
     * @return la petición validada
     * @throws PeticionDePaginaInvalidaException si un número no se puede leer o está fuera de rango
     */
    public static PeticionDePagina desde(String page, String size, List<String> sort,
            PropiedadesDePaginacion propiedades) {
        Integer pagina = page == null ? null : enteroNoNegativo(page);
        Integer tamano = size == null ? null : enteroEnRango(size, propiedades.tamanoMaximo());
        Integer tamanoEfectivo = tamano != null ? tamano
                : (pagina != null ? propiedades.tamanoPorOmision() : null);

        return new PeticionDePagina(pagina != null || tamano != null,
                pagina == null ? 0 : pagina,
                tamanoEfectivo == null ? 0 : tamanoEfectivo,
                sort);
    }

    /**
     * Indica si la petición no pide ni ventana ni orden: es el listado tal como era antes de
     * existir la paginación.
     *
     * @return {@code true} si hay que recorrer la consulta histórica sin tocar nada
     */
    public boolean sinPaginar() {
        return !paginada && orden.isEmpty();
    }

    /**
     * Construye el {@link Pageable} que consume el repositorio.
     *
     * <p>El desplazamiento y el {@code ORDER BY} los calcula Spring Data a partir de este objeto, así
     * que la ventana y el orden se resuelven en la consulta y no recortando una lista en memoria. Si
     * no hay ventana devuelve un {@link Pageable#unpaged(Sort)} con el orden resuelto: el listado
     * completo, ordenado según el catálogo.</p>
     *
     * @param catalogo campos ordenables del listado
     * @return el {@code Pageable} de la consulta
     * @throws PeticionDePaginaInvalidaException si algún criterio de orden no está permitido
     */
    public Pageable aPageable(CatalogoDeOrden catalogo) {
        Sort ordenResuelto = catalogo.orden(orden);
        return paginada ? PageRequest.of(pagina, tamano, ordenResuelto) : Pageable.unpaged(ordenResuelto);
    }

    private static int enteroNoNegativo(String valor) {
        int numero = entero(valor, MENSAJE_PAGINA_INVALIDA);
        if (numero < 0) {
            throw new PeticionDePaginaInvalidaException(MENSAJE_PAGINA_INVALIDA);
        }
        return numero;
    }

    private static int enteroEnRango(String valor, int maximo) {
        int numero = entero(valor, MENSAJE_TAMANO_INVALIDO + maximo);
        if (numero < 1 || numero > maximo) {
            throw new PeticionDePaginaInvalidaException(MENSAJE_TAMANO_INVALIDO + maximo);
        }
        return numero;
    }

    private static int entero(String valor, String mensaje) {
        try {
            return Integer.parseInt(valor.trim());
        } catch (NumberFormatException excepcion) {
            throw new PeticionDePaginaInvalidaException(mensaje, excepcion);
        }
    }
}
