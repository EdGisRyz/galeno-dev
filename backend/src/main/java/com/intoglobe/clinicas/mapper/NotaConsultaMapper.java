package com.intoglobe.clinicas.mapper;

import com.intoglobe.clinicas.dto.request.CorreccionNotaRequest;
import com.intoglobe.clinicas.dto.request.NotaConsultaRequest;
import com.intoglobe.clinicas.dto.response.NotaConsultaResponse;
import com.intoglobe.clinicas.model.Cie10Codigo;
import com.intoglobe.clinicas.model.Cita;
import com.intoglobe.clinicas.model.NotaConsulta;
import com.intoglobe.clinicas.model.Usuario;

/**
 * Mapeo manual entre {@link NotaConsulta} y sus DTOs: el contrato HTTP nunca ve la entidad ni sus
 * asociaciones perezosas. Sin estado, y por eso la clase no se instancia.
 */
public final class NotaConsultaMapper {

    private NotaConsultaMapper() {
    }

    /**
     * La cita, la cuenta y el código CIE-10 llegan ya resueltos por el servicio: el autor sale del token,
     * la cita del path y el código, si viene, de una búsqueda en el catálogo; el constructor de negocio
     * deja la nota en borrador, sin corrección y sin cierre.
     */
    public static NotaConsulta aEntidad(Cita cita, Usuario autor, Cie10Codigo diagnosticoCie10,
            NotaConsultaRequest request) {
        return new NotaConsulta(cita, autor, request.contenido(),
                request.tallaCm(), request.pesoKg(), request.temperaturaC(),
                request.taSistolica(), request.taDiastolica(),
                request.frecuenciaCardiaca(), request.frecuenciaRespiratoria(),
                diagnosticoCie10, request.diagnosticoTexto(), request.tratamiento());
    }

    /** Sin cita a propósito: la corrección nace con {@code cita_id} nulo y la deriva de su original. */
    public static NotaConsulta aCorreccion(Usuario autor, NotaConsulta original,
            CorreccionNotaRequest request) {
        return original.corregir(autor, request.contenido());
    }

    /** El contenido y los datos clínicos juntos: el borrador conserva cita, autor, corrección y cierre. */
    public static void actualizarDatosClinicos(NotaConsulta nota, Cie10Codigo diagnosticoCie10,
            NotaConsultaRequest request) {
        nota.actualizarDatosClinicos(request.contenido(),
                request.tallaCm(), request.pesoKg(), request.temperaturaC(),
                request.taSistolica(), request.taDiastolica(),
                request.frecuenciaCardiaca(), request.frecuenciaRespiratoria(),
                diagnosticoCie10, request.diagnosticoTexto(), request.tratamiento());
    }

    /**
     * De {@code cita} se lee únicamente el identificador: el proxy lo resuelve sin consultar y otro getter
     * dispararía la carga perezosa. La cita de una corrección se lee de su original, porque la fila no la
     * lleva. El código CIE-10 sí necesita su descripción además del identificador, y por eso se lee su
     * getter: es un catálogo pequeño y de solo lectura, no un dato propio del paciente que deba evitarse por
     * volumen. {@code autor} también se lee más allá del identificador —su nombre, para que el cliente no
     * necesite un directorio propio para mostrarlo—, por eso los finders de {@code NotaConsultaRepository}
     * traen {@code autor} con {@code JOIN FETCH}: sin él, cada nota dispararía su propia consulta.
     */
    public static NotaConsultaResponse aResponse(NotaConsulta nota) {
        var cita = nota.getCita() != null ? nota.getCita() : nota.getCorreccionDe().getCita();
        var diagnosticoCie10 = nota.getDiagnosticoCie10();
        return new NotaConsultaResponse(
                nota.getId(),
                cita.getId(),
                cita.getPaciente().getId(),
                cita.getMedico().getId(),
                nota.getAutor().getId(),
                nombreVisible(nota.getAutor()),
                nota.getContenido(),
                nota.getTallaCm(),
                nota.getPesoKg(),
                nota.getTemperaturaC(),
                nota.getTaSistolica(),
                nota.getTaDiastolica(),
                nota.getFrecuenciaCardiaca(),
                nota.getFrecuenciaRespiratoria(),
                diagnosticoCie10 == null ? null : diagnosticoCie10.getCodigo(),
                diagnosticoCie10 == null ? null : diagnosticoCie10.getDescripcion(),
                nota.getDiagnosticoTexto(),
                nota.getTratamiento(),
                nota.getCerradaEn(),
                nota.getCorreccionDe() == null ? null : nota.getCorreccionDe().getId(),
                nota.getCreatedAt());
    }

    /**
     * Quien firma una nota es siempre un {@code MEDICO} (es el único rol que registra atención), y su
     * nombre profesional vive en {@code medico}, no en {@code usuario.nombre}: ese campo es el de la
     * cuenta y varias nacen sin llenarlo (nulable desde la V10), mientras que el directorio de médicos
     * sí lo exige. Por eso se prefiere el nombre del médico vinculado; si la cuenta no tiene uno —no
     * debería ocurrir para un autor de nota, pero el campo es opcional en el modelo—, se cae al nombre
     * de la cuenta y, en último caso, a su correo, que es el único dato que la cuenta garantiza siempre.
     */
    private static String nombreVisible(Usuario autor) {
        if (autor.getMedico() != null) {
            return autor.getMedico().getNombre();
        }
        var nombre = autor.getNombre();
        return nombre != null && !nombre.isBlank() ? nombre : autor.getEmail();
    }
}
