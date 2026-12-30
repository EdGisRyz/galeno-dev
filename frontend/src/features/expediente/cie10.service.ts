// Servicio HTTP del catálogo CIE-10.
//
// Catálogo de solo lectura: lo siembra la migración, ninguna ruta lo modifica. Sin organización en
// el path porque es el mismo para todas.

import { api } from '@/lib/axios';
import type { Cie10Codigo } from './cie10.types';

export const cie10Service = {
  /** `GET /cie10/buscar?q=`: códigos cuyo código o descripción contienen el término, posiblemente
   *  vacío. 400 si `q` viene vacío. */
  buscar: async (termino: string): Promise<Cie10Codigo[]> => {
    const { data } = await api.get<Cie10Codigo[]>('/cie10/buscar', { params: { q: termino } });
    return data;
  },
};
