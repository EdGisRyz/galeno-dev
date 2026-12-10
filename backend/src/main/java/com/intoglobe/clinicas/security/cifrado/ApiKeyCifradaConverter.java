package com.intoglobe.clinicas.security.cifrado;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/**
 * Cifra una API key al escribirla y la descifra al leerla (H4, ADR-017).
 *
 * <p>Es el converter que llevan las cuatro columnas de keys de {@code configuracion_tenant}. Se
 * aplica una vez por columna con {@code @Convert} en la entidad, en vez de convertir la entidad
 * entera a mano en cada servicio: así el cifrado es una propiedad del mapeo y no una regla que cada
 * nueva escritura tenga que recordar. Un servicio que en el futuro administre estas keys lee y
 * escribe texto en claro y no puede olvidarse de cifrar, porque no es él quien cifra.</p>
 *
 * <p>Se registra un converter reutilizable —uno, no cuatro— porque las cuatro columnas tienen el
 * mismo tipo y la misma regla; la alternativa, cuatro converters, sería cuatro copias del mismo
 * código. Un valor nulo o vacío pasa tal cual en los dos sentidos: {@code configuracion_tenant}
 * admite filas sin keys y no hay nada que cifrar en una cadena vacía.</p>
 *
 * <p>Hibernate instancia este converter fuera del contenedor de Spring, así que el cifrado se pide a
 * {@link LlaveMaestraDeCifrado}, que el arranque deja listo y que también falla cerrado si no hay
 * llave.</p>
 */
@Converter
public class ApiKeyCifradaConverter implements AttributeConverter<String, String> {

    /**
     * Cifra el valor antes de escribirlo.
     *
     * @param atributo valor en claro que vive en la entidad
     * @return el valor cifrado {@code v1:<base64>}, o el mismo valor si es nulo o vacío
     */
    @Override
    public String convertToDatabaseColumn(String atributo) {
        return LlaveMaestraDeCifrado.actual().cifrar(atributo);
    }

    /**
     * Descifra el valor leído de la base.
     *
     * @param columna valor cifrado {@code v1:<base64>}
     * @return el valor en claro, o el mismo valor si es nulo o vacío
     * @throws IllegalStateException si el dato no está cifrado con un formato conocido
     */
    @Override
    public String convertToEntityAttribute(String columna) {
        return LlaveMaestraDeCifrado.actual().descifrar(columna);
    }
}
