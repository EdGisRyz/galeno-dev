// Servicio HTTP del dominio Expediente.
//
// Habla con el backend (`api`, `VITE_API_URL`) y adjunta el Bearer de la sesión por el interceptor
// de `lib/axios`. Son las siete rutas del `NotaConsultaController`: el alta y el listado por cita
// cuelgan de la cita, el listado del paciente de su id, y el resto son planas (`/notas/{id}`).
//
// Misión única: hablar HTTP. No ordena, no filtra y no completa nada: devuelve el contrato tal
// cual llega.

import { api } from '@/lib/axios';
import type {
  CorreccionNotaRequest,
  NotaConsulta,
  NotaConsultaRequest,
} from './expediente.types';

export const expedienteService = {
  /** `POST /citas/{citaId}/notas`: responde 201 con la nota creada y la cabecera `Location` con su
   *  ruta plana. Nace en borrador (`cerradaEn` nulo). */
  crearNota: async (citaId: string, payload: NotaConsultaRequest): Promise<NotaConsulta> => {
    const { data } = await api.post<NotaConsulta>(`/citas/${citaId}/notas`, payload);
    return data;
  },

  /** `GET /citas/{citaId}/notas`: todas las notas de la cita, correcciones incluidas. */
  listarPorCita: async (citaId: string): Promise<NotaConsulta[]> => {
    const { data } = await api.get<NotaConsulta[]>(`/citas/${citaId}/notas`);
    return data;
  },

  /** `GET /notas/{id}`. */
  buscarPorId: async (id: string): Promise<NotaConsulta> => {
    const { data } = await api.get<NotaConsulta>(`/notas/${id}`);
    return data;
  },

  /** `GET /pacientes/{pacienteId}/notas?desde=&hasta=`: rango semiabierto, con los dos extremos
   *  obligatorios. Van como `params` porque el desplazamiento ISO (`+06:00`) sin codificar se
   *  leería como un espacio. */
  listarPorPaciente: async (
    pacienteId: string,
    desde: string,
    hasta: string,
  ): Promise<NotaConsulta[]> => {
    const { data } = await api.get<NotaConsulta[]>(`/pacientes/${pacienteId}/notas`, {
      params: { desde, hasta },
    });
    return data;
  },

  /** `PUT /notas/{id}`: corrige el texto de una nota todavía en borrador. */
  actualizar: async (id: string, payload: NotaConsultaRequest): Promise<NotaConsulta> => {
    const { data } = await api.put<NotaConsulta>(`/notas/${id}`, payload);
    return data;
  },

  /** `POST /notas/{id}/cerrar`: responde 200 también si la nota ya estaba cerrada. La idempotencia
   *  es del servidor, así que aquí no hay caso de error para el segundo cierre. */
  cerrar: async (id: string): Promise<NotaConsulta> => {
    const { data } = await api.post<NotaConsulta>(`/notas/${id}/cerrar`);
    return data;
  },

  /** `POST /notas/{id}/correcciones`: responde 201 y devuelve la corrección, que es una nota nueva
   *  enlazada por `correccionDe`; la original sigue cerrada y no se toca. */
  corregir: async (id: string, payload: CorreccionNotaRequest): Promise<NotaConsulta> => {
    const { data } = await api.post<NotaConsulta>(`/notas/${id}/correcciones`, payload);
    return data;
  },
};
