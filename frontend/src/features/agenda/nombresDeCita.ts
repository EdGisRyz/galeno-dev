// Nombres de una cita, resueltos en la pantalla.
//
// `CitaResponse` es plano: trae `pacienteId`, `medicoId` y `consultorioId`, nunca las entidades
// embebidas. El servicio devuelve el contrato tal cual llega y la Agenda resuelve el nombre contra
// los directorios que ya carga (pacientes, médicos y consultorios).

import type { Cita } from '@/features/citas/citas.types';
import type { Consultorio } from '@/features/consultorios/consultorios.types';
import type { Medico } from '@/features/medicos/medicos.types';
import type { Paciente } from '@/features/pacientes/pacientes.types';

export interface DirectorioDeNombres {
  pacientes: Paciente[];
  medicos: Medico[];
  consultorios: Consultorio[];
}

export interface NombresDeCita {
  paciente: string;
  medico: string;
  consultorio: string;
}

/** Respaldos para cuando el id no está en el directorio cargado —una página sin ese directorio o
 *  una referencia que ya no viene—: se nombra el hueco, no se inventa un nombre. */
export const SIN_PACIENTE = 'Paciente no registrado';
export const SIN_MEDICO = 'Médico asignado';
export const SIN_CONSULTORIO = 'Consultorio';

export function resolverNombresDeCita(cita: Cita, directorio: DirectorioDeNombres): NombresDeCita {
  return {
    paciente: directorio.pacientes.find((p) => p.id === cita.pacienteId)?.nombre ?? SIN_PACIENTE,
    medico: directorio.medicos.find((m) => m.id === cita.medicoId)?.nombre ?? SIN_MEDICO,
    consultorio:
      directorio.consultorios.find((c) => c.id === cita.consultorioId)?.nombre ?? SIN_CONSULTORIO,
  };
}
