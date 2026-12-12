// Servicio HTTP del registro público de una clínica (onboarding).
//
// Las dos rutas son del backend real y públicas: `GET /onboarding/planes` publica las etiquetas y
// los límites de cada plan, y `POST /onboarding/registro-clinica` crea la organización y su primer
// administrador en una sola transacción. El cuerpo del alta lo construye `cuerpoDeRegistro` en
// `registro.schema.ts` —solo los cuatro campos del contrato, sin contraseñas ni límites— y este
// servicio lo envía tal cual: el servicio no decide qué viaja.

import { api } from '@/lib/axios';
import type { PlanDisponible, cuerpoDeRegistro } from './registro.schema';

/** Cuerpo del alta, tal como lo arma `cuerpoDeRegistro`: una sola definición, sin copias. */
export type AltaDeClinica = ReturnType<typeof cuerpoDeRegistro>;

/** Respuesta del alta: la organización creada y su nombre confirmado. */
export interface ClinicaRegistrada {
  organizacionId: string;
  nombreClinica: string;
}

export const registroService = {
  /** `GET /onboarding/planes` → el catálogo público de planes con sus límites. */
  listarPlanes: async (): Promise<PlanDisponible[]> => {
    const { data } = await api.get<PlanDisponible[]>('/onboarding/planes');
    return data;
  },

  /** `POST /onboarding/registro-clinica` → la organización creada y su primer administrador. */
  registrarClinica: async (alta: AltaDeClinica): Promise<ClinicaRegistrada> => {
    const { data } = await api.post<ClinicaRegistrada>('/onboarding/registro-clinica', alta);
    return data;
  },
};
