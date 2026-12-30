// Hooks TanStack Query de la receta estructurada (un medicamento por fila).
//
// La lista cuelga de la nota: la clave lleva el id de la nota y sin él no hay nada que pedir.
// Suspender/reactivar responden 204 sin cuerpo, así que la fila se marca a mano en la caché en vez
// de releer la lista completa — mismo patrón que `useActivarMedico`/`useDesactivarMedico`.
//
// `retry: false` en la lectura: un fallo se explica con un mensaje y un botón "Reintentar" explícito.

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { resumenDeErrorHttp } from '@/lib/apiError';
import type { Prescripcion, PrescripcionRequest } from './prescripcion.types';
import { prescripcionService } from './prescripcion.service';

/** Medicamentos de una nota. */
const prescripcionesDeLaNotaKey = (notaId: string | null) =>
  ['expediente', 'prescripciones', 'nota', notaId] as const;

/** Activos y suspendidos de una nota, ordenados por alta. Sin nota no hay nada que pedir. */
export function usePrescripcionesDeLaNota(notaId: string | null) {
  return useQuery({
    queryKey: prescripcionesDeLaNotaKey(notaId),
    queryFn: async (): Promise<Prescripcion[]> => {
      try {
        return await prescripcionService.listarPorNota(notaId as string);
      } catch (err) {
        console.error('Error al cargar la receta de la nota:', resumenDeErrorHttp(err));
        throw err;
      }
    },
    enabled: notaId !== null,
    retry: false,
  });
}

/** Alta de un medicamento. Solo se admite sobre la nota original todavía en borrador. */
export function useCrearPrescripcion(notaId: string | null) {
  const queryClient = useQueryClient();
  const queryKey = prescripcionesDeLaNotaKey(notaId);

  return useMutation({
    mutationFn: (payload: PrescripcionRequest) =>
      prescripcionService.crear(notaId as string, payload),
    onSuccess: (creada) => {
      queryClient.setQueryData<Prescripcion[]>(queryKey, (previas) =>
        previas ? [...previas, creada] : previas,
      );
    },
  });
}

/** Suspensión de un medicamento: idempotente, 204 sin cuerpo. Cualquier MEDICO de la organización
 *  puede suspender, sin restricción de autoría. */
export function useSuspenderPrescripcion(notaId: string | null) {
  const queryClient = useQueryClient();
  const queryKey = prescripcionesDeLaNotaKey(notaId);

  return useMutation({
    mutationFn: (id: string) => prescripcionService.suspender(id),
    onSuccess: (_sinCuerpo, id) => {
      queryClient.setQueryData<Prescripcion[]>(queryKey, (previas) =>
        previas ? previas.map((p) => (p.id === id ? { ...p, activo: false } : p)) : previas,
      );
    },
  });
}

/** Reactivación de un medicamento: idempotente, 204 sin cuerpo. */
export function useReactivarPrescripcion(notaId: string | null) {
  const queryClient = useQueryClient();
  const queryKey = prescripcionesDeLaNotaKey(notaId);

  return useMutation({
    mutationFn: (id: string) => prescripcionService.reactivar(id),
    onSuccess: (_sinCuerpo, id) => {
      queryClient.setQueryData<Prescripcion[]>(queryKey, (previas) =>
        previas ? previas.map((p) => (p.id === id ? { ...p, activo: true } : p)) : previas,
      );
    },
  });
}
