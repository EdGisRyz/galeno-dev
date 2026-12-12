// Contexto de la pantalla del expediente: la organización dueña.
//
// La ficha de la organización no es del dominio Expediente, pero el documento descargable la
// imprime como encabezado. Se lee con su propio servicio y su propia clave para no acoplar la
// pantalla a `lib/axios` (componente → hook → servicio → `api`).

import { useQuery } from '@tanstack/react-query';
import { resumenDeErrorHttp } from '@/lib/apiError';
import { organizacionService } from '@/features/organizaciones/organizacion.service';
import type { Organizacion } from '@/features/organizaciones/organizaciones.types';

const organizacionKey = (organizacionId: string | null) =>
  ['expediente', 'organizacion', organizacionId] as const;

/** La organización del tenant de la sesión. Sin organización no hay nada que pedir. */
export function useOrganizacionDelExpediente(organizacionId: string | null) {
  return useQuery({
    queryKey: organizacionKey(organizacionId),
    queryFn: async (): Promise<Organizacion> => {
      try {
        return await organizacionService.obtenerPorId(organizacionId as string);
      } catch (err) {
        console.error('Error al cargar la organización:', resumenDeErrorHttp(err));
        throw err;
      }
    },
    enabled: organizacionId !== null,
    retry: false,
  });
}
