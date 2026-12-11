import { useMemo } from 'react';
import { Card, CardContent } from '@/components/ui';
import { Building2, CalendarCheck2, Stethoscope, Users } from 'lucide-react';
import type { Cita } from '@/features/citas/citas.types';
import type { Consultorio } from '@/features/consultorios/consultorios.types';
import type { Medico } from '@/features/medicos/medicos.types';
import type { Paciente } from '@/features/pacientes/pacientes.types';

function esHoy(iso: string): boolean {
  const fecha = new Date(iso);
  const hoy = new Date();
  return (
    fecha.getFullYear() === hoy.getFullYear() &&
    fecha.getMonth() === hoy.getMonth() &&
    fecha.getDate() === hoy.getDate()
  );
}

export interface AgendaMetricasProps {
  /** Citas de la agenda ya acotada por rol: un MEDICO nunca ve el total de la clínica. */
  citas: Cita[];
  doctors: Medico[];
  patients: Paciente[];
  clinicRooms: Consultorio[];
  /** ADMIN ve el panel de la clínica completa en vez del resumen "de hoy" de quien agenda. */
  esAdmin: boolean;
}

/** Métricas de la agenda: panel de la clínica para ADMIN, o resumen del día para quien agenda. */
export function AgendaMetricas({ citas, doctors, patients, clinicRooms, esAdmin }: AgendaMetricasProps) {
  // "Hoy" es siempre la fecha real, sin importar qué periodo esté viendo el calendario.
  const citasDeHoy = useMemo(() => citas.filter((apt) => esHoy(apt.fechaHora)), [citas]);

  const stats = useMemo(() => {
    const confirmadas = citas.filter((a) => a.estado === 'CONFIRMADA').length;
    const sinConfirmar = citas.filter((a) => a.estado === 'SIN_CONFIRMAR').length;
    const atendidas = citas.filter((a) => a.estado === 'ATENDIDA').length;
    const canceladas = citas.filter((a) => a.estado === 'CANCELADA').length;
    return { confirmadas, sinConfirmar, atendidas, canceladas };
  }, [citas]);

  if (esAdmin) {
    return (
      <div className="grid grid-cols-2 lg:grid-cols-4 gap-3 sm:gap-4">
        <Card>
          <CardContent className="p-4 flex items-center justify-between">
            <div>
              <p className="text-[11px] font-semibold uppercase tracking-wider text-[#64748B]">
                Total Consultas
              </p>
              <h3 className="text-2xl font-bold font-heading text-[#0B1C30] mt-1 tnum">
                {citas.length}
              </h3>
            </div>
            <div className="w-10 h-10 rounded-xl bg-[#EFF4FF] text-[#0A4D68] flex items-center justify-center">
              <CalendarCheck2 className="w-5 h-5" />
            </div>
          </CardContent>
        </Card>

        <Card>
          <CardContent className="p-4 flex items-center justify-between">
            <div>
              <p className="text-[11px] font-semibold uppercase tracking-wider text-[#047857]">
                Doctores
              </p>
              <h3 className="text-2xl font-bold font-heading text-[#047857] mt-1 tnum">
                {doctors.length}
              </h3>
            </div>
            <div className="w-10 h-10 rounded-xl bg-[#ECFDF5] text-[#059669] flex items-center justify-center">
              <Stethoscope className="w-5 h-5" />
            </div>
          </CardContent>
        </Card>

        <Card>
          <CardContent className="p-4 flex items-center justify-between">
            <div>
              <p className="text-[11px] font-semibold uppercase tracking-wider text-[#4338CA]">
                Pacientes
              </p>
              <h3 className="text-2xl font-bold font-heading text-[#4338CA] mt-1 tnum">
                {patients.length}
              </h3>
            </div>
            <div className="w-10 h-10 rounded-xl bg-[#EEF2FF] text-[#4F46E5] flex items-center justify-center">
              <Users className="w-5 h-5" />
            </div>
          </CardContent>
        </Card>

        <Card>
          <CardContent className="p-4 flex items-center justify-between">
            <div>
              <p className="text-[11px] font-semibold uppercase tracking-wider text-[#B45309]">
                Consultorios
              </p>
              <h3 className="text-2xl font-bold font-heading text-[#B45309] mt-1 tnum">
                {clinicRooms.length}
              </h3>
            </div>
            <div className="w-10 h-10 rounded-xl bg-[#FFFBEB] text-[#D97706] flex items-center justify-center">
              <Building2 className="w-5 h-5" />
            </div>
          </CardContent>
        </Card>
      </div>
    );
  }

  return (
    <Card>
      <CardContent className="p-4 flex flex-col sm:flex-row sm:items-center gap-4">
        <div className="flex items-center gap-4">
          <div className="w-12 h-12 rounded-xl bg-[#EFF4FF] text-[#0A4D68] flex items-center justify-center shrink-0">
            <CalendarCheck2 className="w-6 h-6" />
          </div>
          <div>
            <h3 className="text-3xl font-bold font-heading text-[#0B1C30] tnum leading-none">
              {citasDeHoy.length}
            </h3>
            <p className="text-xs text-[#64748B] mt-1">Consultas programadas para hoy</p>
          </div>
        </div>

        <div className="flex items-center gap-4 sm:ml-auto sm:pl-4 sm:border-l border-[#F1F5F9] text-xs">
          <span className="text-[#047857]">
            <strong className="tnum">{stats.confirmadas}</strong> confirmadas
          </span>
          <span className="text-[#B45309]">
            <strong className="tnum">{stats.sinConfirmar}</strong> sin confirmar
          </span>
          <span className="text-[#0A4D68]">
            <strong className="tnum">{stats.atendidas}</strong> atendidas
          </span>
          <span className="text-[#BE123C]">
            <strong className="tnum">{stats.canceladas}</strong> canceladas
          </span>
        </div>
      </CardContent>
    </Card>
  );
}
