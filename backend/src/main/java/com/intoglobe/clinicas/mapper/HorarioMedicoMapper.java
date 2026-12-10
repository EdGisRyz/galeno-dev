package com.intoglobe.clinicas.mapper;

import com.intoglobe.clinicas.dto.request.HorarioMedicoRequest;
import com.intoglobe.clinicas.dto.response.HorarioMedicoResponse;
import com.intoglobe.clinicas.model.Consultorio;
import com.intoglobe.clinicas.model.HorarioMedico;
import com.intoglobe.clinicas.model.Medico;

/**
 * Mapeo manual entre la entidad {@link HorarioMedico} y sus DTOs.
 *
 * <p>Sin librería de mapeo: la traducción es explícita para que el service no conozca los detalles del
 * modelo.</p>
 */
public final class HorarioMedicoMapper {

    private HorarioMedicoMapper() {
    }

    /**
     * Construye una entidad nueva a partir del médico, el consultorio y el request.
     *
     * <p>El médico no viaja en el cuerpo —llega por el path— y llega ya resuelto, igual que el
     * consultorio: sin ellos la clave foránea fallaría y el cliente recibiría un 500 en lugar de un 404,
     * y el service ya aplicó la regla del consultorio principal y comprobó que esté asignado al médico.
     * Las asociaciones y los cuatro campos editables los fija el constructor de negocio.</p>
     *
     * <p>Este mapeo no valida reglas de negocio: el rango horario, la duración permitida y el
     * solapamiento los comprueba el service <em>antes</em> de llamar aquí, y su orden forma parte del
     * contrato.</p>
     *
     * @param medico      médico dueño de la agenda, ya resuelto por el service
     * @param consultorio consultorio donde se dicta el bloque, ya resuelto y asignado
     * @param request     datos de entrada validados
     * @return entidad transitoria con las asociaciones y los campos editables asignados
     */
    public static HorarioMedico aEntidad(Medico medico, Consultorio consultorio,
            HorarioMedicoRequest request) {
        return new HorarioMedico(medico, consultorio, request.diaSemana(), request.horaInicio(),
                request.horaFin(), request.duracionConsulta());
    }

    /**
     * Construye la representación de salida de una entidad.
     *
     * <p>De la asociación {@code medico} se lee únicamente su identificador: Hibernate lo resuelve desde
     * el proxy sin consultar la base, mientras que cualquier otro getter ({@code getNombre()},
     * {@code toString()}, etc.) dispararía la carga perezosa y podría fallar fuera de la transacción. Del
     * consultorio se leen el identificador y el nombre dentro de la transacción del service: es el único
     * dato del consultorio que la respuesta necesita y evita una petición extra al catálogo. El response
     * no lleva {@code createdAt} —la columna existe desde la V5, pero la entidad no la mapea— ni
     * {@code activo}, que la tabla no tiene.</p>
     *
     * @param horario entidad de origen
     * @return DTO de respuesta con todos los campos del registro
     */
    public static HorarioMedicoResponse aResponse(HorarioMedico horario) {
        return new HorarioMedicoResponse(
                horario.getId(),
                horario.getMedico().getId(),
                horario.getConsultorio().getId(),
                horario.getConsultorio().getNombre(),
                horario.getDiaSemana(),
                horario.getHoraInicio(),
                horario.getHoraFin(),
                horario.getDuracionConsulta());
    }

    /**
     * Aplica los campos editables del request sobre una entidad existente.
     *
     * <p>Delega en {@code actualizarDatos} del modelo, que solo modifica día, hora de inicio, hora de fin
     * y duración: nunca {@code id} ni {@code medico}. Mover un horario a otro médico dejaría la agenda del
     * primero sin ese bloque sin avisar, y ese cambio de dueño no forma parte del contrato del
     * {@code PUT}. El consultorio sí puede cambiar, pero solo al que el service resolvió y comprobó.</p>
     *
     * @param horario     entidad a modificar
     * @param consultorio consultorio resultante: el pedido, o el actual si el cuerpo no lo trae
     * @param request     datos de entrada validados
     */
    public static void actualizarEntidad(HorarioMedico horario, Consultorio consultorio,
            HorarioMedicoRequest request) {
        horario.actualizarDatos(request.diaSemana(), request.horaInicio(), request.horaFin(),
                request.duracionConsulta());
        horario.cambiarConsultorio(consultorio);
    }
}
