// Servicio HTTP de la marca de la clínica (personalización visual del tenant).
//
// Sin contrato real todavía: `configuracion_tenant` no tiene columnas de marca y ningún GET/PUT de
// organizaciones acepta estos campos, así que la ruta solo existe en `mockAdapter.ts`
// («Marca de la clínica»). Vive aquí y no en la pantalla porque el camino es el mismo que el del
// resto de los módulos —componente → servicio → `api`— y porque el día que el backend publique el
// contrato cambia este archivo, no la pantalla.
//
// La organización sale del claim `tenantId` de la sesión (guardarraíl 4 del plan): el servicio no
// tiene valor por defecto y la pantalla no pide nada si no hay claim.

import { api } from '@/lib/axios';
import type { MarcaClinica } from '@/types/futuro.types';

/** Cuerpo que acepta el guardado: los dos campos de marca, sin el id de la organización. */
export type MarcaClinicaPayload = Pick<MarcaClinica, 'color_primario' | 'fuente_titulos'>;

export const marcaClinicaService = {
  /** `GET /organizaciones/{id}/marca` → la marca configurada del tenant. */
  obtener: async (organizacionId: string): Promise<MarcaClinica> => {
    const { data } = await api.get<MarcaClinica>(rutaDeMarca(organizacionId));
    return data;
  },

  /** `PUT /organizaciones/{id}/marca` → la marca guardada. */
  guardar: async (
    organizacionId: string,
    marca: MarcaClinicaPayload,
  ): Promise<MarcaClinica> => {
    const { data } = await api.put<MarcaClinica>(rutaDeMarca(organizacionId), marca);
    return data;
  },
};

/** Ruta de la marca del tenant. La organización nunca cuelga de un valor vacío. */
function rutaDeMarca(organizacionId: string): string {
  return `/organizaciones/${encodeURIComponent(organizacionId)}/marca`;
}
