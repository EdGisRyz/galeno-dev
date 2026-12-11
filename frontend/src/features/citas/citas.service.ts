// Servicio HTTP del dominio Cita.
//
// Habla con el backend (`api`, `VITE_API_URL`) y adjunta el Bearer de la sesión por el interceptor
// de `lib/axios`. Son las seis rutas del `CitaController`: el alta cuelga de la organización, la
// agenda del médico y el ítem es plano (`/citas/{id}`).
//
// Misión única: hablar HTTP. No resuelve nombres, no reordena y no completa nada: devuelve el
// contrato tal cual llega.

import { api } from '@/lib/axios';
import type {
  AltaDeCitaRequest,
  CambioDeEstadoDeCitaRequest,
  CancelacionDeCitaRequest,
  Cita,
  ReprogramacionDeCitaRequest,
} from './citas.types';

export const citasService = {
  /** `GET /medicos/{medicoId}/citas?desde=&hasta=`: rango semiabierto [desde, hasta), con los dos
   *  extremos obligatorios. Van como `params` para que axios codifique el desplazamiento ISO
   *  (`+06:00` sin codificar se leería como un espacio). */
  listarAgenda: async (medicoId: string, desde: string, hasta: string): Promise<Cita[]> => {
    const { data } = await api.get<Cita[]>(`/medicos/${medicoId}/citas`, {
      params: { desde, hasta },
    });
    return data;
  },

  /** `GET /citas/{id}`. */
  buscarPorId: async (id: string): Promise<Cita> => {
    const { data } = await api.get<Cita>(`/citas/${id}`);
    return data;
  },

  /** `POST /organizaciones/{organizacionId}/citas`: responde 201 con la cita creada y la cabecera
   *  `Location` con su ruta plana. */
  crear: async (organizacionId: string, payload: AltaDeCitaRequest): Promise<Cita> => {
    const { data } = await api.post<Cita>(`/organizaciones/${organizacionId}/citas`, payload);
    return data;
  },

  /** `PATCH /citas/{id}/estado`: devuelve la cita con su estado nuevo. */
  cambiarEstado: async (id: string, payload: CambioDeEstadoDeCitaRequest): Promise<Cita> => {
    const { data } = await api.patch<Cita>(`/citas/${id}/estado`, payload);
    return data;
  },

  /** `POST /citas/{id}/cancelar`: verbo propio porque exige motivo. La fila no se borra y conserva
   *  su motivo clínico; el servidor añade fecha y categoría de quien cancela. */
  cancelar: async (id: string, payload: CancelacionDeCitaRequest): Promise<Cita> => {
    const { data } = await api.post<Cita>(`/citas/${id}/cancelar`, payload);
    return data;
  },

  /** `POST /citas/{id}/reprogramar`: responde 201 y devuelve la cita NUEVA, enlazada al origen por
   *  `citaOrigenId`; la original queda como registro de lo que ocurrió. */
  reprogramar: async (id: string, payload: ReprogramacionDeCitaRequest): Promise<Cita> => {
    const { data } = await api.post<Cita>(`/citas/${id}/reprogramar`, payload);
    return data;
  },
};
