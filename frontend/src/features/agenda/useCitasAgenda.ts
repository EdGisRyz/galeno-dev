import { useEffect, useState } from 'react';
import { api } from '@/lib/axios';
import { resumenDeErrorHttp } from '@/lib/apiError';
import type { Cita, CanceladaPor, EstadoCita } from '@/features/citas/citas.types';
import type { Consultorio } from '@/features/consultorios/consultorios.types';
import type { Medico } from '@/features/medicos/medicos.types';
import type { Paciente } from '@/features/pacientes/pacientes.types';
import type { NuevaCitaPayload } from './NuevaCitaModal';
import type { NuevoHorarioCita } from './ReprogramarCitaModal';

// `duracionConsultaMin` no existe en `MedicoResponse`: es un atajo mock-only (ver mockData.ts)
// para sugerir la duración de la cita al elegir médico, mientras Citas no tenga contrato real.
export type MedicoConDuracionSugerida = Medico & { duracionConsultaMin?: number };

/**
 * Datos y mutaciones de la Agenda (citas, médicos, pacientes, consultorios): todo lo que habla
 * con `/citas` directamente, para que `AgendaPage` se quede solo con la orquestación de la
 * pantalla (filtros, selección de rango, qué modal está abierto).
 */
export function useCitasAgenda(rutaPacientes: string | null, esMedico: boolean) {
  const [appointments, setAppointments] = useState<Cita[]>([]);
  const [doctors, setDoctors] = useState<MedicoConDuracionSugerida[]>([]);
  const [patients, setPatients] = useState<Paciente[]>([]);
  const [clinicRooms, setClinicRooms] = useState<Consultorio[]>([]);
  const [isLoading, setIsLoading] = useState(true);
  const [alertNotice, setAlertNotice] = useState<string | null>(null);

  const avisar = (mensaje: string) => {
    setAlertNotice(mensaje);
    setTimeout(() => setAlertNotice(null), 3500);
  };

  const loadData = (ruta: string | null) => {
    return Promise.all([
      api.get<Cita[]>('/citas'),
      api.get<MedicoConDuracionSugerida[]>('/medicos'),
      // Sin organización de la sesión no se pide el directorio: no se inventa un tenant ni se
      // llama a la colección plana, que el backend ya no expone.
      ruta ? api.get<Paciente[]>(ruta) : null,
      api.get<Consultorio[]>('/consultorios'),
    ])
      .then(([aptRes, docRes, patRes, roomRes]) => {
        setAppointments(aptRes.data);
        setDoctors(docRes.data);
        setPatients(patRes ? patRes.data : []);
        setClinicRooms(roomRes.data);
      })
      .catch((err) => {
        console.error('Error al cargar agenda médica:', resumenDeErrorHttp(err));
      })
      .finally(() => {
        setIsLoading(false);
      });
  };

  // Refresco manual (botón "Actualizar"): aquí sí mostramos el loader de inmediato
  const handleRefresh = () => {
    setIsLoading(true);
    loadData(rutaPacientes);
  };

  useEffect(() => {
    loadData(rutaPacientes);
  }, [rutaPacientes]);

  // Actualizar estado de cita (H24: Confirmar, Atendida, No asistió; H23: Cancelar con motivo y
  // quién la solicitó). `canceladaPor` lo decide quien cancela en el modal —normalmente el
  // paciente pidiéndolo por teléfono, no quien opera el sistema— y solo se usa cuando el estado
  // nuevo es CANCELADA; para los demás estados cae en un valor por rol, que el mock ignora.
  /** `true` si la actualización terminó bien: el llamador solo cierra su modal en ese caso, igual
   *  que antes de que estas mutaciones vivieran en este hook. */
  const handleUpdateStatus = async (
    aptId: string,
    newStatus: EstadoCita,
    motivoCancelacion?: string,
    canceladaPor?: CanceladaPor,
  ): Promise<boolean> => {
    try {
      const motivoActualizado =
        newStatus === 'CANCELADA' && motivoCancelacion
          ? `${appointments.find((a) => a.id === aptId)?.motivo ?? ''} — Cancelada: ${motivoCancelacion}`.trim()
          : undefined;

      await api.patch(`/citas/${aptId}/estado`, {
        estado: newStatus,
        cancelada_por: canceladaPor ?? (esMedico ? 'MEDICO' : 'ADMIN'),
        ...(motivoActualizado ? { motivo: motivoActualizado } : {}),
      });
      setAppointments((prev) =>
        prev.map((a) =>
          a.id === aptId
            ? { ...a, estado: newStatus, ...(motivoActualizado ? { motivo: motivoActualizado } : {}) }
            : a,
        ),
      );
      avisar(`Cita actualizada exitosamente a estado: ${newStatus}`);
      return true;
    } catch (err) {
      console.error('Error al actualizar cita:', resumenDeErrorHttp(err));
      return false;
    }
  };

  // Crear nueva cita desde el modal (alta por clic en el calendario)
  const handleCreateAppointment = async (payload: NuevaCitaPayload): Promise<boolean> => {
    try {
      const res = await api.post<Cita>('/citas', payload);
      setAppointments((prev) => [res.data, ...prev]);
      avisar('¡Nueva cita médica agendada correctamente!');
      return true;
    } catch (err) {
      console.error('Error al crear cita:', resumenDeErrorHttp(err));
      return false;
    }
  };

  // H22: reprogramar deja la cita original marcada REAGENDADA —conserva su horario anterior tal
  // cual, sin tocarlo— y crea una cita nueva en el horario elegido, con el mismo paciente/médico.
  const handleReprogramar = async (citaOriginal: Cita, nuevoHorario: NuevoHorarioCita): Promise<boolean> => {
    try {
      await api.patch(`/citas/${citaOriginal.id}/estado`, {
        estado: 'REAGENDADA',
        cancelada_por: esMedico ? 'MEDICO' : 'ADMIN',
      });
      const res = await api.post<Cita>('/citas', {
        paciente_id: citaOriginal.paciente_id,
        medico_id: citaOriginal.medico_id,
        consultorio_id: nuevoHorario.consultorioId,
        fecha_hora: nuevoHorario.fechaHoraIso,
        duracion_min: nuevoHorario.duracionMin,
        motivo: citaOriginal.motivo,
      });
      setAppointments((prev) => [
        res.data,
        ...prev.map((a) => (a.id === citaOriginal.id ? { ...a, estado: 'REAGENDADA' as const } : a)),
      ]);
      avisar('Cita reprogramada correctamente.');
      return true;
    } catch (err) {
      console.error('Error al reprogramar cita:', resumenDeErrorHttp(err));
      return false;
    }
  };

  return {
    appointments,
    doctors,
    patients,
    clinicRooms,
    isLoading,
    alertNotice,
    handleRefresh,
    handleUpdateStatus,
    handleCreateAppointment,
    handleReprogramar,
  };
}
