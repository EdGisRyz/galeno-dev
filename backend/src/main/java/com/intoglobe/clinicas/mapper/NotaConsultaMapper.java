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
     * De cada asociación se lee únicamente su identificador: el proxy lo resuelve sin consultar y otro
     * getter dispararía la carga perezosa. La cita de una corrección se lee de su original, porque la fila
     * no la lleva. El código CIE-10 sí necesita su descripción además del identificador, y por eso se lee
     * su getter: a diferencia de {@code cita}/{@code autor}, es un catálogo pequeño y de solo lectura, no
     * un dato propio del paciente que deba evitarse por volumen.
     */
    public static NotaConsultaResponse aResponse(NotaConsulta nota) {
        var cita = nota.getCita() != null ? nota.getCita() : nota.getCorreccionDe().getCita();
        var diagnosticoCie10 = nota.getDiagnosticoCie10();
        return new NotaConsultaResponse(
                nota.getId(),
                cita.getId(),
                cita.getPaciente().getId(),
                nota.getAutor().getId(),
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
}
