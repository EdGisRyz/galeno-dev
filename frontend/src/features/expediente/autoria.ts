// Autoría de la nota de consulta.
//
// El contrato trae `autorId`, que es la **cuenta** que firmó (sale del token del que escribió),
// no el médico: enlazarla con un nombre exige el directorio de cuentas, que el backend reserva a
// ADMIN. Por eso hay tres caminos y ninguno inventa un nombre: cuenta visible si la sesión puede
// leerla, el nombre del médico de la propia sesión cuando la firma es de uno mismo, y una etiqueta
// neutra cuando no hay con qué resolverla.

import type { Medico } from '@/features/medicos/medicos.types';
import type { Usuario } from '@/features/usuarios/usuarios.types';

export interface ContextoDeAutoria {
  /** `sub` de la sesión: distingue «la escribí yo» de «la escribió otra cuenta». */
  usuarioActualId: string | null;
  /** Nombre del médico de la sesión, si la cuenta tiene uno asociado. */
  nombreDeLaSesion: string | null;
  usuariosPorId: Map<string, Usuario>;
  medicosPorId: Map<string, Medico>;
}

/** Etiqueta neutra: el contrato no da el nombre y la pantalla no lo fabrica. */
export const AUTOR_NO_IDENTIFICADO = 'Autor no identificado';

/** Nombre visible de quien firmó una nota, a partir de su `autorId`. */
export function nombreDelAutor(autorId: string, contexto: ContextoDeAutoria): string {
  const cuenta = contexto.usuariosPorId.get(autorId);
  if (cuenta) return cuenta.nombre?.trim() || cuenta.email;

  if (autorId === contexto.usuarioActualId && contexto.nombreDeLaSesion) {
    return contexto.nombreDeLaSesion;
  }

  return AUTOR_NO_IDENTIFICADO;
}
