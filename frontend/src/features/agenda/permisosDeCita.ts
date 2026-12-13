// Quién puede qué en la Agenda.
//
// Gestionar la agenda del día a día no es función de ADMIN —ese rol opera el negocio y registra
// ausencias de médico (H18), no agenda pacientes—, así que aquí se acota a propósito más de lo que
// el backend (`SecurityConfig`) exige:
//   - Alta (`POST /organizaciones/{id}/citas`): RECEPCIONISTA y MEDICO, cada uno sobre su propia
//     agenda —`CitaService.exigirAgendaPropia` rechaza a un MEDICO que intente agendar para otro—.
//   - Confirmación, cancelación y reprogramación: solo RECEPCIONISTA (el backend hoy ni siquiera
//     autoriza a MEDICO en esas rutas: `POST /citas/{id}/cancelar` y `/reprogramar` son solo ADMIN
//     y RECEPCIONISTA).
//   - Cambio de estado hacia ATENDIDA o NO_ASISTIO: RECEPCIONISTA y MEDICO (el médico registra su
//     propia atención; confirmar sigue siendo de recepción).
//   - Agenda: los tres, con el MEDICO acotado a la suya (por eso su agenda se pide solo con su id).
// PACIENTE no entra en ninguna de estas pantallas.

import type { UserRole } from '@/features/auth/auth.types';
import type { CanceladaPor } from '@/features/citas/citas.types';

export interface PermisosDeCita {
  /** Alta de cita y selección de un hueco vacío en el calendario (cada quien, la suya). */
  puedeAgendar: boolean;
  /** `PATCH /citas/{id}/estado` en general (ATENDIDA y NO_ASISTIO incluidas). */
  puedeCambiarEstado: boolean;
  /** Solo hacia CONFIRMADA: el MEDICO registra atención, no confirma. */
  puedeConfirmar: boolean;
  puedeCancelar: boolean;
  puedeReprogramar: boolean;
  /** ADMIN registra ausencias desde el calendario (H18). */
  puedeRegistrarAusencias: boolean;
}

export function permisosDeCita(rol: UserRole | undefined): PermisosDeCita {
  const esAdmin = rol === 'ADMIN';
  const esRecepcionista = rol === 'RECEPCIONISTA';
  const esMedico = rol === 'MEDICO';

  return {
    puedeAgendar: esRecepcionista || esMedico,
    puedeCambiarEstado: esRecepcionista || esMedico,
    puedeConfirmar: esRecepcionista,
    puedeCancelar: esRecepcionista,
    puedeReprogramar: esRecepcionista,
    puedeRegistrarAusencias: esAdmin,
  };
}

/**
 * Categoría con la que el backend registrará la cancelación. La deriva del rol del token y nunca
 * del cuerpo de la petición (`CancelacionDeCitaRequest` solo lleva el motivo), así que la pantalla
 * únicamente la anuncia antes de confirmar.
 */
export function canceladaPorDelRol(rol: UserRole | undefined): CanceladaPor {
  switch (rol) {
    case 'MEDICO':
      return 'MEDICO';
    case 'RECEPCIONISTA':
      return 'RECEPCIONISTA';
    case 'PACIENTE':
      return 'PACIENTE';
    default:
      return 'ADMIN';
  }
}

/** Texto de cada categoría de cancelación, con las cuatro del contrato (`RECEPCIONISTA` incluida). */
export const ETIQUETA_DE_CANCELADA_POR: Record<CanceladaPor, string> = {
  PACIENTE: 'el paciente',
  ADMIN: 'la clínica',
  MEDICO: 'el médico',
  RECEPCIONISTA: 'recepción',
};
