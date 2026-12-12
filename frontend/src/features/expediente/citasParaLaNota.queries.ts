// Citas atendidas del paciente: el ancla de la nota.
//
// `POST /citas/{citaId}/notas` cuelga de la cita, no del paciente, así que la pantalla necesita
// saber de qué atención escribe. No hay una ruta «citas de un paciente»: se lee la agenda del
// médico de la sesión —la única que un MEDICO puede consultar— y se filtran las citas que ya se
// atendieron para ese paciente. Solo hace falta cuando la sesión va a escribir, porque solo MEDICO
// escribe notas.

import { useMemo } from 'react';
import { useAgendaDelMedico } from '@/features/citas/citas.queries';
import type { Cita } from '@/features/citas/citas.types';
import { rangoDeLaAtencion } from './rangosDeFecha';

export interface CitasAtendidas {
  citas: Cita[];
  isLoading: boolean;
  /** Rechazo de la lectura de la agenda, si lo hubo: sin ella no se puede escribir. */
  error: unknown;
  hayError: boolean;
}

/**
 * Citas ya atendidas del paciente en la agenda del médico de la sesión.
 *
 * Se descartan las que no están en `ATENDIDA` porque el backend rechaza la nota de una cita que no
 * se atendió (409): ofrecerlas sería ofrecer un error conocido.
 */
export function useCitasAtendidasDelPaciente(
  medicoId: string | null,
  pacienteId: string | null,
): CitasAtendidas {
  // El rango se fija por montaje: si cambiara en cada render, la clave de la agenda sería nueva
  // cada vez y la consulta entraría en un bucle de peticiones.
  const rango = useMemo(() => rangoDeLaAtencion(), []);
  const agenda = useAgendaDelMedico(medicoId, rango.desde, rango.hasta);

  const citas = useMemo(
    () =>
      (agenda.data ?? []).filter(
        (cita) => cita.estado === 'ATENDIDA' && cita.pacienteId === pacienteId,
      ),
    [agenda.data, pacienteId],
  );

  return {
    citas,
    isLoading: agenda.isLoading,
    error: agenda.error,
    hayError: agenda.isError,
  };
}
