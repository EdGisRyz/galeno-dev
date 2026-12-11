package com.intoglobe.clinicas.mapper;

import com.intoglobe.clinicas.dto.request.ActualizacionDeNotaRequest;
import com.intoglobe.clinicas.dto.request.CorreccionDeNotaRequest;
import com.intoglobe.clinicas.dto.request.NotaConsultaRequest;
import com.intoglobe.clinicas.dto.response.NotaConsultaResponse;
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
     * La cita y la cuenta llegan ya resueltas por el servicio: el autor sale del token y la cita del path, y
     * el constructor de negocio deja la nota en borrador, sin corrección y sin cierre.
     */
    public static NotaConsulta aEntidad(Cita cita, Usuario autor, NotaConsultaRequest request) {
        return new NotaConsulta(cita, autor, request.contenido());
    }

    /** Sin cita a propósito: la corrección nace con {@code cita_id} nulo y la deriva de su original. */
    public static NotaConsulta aCorreccion(Usuario autor, NotaConsulta original,
            CorreccionDeNotaRequest request) {
        return new NotaConsulta(autor, request.contenido(), original);
    }

    /** Solo el contenido: el borrador conserva cita, autor, corrección y cierre. */
    public static void actualizarContenido(NotaConsulta nota, ActualizacionDeNotaRequest request) {
        nota.editar(request.contenido());
    }

    /**
     * De cada asociación se lee únicamente su identificador: el proxy lo resuelve sin consultar y otro
     * getter dispararía la carga perezosa. La cita de una corrección se lee de su original, porque la fila
     * no la lleva.
     */
    public static NotaConsultaResponse aResponse(NotaConsulta nota) {
        var cita = nota.getCita() != null ? nota.getCita() : nota.getCorreccionDe().getCita();
        return new NotaConsultaResponse(
                nota.getId(),
                cita.getId(),
                cita.getPaciente().getId(),
                nota.getAutor().getId(),
                nota.getContenido(),
                nota.getCerradaEn(),
                nota.getCorreccionDe() == null ? null : nota.getCorreccionDe().getId(),
                nota.getCreatedAt());
    }
}
