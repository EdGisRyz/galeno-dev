// Hooks TanStack Query del dominio Expediente.
//
// Molde de `citas.queries.ts` y `medicos.queries.ts`. Las tres lecturas son por id —la nota, las
// notas de una cita y las de un paciente en un rango semiabierto con `desde`/`hasta` obligatorios—,
// así que el id forma parte de la clave y sin él la consulta no se dispara: pedir con un id vacío
// solo produce un 400.
//
// `retry: false` en las lecturas: un fallo se explica con un mensaje y un botón "Reintentar"
// explícito, nunca con reintentos automáticos silenciosos.
//
// Mutaciones: la nota afectada se reemplaza con la respuesta del backend, pero las dos listas se
// invalidan en vez de parchearse a mano. Una corrección, un cierre o un alta cambian el conjunto
// —una fila nueva, un `cerradaEn` que pasa de nulo a fecha—, y quien ordena las notas por fecha es
// el servidor, no el cliente.

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import type { QueryClient } from '@tanstack/react-query';
import { resumenDeErrorHttp } from '@/lib/apiError';
import type {
  CorreccionNotaRequest,
  NotaConsulta,
  NotaConsultaRequest,
} from './expediente.types';
import { expedienteService } from './expediente.service';

/** Prefijo de todo el expediente: sirve para refrescarlo de una vez desde la pantalla. */
export const CLAVE_DE_NOTAS = ['expediente', 'notas'] as const;

/** Notas de una cita. */
const notasDeLaCitaKey = (citaId: string | null) => [...CLAVE_DE_NOTAS, 'cita', citaId] as const;

/** Notas de un paciente en [desde, hasta): los dos extremos forman parte de la clave. */
const notasDelPacienteKey = (pacienteId: string | null, desde: string | null, hasta: string | null) =>
  [...CLAVE_DE_NOTAS, 'paciente', pacienteId, desde, hasta] as const;

/** Prefijo de las notas de un paciente: invalida todos sus tramos de una vez. */
const notasDelPacientePrefijo = (pacienteId: string) =>
  [...CLAVE_DE_NOTAS, 'paciente', pacienteId] as const;

/** Una nota por id. */
const notaKey = (id: string | null) => [...CLAVE_DE_NOTAS, 'detalle', id] as const;

/** La nota cambió en el servidor: su detalle y las dos listas que la contienen dejan de ser válidos. */
function invalidarNotaYListas(queryClient: QueryClient, nota: NotaConsulta): void {
  queryClient.setQueryData<NotaConsulta>(notaKey(nota.id), nota);
  void queryClient.invalidateQueries({ queryKey: notasDeLaCitaKey(nota.citaId) });
  void queryClient.invalidateQueries({ queryKey: notasDelPacientePrefijo(nota.pacienteId) });
}

/** Las notas de una cita. Sin cita no hay nada que pedir. */
export function useNotasDeLaCita(citaId: string | null) {
  return useQuery({
    queryKey: notasDeLaCitaKey(citaId),
    queryFn: async (): Promise<NotaConsulta[]> => {
      try {
        return await expedienteService.listarPorCita(citaId as string);
      } catch (err) {
        console.error('Error al cargar las notas de la cita:', resumenDeErrorHttp(err));
        throw err;
      }
    },
    enabled: citaId !== null,
    retry: false,
  });
}

/** Las notas de un paciente en [desde, hasta). */
export function useNotasDelPaciente(
  pacienteId: string | null,
  desde: string | null,
  hasta: string | null,
) {
  return useQuery({
    queryKey: notasDelPacienteKey(pacienteId, desde, hasta),
    queryFn: async (): Promise<NotaConsulta[]> => {
      try {
        return await expedienteService.listarPorPaciente(
          pacienteId as string,
          desde as string,
          hasta as string,
        );
      } catch (err) {
        console.error('Error al cargar las notas del paciente:', resumenDeErrorHttp(err));
        throw err;
      }
    },
    enabled: pacienteId !== null && desde !== null && hasta !== null,
    retry: false,
  });
}

/** Una nota por id. */
export function useNota(id: string | null) {
  return useQuery({
    queryKey: notaKey(id),
    queryFn: async (): Promise<NotaConsulta> => {
      try {
        return await expedienteService.buscarPorId(id as string);
      } catch (err) {
        console.error('Error al cargar la nota:', resumenDeErrorHttp(err));
        throw err;
      }
    },
    enabled: id !== null,
    retry: false,
  });
}

/** Alta de nota dentro de una cita. La nota nace en borrador: el cierre es otra operación. */
export function useCrearNota(citaId: string | null) {
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: (payload: NotaConsultaRequest) =>
      expedienteService.crearNota(citaId as string, payload),
    onSuccess: (creada) => {
      invalidarNotaYListas(queryClient, creada);
    },
  });
}

/** Edición del texto de un borrador. Una nota cerrada no se edita: se corrige. */
export function useActualizarNota() {
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: ({ id, payload }: { id: string; payload: NotaConsultaRequest }) =>
      expedienteService.actualizar(id, payload),
    onSuccess: (actualizada) => {
      invalidarNotaYListas(queryClient, actualizada);
    },
  });
}

/** Cierre de la nota. Es idempotente en el backend: cerrar una nota ya cerrada responde 200 con la
 *  nota, así que no se trata como error ni se pide confirmación extra antes de reintentar. */
export function useCerrarNota() {
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: (id: string) => expedienteService.cerrar(id),
    onSuccess: (cerrada) => {
      invalidarNotaYListas(queryClient, cerrada);
    },
  });
}

/** Corrección de una nota cerrada: es una nota nueva enlazada por `correccionDe`, y la original no
 *  cambia. Por eso se guarda la corrección y se invalidan las listas, sin releer la original. */
export function useCorregirNota() {
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: ({ id, payload }: { id: string; payload: CorreccionNotaRequest }) =>
      expedienteService.corregir(id, payload),
    onSuccess: (correccion) => {
      invalidarNotaYListas(queryClient, correccion);
    },
  });
}
