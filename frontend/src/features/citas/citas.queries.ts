// Hooks TanStack Query del dominio Cita.
//
// Molde de `medicos.queries.ts`. Las dos lecturas son por tramo: la agenda de un médico en un rango
// semiabierto —con `desde`/`hasta` obligatorios en el contrato— y la cita por id. Por eso las
// claves llevan los dos extremos del rango: cambiar de semana es otra consulta, no la misma con
// otra caché.
//
// `retry: false` en las lecturas: un fallo se explica con un mensaje y un botón "Reintentar"
// explícito, nunca con reintentos automáticos silenciosos. El `QueryClient` global ya fija esa
// opción, así que aquí se hace explícito para que se lea en la consulta y no solo en el proveedor.
//
// Mutaciones: la agenda NO se parchea a mano. El rango cargado puede no contener la cita nueva
// —un alta en otro día, una reprogramación a la semana siguiente—, así que se invalida la agenda
// del médico afectado (`medicoId` de la respuesta del backend) y la relee el servidor, que es quien
// ordena. El detalle por id sí se reemplaza con la respuesta, que ya viene completa.

import { useMutation, useQueries, useQuery, useQueryClient } from '@tanstack/react-query';
import type { QueryClient } from '@tanstack/react-query';
import { resumenDeErrorHttp } from '@/lib/apiError';
import type {
  AltaDeCitaRequest,
  CambioDeEstadoDeCitaRequest,
  CancelacionDeCitaRequest,
  Cita,
  ReprogramacionDeCitaRequest,
} from './citas.types';
import { citasService } from './citas.service';

/** Prefijo de todas las agendas: sirve para refrescarlas de una vez desde la pantalla. */
export const CLAVE_DE_AGENDA = ['citas', 'agenda'] as const;

/** Tramo de agenda de un médico. Los dos extremos forman parte de la clave. */
const agendaKey = (medicoId: string | null, desde: string | null, hasta: string | null) =>
  [...CLAVE_DE_AGENDA, medicoId, desde, hasta] as const;

/** Prefijo de la agenda de un médico: invalida todos sus tramos de una vez. */
const agendaDelMedicoKey = (medicoId: string) => [...CLAVE_DE_AGENDA, medicoId] as const;

const citaKey = (id: string | null) => ['citas', 'detalle', id] as const;

/** Una cita cualquiera cambió en el servidor: la agenda del médico dueño deja de ser válida. */
function invalidarAgenda(queryClient: QueryClient, medicoId: string): void {
  void queryClient.invalidateQueries({ queryKey: agendaDelMedicoKey(medicoId) });
}

/** Agenda de un médico en [desde, hasta): ambos extremos son obligatorios en el contrato. */
export function useAgendaDelMedico(
  medicoId: string | null,
  desde: string | null,
  hasta: string | null,
) {
  return useQuery({
    queryKey: agendaKey(medicoId, desde, hasta),
    queryFn: async (): Promise<Cita[]> => {
      try {
        return await citasService.listarAgenda(medicoId as string, desde as string, hasta as string);
      } catch (err) {
        console.error('Error al cargar la agenda del médico:', resumenDeErrorHttp(err));
        throw err;
      }
    },
    enabled: medicoId !== null && desde !== null && hasta !== null,
    retry: false,
  });
}

/**
 * Agendas de varios médicos en un mismo tramo.
 *
 * El contrato solo expone la agenda POR médico, así que los roles administrativos —que ven la
 * clínica entera— piden una por cada médico del directorio y aquí se juntan. Cada tramo conserva
 * su propia clave, su propio estado de carga y su propio reintento: un médico que falla no borra
 * las citas de los demás. Sin médicos no hay ninguna petición.
 */
export function useAgendasDeMedicos(
  medicoIds: string[],
  desde: string | null,
  hasta: string | null,
) {
  const resultados = useQueries({
    queries: medicoIds.map((medicoId) => ({
      queryKey: agendaKey(medicoId, desde, hasta),
      queryFn: async (): Promise<Cita[]> => {
        try {
          return await citasService.listarAgenda(medicoId, desde as string, hasta as string);
        } catch (err) {
          console.error('Error al cargar la agenda del médico:', resumenDeErrorHttp(err));
          throw err;
        }
      },
      enabled: desde !== null && hasta !== null,
      retry: false,
    })),
  });

  return {
    citas: resultados.flatMap((resultado) => resultado.data ?? []),
    isLoading: resultados.some((resultado) => resultado.isLoading),
    hayError: resultados.some((resultado) => resultado.isError),
  };
}

/** Una cita por id. Sin id no hay nada que pedir: la consulta no se dispara. */
export function useCita(id: string | null) {
  return useQuery({
    queryKey: citaKey(id),
    queryFn: async (): Promise<Cita> => {
      try {
        return await citasService.buscarPorId(id as string);
      } catch (err) {
        console.error('Error al cargar la cita:', resumenDeErrorHttp(err));
        throw err;
      }
    },
    enabled: id !== null,
    retry: false,
  });
}

/** Alta de cita: la organización sale del claim de la sesión y el médico, del cuerpo. */
export function useCrearCita(organizacionId: string | null) {
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: (payload: AltaDeCitaRequest) =>
      citasService.crear(organizacionId as string, payload),
    onSuccess: (creada) => {
      queryClient.setQueryData<Cita>(citaKey(creada.id), creada);
      invalidarAgenda(queryClient, creada.medicoId);
    },
  });
}

/** Confirmar, marcar atendida o registrar que el paciente no asistió. */
export function useCambiarEstadoDeCita() {
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: ({ id, payload }: { id: string; payload: CambioDeEstadoDeCitaRequest }) =>
      citasService.cambiarEstado(id, payload),
    onSuccess: (actualizada) => {
      queryClient.setQueryData<Cita>(citaKey(actualizada.id), actualizada);
      invalidarAgenda(queryClient, actualizada.medicoId);
    },
  });
}

/** Cancelación con motivo (verbo propio del contrato, no un `PATCH /estado`). */
export function useCancelarCita() {
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: ({ id, payload }: { id: string; payload: CancelacionDeCitaRequest }) =>
      citasService.cancelar(id, payload),
    onSuccess: (cancelada) => {
      queryClient.setQueryData<Cita>(citaKey(cancelada.id), cancelada);
      invalidarAgenda(queryClient, cancelada.medicoId);
    },
  });
}

/** Reprogramación: el backend devuelve la cita NUEVA y deja la original en `REAGENDADA`, así que
 *  se guarda la nueva y se relee la original —cambió sin que el cliente enviara su estado—. */
export function useReprogramarCita() {
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: ({ id, payload }: { id: string; payload: ReprogramacionDeCitaRequest }) =>
      citasService.reprogramar(id, payload),
    onSuccess: (nueva, { id }) => {
      queryClient.setQueryData<Cita>(citaKey(nueva.id), nueva);
      void queryClient.invalidateQueries({ queryKey: citaKey(id) });
      invalidarAgenda(queryClient, nueva.medicoId);
    },
  });
}
