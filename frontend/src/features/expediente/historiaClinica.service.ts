// Servicio HTTP de los antecedentes del paciente.
//
// Habla con el backend (`api`, `VITE_API_URL`) y adjunta el Bearer de la sesión por el interceptor
// de `lib/axios`. Las dos rutas de `HistoriaClinicaController`.
//
// Misión única: hablar HTTP. No ordena, no filtra y no completa nada: devuelve el contrato tal cual
// llega.

import { api } from '@/lib/axios';
import type { HistoriaClinica, HistoriaClinicaRequest } from './historiaClinica.types';

export const historiaClinicaService = {
  /** `GET /pacientes/{pacienteId}/historia-clinica`: 200 también antes de la primera edición, con
   *  los antecedentes en `null`. */
  buscarPorPaciente: async (pacienteId: string): Promise<HistoriaClinica> => {
    const { data } = await api.get<HistoriaClinica>(`/pacientes/${pacienteId}/historia-clinica`);
    return data;
  },

  /** `PUT /pacientes/{pacienteId}/historia-clinica`: crea la fila en la primera edición y la
   *  reescribe en las siguientes. */
  actualizar: async (
    pacienteId: string,
    payload: HistoriaClinicaRequest,
  ): Promise<HistoriaClinica> => {
    const { data } = await api.put<HistoriaClinica>(
      `/pacientes/${pacienteId}/historia-clinica`,
      payload,
    );
    return data;
  },
};
