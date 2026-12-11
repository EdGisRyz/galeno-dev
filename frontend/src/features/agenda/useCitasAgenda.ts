// Datos y mutaciones de la Agenda.
//
// Tres piezas, cada una con un dueño claro:
//   - el directorio (médicos, pacientes, consultorios) que la pantalla necesita para nombrar y
//     filtrar, leído de las colecciones de la organización de la sesión;
//   - las citas, por el contrato real: la agenda es POR médico y POR rango, así que un MEDICO lee
//     solo la suya y los roles administrativos leen la de cada médico del directorio
//     (`useAgendasDeMedicos`, en `citas.queries.ts`);
//   - las cuatro mutaciones del contrato (alta, estado, cancelación y reprogramación), que viven en
//     esos mismos hooks para que la pantalla solo reciba un veredicto y un mensaje.
//
// Aquí no se resuelven nombres ni se reordena nada: eso es de la pantalla (`nombresDeCita.ts`).

import { useCallback, useEffect, useRef, useState } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { mensajeDelBackend, resumenDeErrorHttp } from '@/lib/apiError';
import type {
  AltaDeCitaRequest,
  CambioDeEstadoDeCitaRequest,
  CancelacionDeCitaRequest,
  Cita,
  EstadoCita,
  ReprogramacionDeCitaRequest,
} from '@/features/citas/citas.types';
import {
  CLAVE_DE_AGENDA,
  useAgendasDeMedicos,
  useCambiarEstadoDeCita,
  useCancelarCita,
  useCrearCita,
  useReprogramarCita,
} from '@/features/citas/citas.queries';
import { consultoriosService } from '@/features/consultorios/consultorios.service';
import type { Consultorio } from '@/features/consultorios/consultorios.types';
import { medicosService } from '@/features/medicos/medicos.service';
import type { Medico } from '@/features/medicos/medicos.types';
import { pacientesService } from '@/features/pacientes/pacientes.service';
import type { Paciente } from '@/features/pacientes/pacientes.types';

/** Aviso de la pantalla: un éxito o el motivo que dio el backend, nunca un texto inventado. */
export interface AvisoDeLaAgenda {
  variante: 'success' | 'error';
  mensaje: string;
}

const DURACION_DEL_AVISO_MS = 3500;

export interface DirectorioDeLaAgenda {
  doctors: Medico[];
  patients: Paciente[];
  clinicRooms: Consultorio[];
  isLoading: boolean;
  recargar: () => void;
}

/**
 * Directorio de la Agenda: médicos, pacientes y consultorios de la organización de la sesión.
 *
 * Las tres colecciones cuelgan de la organización (el backend ya no expone las planas) y piden las
 * bajas incluidas: una cita de la semana pasada puede apuntar a un médico o a un consultorio que ya
 * no está activo, y sin su fila la agenda no podría nombrarlo.
 */
export function useDirectorioDeLaAgenda(organizacionId: string): DirectorioDeLaAgenda {
  const [doctors, setDoctors] = useState<Medico[]>([]);
  const [patients, setPatients] = useState<Paciente[]>([]);
  const [clinicRooms, setClinicRooms] = useState<Consultorio[]>([]);
  const [isLoading, setIsLoading] = useState(true);

  const cargar = useCallback((organizacion: string) => {
    return Promise.all([
      // Sin organización de la sesión no se pide el directorio: no se inventa un tenant ni se
      // llama a la colección plana, que el backend ya no expone.
      organizacion
        ? medicosService.listarPorOrganizacion(`/organizaciones/${organizacion}/medicos`)
        : Promise.resolve<Medico[]>([]),
      organizacion
        ? pacientesService.listarPorOrganizacion(`/organizaciones/${organizacion}/pacientes`)
        : Promise.resolve<Paciente[]>([]),
      organizacion
        ? consultoriosService.listarPorOrganizacion(`/organizaciones/${organizacion}/consultorios`)
        : Promise.resolve<Consultorio[]>([]),
    ])
      .then(([medicos, pacientes, consultorios]) => {
        setDoctors(medicos);
        setPatients(pacientes);
        setClinicRooms(consultorios);
      })
      .catch((err) => {
        console.error('Error al cargar la agenda médica:', resumenDeErrorHttp(err));
      })
      .finally(() => {
        setIsLoading(false);
      });
  }, []);

  useEffect(() => {
    void cargar(organizacionId);
  }, [cargar, organizacionId]);

  // El botón "Actualizar" sí muestra el loader de inmediato: es un manejador de evento, no el
  // efecto de arranque.
  const recargar = useCallback(() => {
    setIsLoading(true);
    void cargar(organizacionId);
  }, [cargar, organizacionId]);

  return { doctors, patients, clinicRooms, isLoading, recargar };
}

export interface CitasDeLaAgendaParams {
  organizacionId: string;
  /** Agendas a leer: la propia si la sesión es de un MEDICO, la del directorio si no. */
  medicoIds: string[];
  /** Extremos del tramo visible del calendario, en ISO. El contrato exige los dos. */
  desde: string;
  hasta: string;
}

export interface CitasDeLaAgenda {
  citas: Cita[];
  isLoading: boolean;
  aviso: AvisoDeLaAgenda | null;
  refrescar: () => void;
  crearCita: (payload: AltaDeCitaRequest) => Promise<boolean>;
  cambiarEstado: (citaId: string, estado: EstadoCita) => Promise<boolean>;
  cancelarCita: (citaId: string, motivo: string) => Promise<boolean>;
  reprogramarCita: (citaId: string, payload: ReprogramacionDeCitaRequest) => Promise<boolean>;
}

/**
 * Citas de la Agenda y sus cuatro mutaciones.
 *
 * Cada mutación devuelve `true` solo si el backend aceptó el cambio: el llamador cierra su modal
 * en ese caso y, si no, la pantalla ya está mostrando el motivo que dio el servidor (un 409 por
 * marcar atendida una cita que todavía no empieza, por ejemplo).
 */
export function useCitasDeLaAgenda({
  organizacionId,
  medicoIds,
  desde,
  hasta,
}: CitasDeLaAgendaParams): CitasDeLaAgenda {
  const queryClient = useQueryClient();
  const agendas = useAgendasDeMedicos(medicoIds, desde, hasta);
  const crear = useCrearCita(organizacionId || null);
  const cambiarEstadoMutation = useCambiarEstadoDeCita();
  const cancelarMutation = useCancelarCita();
  const reprogramarMutation = useReprogramarCita();

  const [aviso, setAviso] = useState<AvisoDeLaAgenda | null>(null);
  const temporizador = useRef<number | null>(null);

  const avisar = useCallback(
    (mensaje: string, variante: AvisoDeLaAgenda['variante'] = 'success') => {
      setAviso({ variante, mensaje });
      if (temporizador.current !== null) window.clearTimeout(temporizador.current);
      temporizador.current = window.setTimeout(() => setAviso(null), DURACION_DEL_AVISO_MS);
    },
    [],
  );

  // Al desmontar no se deja un temporizador vivo que intente escribir estado de un componente que
  // ya no está.
  useEffect(
    () => () => {
      if (temporizador.current !== null) window.clearTimeout(temporizador.current);
    },
    [],
  );

  const refrescar = useCallback(() => {
    void queryClient.invalidateQueries({ queryKey: CLAVE_DE_AGENDA });
  }, [queryClient]);

  const crearCita = async (payload: AltaDeCitaRequest): Promise<boolean> => {
    try {
      await crear.mutateAsync(payload);
      avisar('¡Nueva cita médica agendada correctamente!');
      return true;
    } catch (err) {
      console.error('Error al crear cita:', resumenDeErrorHttp(err));
      avisar(mensajeDelBackend(err, 'No se pudo agendar la cita.'), 'error');
      return false;
    }
  };

  const cambiarEstado = async (citaId: string, estado: EstadoCita): Promise<boolean> => {
    const payload: CambioDeEstadoDeCitaRequest = { estado };
    try {
      await cambiarEstadoMutation.mutateAsync({ id: citaId, payload });
      avisar(`Cita actualizada exitosamente a estado: ${estado}`);
      return true;
    } catch (err) {
      console.error('Error al actualizar cita:', resumenDeErrorHttp(err));
      avisar(mensajeDelBackend(err, `No se pudo cambiar el estado de la cita a ${estado}.`), 'error');
      return false;
    }
  };

  const cancelarCita = async (citaId: string, motivo: string): Promise<boolean> => {
    const payload: CancelacionDeCitaRequest = { motivo };
    try {
      await cancelarMutation.mutateAsync({ id: citaId, payload });
      avisar('Cita cancelada correctamente.');
      return true;
    } catch (err) {
      console.error('Error al cancelar cita:', resumenDeErrorHttp(err));
      avisar(mensajeDelBackend(err, 'No se pudo cancelar la cita.'), 'error');
      return false;
    }
  };

  const reprogramarCita = async (
    citaId: string,
    payload: ReprogramacionDeCitaRequest,
  ): Promise<boolean> => {
    try {
      await reprogramarMutation.mutateAsync({ id: citaId, payload });
      avisar('Cita reprogramada correctamente.');
      return true;
    } catch (err) {
      console.error('Error al reprogramar cita:', resumenDeErrorHttp(err));
      avisar(mensajeDelBackend(err, 'No se pudo reprogramar la cita.'), 'error');
      return false;
    }
  };

  return {
    citas: agendas.citas,
    isLoading: agendas.isLoading,
    aviso,
    refrescar,
    crearCita,
    cambiarEstado,
    cancelarCita,
    reprogramarCita,
  };
}
