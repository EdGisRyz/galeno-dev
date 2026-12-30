package com.intoglobe.clinicas.mapper;

import com.intoglobe.clinicas.dto.request.PrescripcionRequest;
import com.intoglobe.clinicas.dto.response.PrescripcionResponse;
import com.intoglobe.clinicas.model.NotaConsulta;
import com.intoglobe.clinicas.model.Prescripcion;

/**
 * Mapeo manual entre {@link Prescripcion} y sus DTOs: el contrato HTTP nunca ve la entidad ni su
 * asociación perezosa a la nota. Sin estado, y por eso la clase no se instancia.
 */
public final class PrescripcionMapper {

    private PrescripcionMapper() {
    }

    /** La nota llega ya resuelta por el servicio: el constructor de negocio nace activa. */
    public static Prescripcion aEntidad(NotaConsulta notaConsulta, PrescripcionRequest request) {
        return new Prescripcion(notaConsulta, request.medicamento(), request.nombreComercial(),
                request.dosis(), request.viaAdministracion(), request.frecuencia(),
                request.duracion(), request.instrucciones());
    }

    /** Solo se lee el identificador de la nota: leer otro de sus campos forzaría su carga perezosa. */
    public static PrescripcionResponse aResponse(Prescripcion prescripcion) {
        return new PrescripcionResponse(
                prescripcion.getId(),
                prescripcion.getNotaConsulta().getId(),
                prescripcion.getMedicamento(),
                prescripcion.getNombreComercial(),
                prescripcion.getDosis(),
                prescripcion.getViaAdministracion(),
                prescripcion.getFrecuencia(),
                prescripcion.getDuracion(),
                prescripcion.getInstrucciones(),
                prescripcion.isActivo(),
                prescripcion.getCreatedAt());
    }
}
