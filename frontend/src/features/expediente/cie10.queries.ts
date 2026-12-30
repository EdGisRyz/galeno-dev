// Hooks TanStack Query del catálogo CIE-10.
//
// Catálogo de solo lectura, sin mutaciones. Se dispara solo a partir de 2 caracteres: por debajo de
// eso el backend devolvería demasiadas filas para que un autocompletado tenga sentido, así que ni
// se pide.
//
// `retry: false`: un fallo se explica con un mensaje, nunca con reintentos automáticos silenciosos.

import { useQuery } from '@tanstack/react-query';
import { resumenDeErrorHttp } from '@/lib/apiError';
import type { Cie10Codigo } from './cie10.types';
import { cie10Service } from './cie10.service';

const TERMINO_MINIMO = 2;

/** Búsqueda en el catálogo CIE-10 para el autocompletado del diagnóstico. */
export function useBuscarCie10(termino: string) {
  const terminoLimpio = termino.trim();

  return useQuery({
    queryKey: ['expediente', 'cie10', 'buscar', terminoLimpio] as const,
    queryFn: async (): Promise<Cie10Codigo[]> => {
      try {
        return await cie10Service.buscar(terminoLimpio);
      } catch (err) {
        console.error('Error al buscar en el catálogo CIE-10:', resumenDeErrorHttp(err));
        throw err;
      }
    },
    enabled: terminoLimpio.length >= TERMINO_MINIMO,
    retry: false,
  });
}
