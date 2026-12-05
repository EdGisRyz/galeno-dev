// Disponibilidad del médico (H19): cruza el horario real del médico (`HorarioMedico`, backend)
// con sus ausencias y las citas ya agendadas —ambas mock, como el resto de Citas— para ofrecer
// los huecos libres de una fecha. Vive junto a `NuevaCitaModal`, que es quien la consume para que
// recepción solo pueda elegir un horario que de verdad está libre (y de paso cumple el criterio
// de la H20 de no poder elegir fuera del horario de atención ni un espacio ya ocupado).

import type { EventInput } from '@fullcalendar/core';
import type { Cita } from '@/features/citas/citas.types';
import type { HorarioMedico, Medico } from '@/features/medicos/medicos.types';
import { listarAusencias, type AusenciaMedico } from '@/features/medicos/ausenciasMedico';
import { fechaLocal, fechaYHoraLocal } from '@/lib/fechaLocal';

export interface SlotDisponible {
  /** "HH:mm" */
  inicio: string;
  /** "HH:mm" */
  fin: string;
  duracionMin: number;
  consultorioId: string;
  consultorioNombre: string;
}

function aMinutos(horaHHmm: string): number {
  const [h, m] = horaHHmm.slice(0, 5).split(':').map(Number);
  return h * 60 + m;
}

function aHoraHHmm(minutos: number): string {
  const pad = (n: number) => n.toString().padStart(2, '0');
  return `${pad(Math.floor(minutos / 60) % 24)}:${pad(minutos % 60)}`;
}

export interface CalcularDisponibilidadParams {
  horarios: HorarioMedico[];
  ausencias: AusenciaMedico[];
  citas: Cita[];
  medicoId: string;
  /** YYYY-MM-DD */
  fecha: string;
}

/**
 * Huecos libres del médico en `fecha`, del tamaño de la consulta de cada bloque de su horario.
 *
 * Una ausencia que cubre la fecha vacía el día entero. Una cita ya agendada (de ese médico, no
 * cancelada) tapa el slot con el que se traslapa. Si `fecha` es hoy, los slots que ya pasaron
 * tampoco se ofrecen.
 */
export function calcularDisponibilidad({
  horarios,
  ausencias,
  citas,
  medicoId,
  fecha,
}: CalcularDisponibilidadParams): SlotDisponible[] {
  const enAusencia = ausencias.some(
    (a) => a.medicoId === medicoId && fecha >= a.fechaInicio && fecha <= a.fechaFin,
  );
  if (enAusencia) return [];

  // `new Date('YYYY-MM-DDT00:00:00')` lo interpreta en hora local: el día de la semana coincide
  // con el calendario del usuario, no con UTC.
  const diaSemana = new Date(`${fecha}T00:00:00`).getDay();
  const bloquesDelDia = horarios.filter((h) => h.medicoId === medicoId && h.diaSemana === diaSemana);

  const citasDelDia = citas.filter(
    (c) =>
      c.medico_id === medicoId &&
      c.estado !== 'CANCELADA' &&
      fechaYHoraLocal(c.fecha_hora).fecha === fecha,
  );

  const ahora = new Date();
  const esHoy = fecha === fechaLocal(ahora);
  const minutosAhora = ahora.getHours() * 60 + ahora.getMinutes();

  const slots: SlotDisponible[] = [];

  for (const bloque of bloquesDelDia) {
    const duracion = bloque.duracionConsulta;
    const finBloque = aMinutos(bloque.horaFin);
    for (let cursor = aMinutos(bloque.horaInicio); cursor + duracion <= finBloque; cursor += duracion) {
      if (esHoy && cursor <= minutosAhora) continue;

      const inicio = aHoraHHmm(cursor);
      const fin = aHoraHHmm(cursor + duracion);

      const ocupado = citasDelDia.some((c) => {
        const inicioCita = fechaYHoraLocal(c.fecha_hora).hora;
        const finCita = aHoraHHmm(aMinutos(inicioCita) + c.duracion_min);
        return inicio < finCita && inicioCita < fin;
      });
      if (ocupado) continue;

      slots.push({
        inicio,
        fin,
        duracionMin: duracion,
        consultorioId: bloque.consultorioId,
        consultorioNombre: bloque.consultorioNombre,
      });
    }
  }

  return slots.sort((a, b) => a.inicio.localeCompare(b.inicio));
}

/** Un día después de `fecha` (YYYY-MM-DD): el `end` de un evento de día completo de FullCalendar
 *  es exclusivo, así que una ausencia que termina el día `fechaFin` necesita este límite para
 *  seguir pintándose ese último día. */
function diaSiguiente(fecha: string): string {
  const d = new Date(`${fecha}T00:00:00`);
  d.setDate(d.getDate() + 1);
  return fechaLocal(d);
}

/**
 * Ausencias de todos los médicos como eventos de día completo, para que se vean en la fila "Todo
 * el día" del calendario de Agenda — el hallazgo que motivó esto: un admin no tenía ninguna señal
 * de que un médico estuviera ausente salvo yendo a buscarlo al panel de Horarios.
 */
export function eventosDeAusencias(doctores: Pick<Medico, 'id' | 'nombre'>[]): EventInput[] {
  return doctores.flatMap((medico) =>
    listarAusencias(medico.id).map((a: AusenciaMedico) => ({
      id: `ausencia-${a.id}`,
      title: `Ausente: ${medico.nombre}`,
      start: a.fechaInicio,
      end: diaSiguiente(a.fechaFin),
      allDay: true,
      backgroundColor: '#94A3B8',
      borderColor: '#94A3B8',
      textColor: '#ffffff',
      editable: false,
    })),
  );
}
