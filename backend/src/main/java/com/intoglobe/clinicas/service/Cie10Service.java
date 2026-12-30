package com.intoglobe.clinicas.service;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.intoglobe.clinicas.dto.response.Cie10Response;
import com.intoglobe.clinicas.repository.Cie10CodigoRepository;

/**
 * Búsqueda de solo lectura en el catálogo CIE-10. No hay organización que acotar ni reglas de
 * propiedad: es un catálogo de referencia, no un dato clínico del paciente.
 */
@Service
public class Cie10Service {

    private final Cie10CodigoRepository cie10CodigoRepository;

    public Cie10Service(Cie10CodigoRepository cie10CodigoRepository) {
        this.cie10CodigoRepository = cie10CodigoRepository;
    }

    /** Envuelve el término en los comodines de {@code LIKE}: el cliente no conoce ese detalle del motor. */
    @Transactional(readOnly = true)
    public List<Cie10Response> buscar(String termino) {
        return cie10CodigoRepository.buscarPorTermino("%" + termino + "%").stream()
                .map(codigo -> new Cie10Response(codigo.getCodigo(), codigo.getDescripcion()))
                .toList();
    }
}
