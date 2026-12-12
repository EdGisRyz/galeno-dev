// Servicio de las rutas de **demostración** del expediente.
//
// CIE-10, diagnósticos y prescripciones no tienen backend: solo existen en el mock de desarrollo.
// Viven aparte de `expediente.service.ts` para que se puedan aislar y declarar como demostración
// sin tocar lo clínico. Los cuerpos van en `snake_case` porque así los inventó el mock.

import { api } from '@/lib/axios';
import type { Diagnostico } from './expediente.types';
import type { Prescription } from '@/types/futuro.types';

/** Entrada del catálogo CIE-10 simulado. */
export interface CodigoCie10 {
  codigo: string;
  descripcion: string;
}

/** Cuerpo de `POST /expediente/diagnosticos` (demostración). */
export interface DiagnosticoDemoPayload {
  paciente_id: string;
  codigo_cie10: string;
  descripcion_cie10: string | null;
  descripcion: string;
  tipo: string;
  estado: string;
  fecha_diagnostico: string | null;
}

/** Cuerpo de `POST /expediente/prescripciones` (demostración). */
export interface PrescripcionDemoPayload {
  paciente_id: string;
  medico_id: string | null | undefined;
  medicamento: string;
  nombre_comercial: string | null;
  dosis: string;
  via_administracion: string | null;
  frecuencia: string;
  duracion: string;
  instrucciones: string | null;
}

/**
 * La query string se arma a mano en la ruta y no con `params`: el mock de desarrollo lee estos
 * filtros de la URL tal como llega. Desaparece con el resto de la demostración.
 */
const rutaConPaciente = (recurso: string, pacienteId: string) =>
  `/expediente/${recurso}?paciente_id=${encodeURIComponent(pacienteId)}`;

export const expedienteDemoService = {
  /** `GET /expediente/cie10/buscar?q=`: catálogo simulado de códigos. */
  buscarCie10: async (termino: string): Promise<CodigoCie10[]> => {
    const { data } = await api.get<CodigoCie10[]>(
      `/expediente/cie10/buscar?q=${encodeURIComponent(termino)}`,
    );
    return data;
  },

  /** `GET /expediente/diagnosticos?paciente_id=`: diagnósticos simulados del paciente. */
  listarDiagnosticos: async (pacienteId: string): Promise<Diagnostico[]> => {
    const { data } = await api.get<Diagnostico[]>(rutaConPaciente('diagnosticos', pacienteId));
    return data;
  },

  /** `POST /expediente/diagnosticos`: alta simulada. */
  crearDiagnostico: async (payload: DiagnosticoDemoPayload): Promise<Diagnostico> => {
    const { data } = await api.post<Diagnostico>('/expediente/diagnosticos', payload);
    return data;
  },

  /** `GET /expediente/prescripciones?paciente_id=`: recetas simuladas del paciente. */
  listarPrescripciones: async (pacienteId: string): Promise<Prescription[]> => {
    const { data } = await api.get<Prescription[]>(rutaConPaciente('prescripciones', pacienteId));
    return data;
  },

  /** `POST /expediente/prescripciones`: alta simulada. */
  crearPrescripcion: async (payload: PrescripcionDemoPayload): Promise<Prescription> => {
    const { data } = await api.post<Prescription>('/expediente/prescripciones', payload);
    return data;
  },

  /** `POST /expediente/prescripciones/{id}/desactivar`: suspensión simulada. */
  suspenderPrescripcion: async (id: string): Promise<Prescription> => {
    const { data } = await api.post<Prescription>(`/expediente/prescripciones/${id}/desactivar`);
    return data;
  },
};
