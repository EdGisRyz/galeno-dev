// Hooks TanStack Query de los antecedentes del paciente (historia clínica).
//
// Es un único recurso por paciente, no una lista: la clave lleva el id del paciente y no hay nada
// que invalidar aparte de ella misma. El `PUT` devuelve la fila completa, así que la mutación
// parchea la caché a mano con la respuesta en vez de invalidar y volver a pedir.
//
// `retry: false` en la lectura: un fallo se explica con un mensaje y un botón "Reintentar" explícito.

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { resumenDeErrorHttp } from '@/lib/apiError';
import type { HistoriaClinica, HistoriaClinicaRequest } from './historiaClinica.types';
import { historiaClinicaService } from './historiaClinica.service';

/** Historia clínica de un paciente. */
const historiaClinicaKey = (pacienteId: string | null) =>
  ['expediente', 'historia-clinica', pacienteId] as const;

/** Los antecedentes del paciente. Existen desde el alta del paciente, con los tres campos en
 *  `null` hasta la primera edición. */
export function useHistoriaClinica(pacienteId: string | null) {
  return useQuery({
    queryKey: historiaClinicaKey(pacienteId),
    queryFn: async (): Promise<HistoriaClinica> => {
      try {
        return await historiaClinicaService.buscarPorPaciente(pacienteId as string);
      } catch (err) {
        console.error('Error al cargar la historia clínica:', resumenDeErrorHttp(err));
        throw err;
      }
    },
    enabled: pacienteId !== null,
    retry: false,
  });
}

/** Edición de los antecedentes. Crea la fila en la primera edición y la reescribe en las
 *  siguientes; cualquier MEDICO de la organización puede editarla, sin restricción de autoría. */
export function useActualizarHistoriaClinica(pacienteId: string | null) {
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: (payload: HistoriaClinicaRequest) =>
      historiaClinicaService.actualizar(pacienteId as string, payload),
    onSuccess: (actualizada) => {
      queryClient.setQueryData<HistoriaClinica>(historiaClinicaKey(pacienteId), actualizada);
    },
  });
}
