package com.intoglobe.clinicas.mapper;

import com.intoglobe.clinicas.dto.request.PacienteRequest;
import com.intoglobe.clinicas.dto.response.PacienteResponse;
import com.intoglobe.clinicas.model.Organizacion;
import com.intoglobe.clinicas.model.Paciente;

/**
 * Mapeo manual entre la entidad {@link Paciente} y sus DTOs.
 *
 * <p>Clase utilitaria sin estado y sin librerías de mapeo: agrupa la traducción explícita para que el
 * service no conozca los detalles del modelo.</p>
 */
public final class PacienteMapper {

    private PacienteMapper() {
    }

    /**
     * La organización llega ya resuelta por el service: sin ella la clave foránea fallaría y el cliente
     * recibiría un 500 en lugar de un 404. El constructor de negocio de {@link Paciente} deja al paciente
     * activo y fija {@code createdAt}, ninguno de los dos parámetro porque el cliente no los fija; la CURP
     * se normaliza aquí también —es idempotente— para que la entidad reciba la forma canónica.
     *
     * @param organizacion organización dueña, ya resuelta por el service
     * @param request      datos de entrada validados
     * @return entidad transitoria activa con los campos editables asignados
     */
    public static Paciente aEntidad(Organizacion organizacion, PacienteRequest request) {
        var paciente = new Paciente(organizacion, request.nombre(), request.telefono(),
                request.fechaNacimiento(), request.sexo(), request.email(), request.notas());
        aplicarFicha(paciente, request);
        return paciente;
    }

    /**
     * De la organización se lee únicamente su identificador: Hibernate lo resuelve desde el proxy sin
     * consultar la base, mientras que cualquier otro getter dispararía la carga perezosa y podría fallar
     * fuera de la transacción. Por eso la respuesta es plana.
     *
     * @param paciente entidad de origen
     * @return DTO de respuesta con los dieciséis campos del registro
     */
    public static PacienteResponse aResponse(Paciente paciente) {
        return new PacienteResponse(
                paciente.getId(),
                paciente.getOrganizacion().getId(),
                paciente.getNombre(),
                paciente.getTelefono(),
                paciente.getFechaNacimiento(),
                paciente.getSexo(),
                paciente.getEmail(),
                paciente.getNotas(),
                paciente.getCurp(),
                paciente.getOcupacion(),
                paciente.getDomicilio(),
                paciente.getNombreResponsable(),
                paciente.getTelefonoResponsable(),
                paciente.getParentesco(),
                paciente.isActivo(),
                paciente.getCreatedAt());
    }

    /**
     * Delega en {@code actualizarDatos} y en {@code registrarFicha} del modelo y nunca toca {@code id},
     * {@code activo}, {@code createdAt} ni {@code organizacion}: un {@code null} en los opcionales borra el
     * valor anterior, un paciente inactivo no se reactiva y la fecha de alta no se reescribe.
     *
     * @param paciente entidad a modificar
     * @param request  datos de entrada validados
     */
    public static void actualizarEntidad(Paciente paciente, PacienteRequest request) {
        paciente.actualizarDatos(request.nombre(), request.telefono(), request.fechaNacimiento(),
                request.sexo(), request.email(), request.notas());
        aplicarFicha(paciente, request);
    }

    /**
     * Es el único punto donde el alta y la actualización traducen la ficha, para que la lista de campos no
     * se duplique ni pueda divergir.
     *
     * @param paciente entidad a modificar
     * @param request  datos de entrada validados
     */
    private static void aplicarFicha(Paciente paciente, PacienteRequest request) {
        paciente.registrarFicha(Paciente.normalizarCurp(request.curp()), request.ocupacion(),
                request.domicilio(), request.nombreResponsable(), request.telefonoResponsable(),
                request.parentesco());
    }
}
