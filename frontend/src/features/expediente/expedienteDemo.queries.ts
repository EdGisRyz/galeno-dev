// Hooks de las lecturas y altas de **demostración** del expediente.
//
// Cada pestaña tiene su propia consulta y su propia clave: un fallo de la demo no toca las notas
// reales, ni al revés. Antes las tres lecturas compartían un `Promise.all` y cualquier rechazo
// vaciaba las tres tablas, que es lo que este archivo evita por construcción.
//
// `retry: false`: el rechazo se explica con su mensaje y un botón de reintento explícito.

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { resumenDeErrorHttp } from '@/lib/apiError';
import type { Diagnostico } from './expediente.types';
import type { Prescription } from '@/types/futuro.types';
import {
  expedienteDemoService,
  type CodigoCie10,
  type DiagnosticoDemoPayload,
  type PrescripcionDemoPayload,
} from './expedienteDemo.service';

const diagnosticosKey = (pacienteId: string | null) =>
  ['expediente', 'demo', 'diagnosticos', pacienteId] as const;

const prescripcionesKey = (pacienteId: string | null) =>
  ['expediente', 'demo', 'prescripciones', pacienteId] as const;

const cie10Key = (termino: string) => ['expediente', 'demo', 'cie10', termino] as const;

/** Diagnósticos simulados del paciente. */
export function useDiagnosticosDemo(pacienteId: string | null) {
  return useQuery({
    queryKey: diagnosticosKey(pacienteId),
    queryFn: async (): Promise<Diagnostico[]> => {
      try {
        return await expedienteDemoService.listarDiagnosticos(pacienteId as string);
      } catch (err) {
        console.error('Error al cargar los diagnósticos de demostración:', resumenDeErrorHttp(err));
        throw err;
      }
    },
    enabled: pacienteId !== null,
    retry: false,
  });
}

/** Prescripciones simuladas del paciente. */
export function usePrescripcionesDemo(pacienteId: string | null) {
  return useQuery({
    queryKey: prescripcionesKey(pacienteId),
    queryFn: async (): Promise<Prescription[]> => {
      try {
        return await expedienteDemoService.listarPrescripciones(pacienteId as string);
      } catch (err) {
        console.error('Error al cargar las prescripciones de demostración:', resumenDeErrorHttp(err));
        throw err;
      }
    },
    enabled: pacienteId !== null,
    retry: false,
  });
}

/** Catálogo CIE-10 simulado. Sin término no hay búsqueda: el mock devolvería el catálogo entero. */
export function useCie10Demo(termino: string) {
  const busqueda = termino.trim();

  return useQuery({
    queryKey: cie10Key(busqueda),
    queryFn: async (): Promise<CodigoCie10[]> => {
      try {
        return await expedienteDemoService.buscarCie10(busqueda);
      } catch (err) {
        console.error('Error al buscar en el catálogo de demostración:', resumenDeErrorHttp(err));
        throw err;
      }
    },
    enabled: busqueda.length > 0,
    retry: false,
  });
}

/** Alta simulada de diagnóstico: invalida la lista del paciente. */
export function useCrearDiagnosticoDemo(pacienteId: string | null) {
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: (payload: DiagnosticoDemoPayload) => expedienteDemoService.crearDiagnostico(payload),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: diagnosticosKey(pacienteId) });
    },
  });
}

/** Alta simulada de prescripción: invalida la lista del paciente. */
export function useCrearPrescripcionDemo(pacienteId: string | null) {
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: (payload: PrescripcionDemoPayload) =>
      expedienteDemoService.crearPrescripcion(payload),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: prescripcionesKey(pacienteId) });
    },
  });
}

/** Suspensión simulada: devuelve la receta con `activo` en falso. */
export function useSuspenderPrescripcionDemo(pacienteId: string | null) {
  const queryClient = useQueryClient();

  return useMutation({
    mutationFn: (id: string) => expedienteDemoService.suspenderPrescripcion(id),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: prescripcionesKey(pacienteId) });
    },
  });
}
