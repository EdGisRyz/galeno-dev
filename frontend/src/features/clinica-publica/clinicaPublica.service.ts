// Servicio HTTP del directorio público de una clínica (sin login).
//
// Sin contrato real todavía: ningún GET de organizaciones o médicos es público en el backend (toda
// la cadena de filtros exige un token válido), así que las dos rutas solo existen en `mockAdapter.ts`
// («Directorio público de clínica»). El prefijo `/publico/` las distingue a propósito de sus
// equivalentes autenticadas.
//
// La lectura de la clínica usa `validateStatus` porque **un 404 es una respuesta válida**, no un
// error: significa «esa clínica no existe» y la pantalla lo pinta como tal. Esa decisión vive aquí,
// en el transporte, para que la pantalla reciba `null` y no tenga que distinguir un estado HTTP.

import { api } from '@/lib/axios';
import type { Medico, HorarioMedico } from '@/features/medicos/medicos.types';
import type { Organizacion } from '@/features/organizaciones/organizaciones.types';

/** Médico del directorio público: el de la organización, con sus horarios y su consultorio. */
export type MedicoPublico = Medico & { horarios: HorarioMedico[]; consultorio?: string };

/** Directorio publicado de una clínica existente. */
export interface DirectorioPublico {
  organizacion: Organizacion;
  medicos: MedicoPublico[];
}

export const clinicaPublicaService = {
  /**
   * `GET /publico/clinicas/{id}` + `GET /publico/clinicas/{id}/medicos`.
   *
   * @returns el directorio, o `null` cuando la clínica no existe (404). Cualquier otro fallo de red
   *          o del servicio se propaga como rechazo, para que la pantalla muestre su error de carga.
   */
  obtenerDirectorio: async (organizacionId: string): Promise<DirectorioPublico | null> => {
    const base = `/publico/clinicas/${encodeURIComponent(organizacionId)}`;

    // La primera lectura nunca rechaza por estado: el adaptador de mock resuelve siempre (status
    // incluido), pero contra el backend real axios rechazaría el 404 y la pantalla dejaría de
    // distinguir «no existe» de «falló el servicio». La segunda conserva el comportamiento por
    // defecto: un 404 de la lista de médicos sí es un fallo.
    const [orgRes, medicosRes] = await Promise.all([
      api.get<Organizacion>(base, { validateStatus: () => true }),
      api.get<MedicoPublico[]>(`${base}/medicos`),
    ]);

    if (orgRes.status === 404) return null;

    return { organizacion: orgRes.data, medicos: medicosRes.data };
  },
};
