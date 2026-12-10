package com.intoglobe.clinicas.security.cifrado;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/**
 * Cifra una API key al escribirla y la descifra al leerla (ADR-017).
 *
 * <p>Es el converter de las cuatro columnas de keys de {@code configuracion_tenant}. Se aplica con
 * {@code @Convert} en la entidad y no a mano en cada servicio, así que un servicio futuro lee y escribe
 * texto en claro y no puede olvidarse de cifrar. Uno solo, no cuatro, porque las cuatro columnas
 * tienen el mismo tipo y la misma regla. Nulo y vacío pasan tal cual.</p>
 *
 * <p>Hibernate instancia este converter fuera del contenedor de Spring, así que el cifrado se pide a
 * {@link LlaveMaestraDeCifrado}, que el arranque deja listo y que también falla cerrado sin llave.</p>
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
