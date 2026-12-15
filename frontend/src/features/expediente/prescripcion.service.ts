// Servicio HTTP de la receta estructurada (un medicamento por fila).
//
// La colección cuelga de la nota, que es el ancla clínica; suspender/reactivar son verbos propios
// sobre el ítem plano, como `/medicos/{id}/activar`.

import { api } from '@/lib/axios';
import type { Prescripcion, PrescripcionRequest } from './prescripcion.types';

export const prescripcionService = {
  /** `POST /notas/{notaId}/prescripciones`: agrega un medicamento. 201. */
  crear: async (notaId: string, payload: PrescripcionRequest): Promise<Prescripcion> => {
    const { data } = await api.post<Prescripcion>(`/notas/${notaId}/prescripciones`, payload);
    return data;
  },

  /** `GET /notas/{notaId}/prescripciones`: activos y suspendidos, ordenados por alta. */
  listarPorNota: async (notaId: string): Promise<Prescripcion[]> => {
    const { data } = await api.get<Prescripcion[]>(`/notas/${notaId}/prescripciones`);
    return data;
  },

  /** `POST /prescripciones/{id}/suspender`: idempotente, 204 sin cuerpo. */
  suspender: async (id: string): Promise<void> => {
    await api.post(`/prescripciones/${id}/suspender`);
  },

  /** `POST /prescripciones/{id}/reactivar`: idempotente, 204 sin cuerpo. */
  reactivar: async (id: string): Promise<void> => {
    await api.post(`/prescripciones/${id}/reactivar`);
  },
};
