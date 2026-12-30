import { fireEvent, screen, waitFor } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { AxiosError } from 'axios';
import type { AxiosResponse } from 'axios';
import { api } from '@/lib/axios';
import { DetalleCitaModal } from '@/features/agenda/DetalleCitaModal';
import { useCitasDeLaAgenda } from '@/features/agenda/useCitasAgenda';
import { permisosDeCita } from '@/features/agenda/permisosDeCita';
import type { Cita } from '@/features/citas/citas.types';
import { renderConQueryClient } from '../../testUtils';

/**
 * Conducta de la Agenda contra el contrato real: la regla de la atención futura —no se ofrece
 * marcar ATENDIDA una cita que todavía no empieza—, los permisos de cada rol y el mensaje del
 * backend cuando rechaza el cambio (409), que se muestra tal cual en vez de inventar uno.
 */

const HACE_UNA_HORA = new Date(Date.now() - 60 * 60 * 1000).toISOString();
const DENTRO_DE_UNA_HORA = new Date(Date.now() + 60 * 60 * 1000).toISOString();

const NOMBRES = { paciente: 'Ana López', medico: 'Dra. Elena Ruiz', consultorio: '101' };

function citaFalsa(cambios: Partial<Cita> = {}): Cita {
  return {
    id: 'apt-1',
    organizacionId: 'org-001',
    pacienteId: 'pac-001',
    medicoId: 'med-001',
    consultorioId: 'room-101',
    fechaHora: HACE_UNA_HORA,
    duracionMin: 30,
    estado: 'CONFIRMADA',
    motivo: 'Consulta general',
    motivoCancelacion: null,
    canceladaEn: null,
    canceladaPor: null,
    citaOrigenId: null,
    createdAt: new Date().toISOString(),
    ...cambios,
  };
}

function renderDetalle(cambios: Partial<Cita> = {}, rol: 'ADMIN' | 'MEDICO' | 'RECEPCIONISTA' = 'ADMIN') {
  const cita = citaFalsa(cambios);
  const alCancelar = { motivo: '', llamadas: 0 };
  const alVerExpediente = { cita: null as Cita | null, llamadas: 0 };

  renderConQueryClient(
    <DetalleCitaModal
      cita={cita}
      nombres={NOMBRES}
      permisos={permisosDeCita(rol)}
      canceladaPorDeLaSesion={rol === 'RECEPCIONISTA' ? 'RECEPCIONISTA' : 'ADMIN'}
      onClose={() => {}}
      onConfirmar={() => {}}
      onCancelar={(_cita, motivo) => {
        alCancelar.motivo = motivo;
        alCancelar.llamadas += 1;
      }}
      onMarcarAtendida={() => {}}
      onMarcarNoAsistio={() => {}}
      onReprogramar={() => {}}
      onVerExpediente={(cita) => {
        alVerExpediente.cita = cita;
        alVerExpediente.llamadas += 1;
      }}
    />,
  );

  return { cita, alCancelar, alVerExpediente };
}

describe('DetalleCitaModal · botón de expediente/ficha del paciente', () => {
  // Antes el botón solo mostraba un `alert()` de muestra y nunca hacía nada real: lo que pasa al
  // hacer clic (navegar, abrir la ficha del paciente en el sitio) lo decide la página que monta el
  // modal (igual que confirmar, cancelar, etc.), así que aquí solo se comprueba que el modal avisa
  // con la cita correcta, no qué hace la página con ese aviso.
  it('MEDICO ve "Expediente" y avisa con la cita al hacer clic', () => {
    const { cita, alVerExpediente } = renderDetalle({}, 'MEDICO');

    fireEvent.click(screen.getByRole('button', { name: 'Expediente' }));

    expect(alVerExpediente.llamadas).toBe(1);
    expect(alVerExpediente.cita).toEqual(cita);
  });

  // El backend niega a ADMIN y RECEPCIONISTA la lectura de notas de consulta (confidencialidad
  // clínica, NOM-004): el botón no puede prometerles el expediente clínico, así que para ellos
  // ofrece la ficha general del paciente en su lugar (AgendaPage la abre ahí mismo, sin navegar;
  // este modal solo avisa con la cita).
  it('ADMIN y RECEPCIONISTA ven "Ficha del paciente" en vez de "Expediente"', () => {
    const { cita, alVerExpediente } = renderDetalle({}, 'ADMIN');

    expect(screen.queryByRole('button', { name: 'Expediente' })).toBeNull();
    fireEvent.click(screen.getByRole('button', { name: 'Ficha del paciente' }));

    expect(alVerExpediente.llamadas).toBe(1);
    expect(alVerExpediente.cita).toEqual(cita);
  });
});

describe('DetalleCitaModal · la atención futura en la interfaz', () => {
  // RECEPCIONISTA: el único rol con los cuatro permisos a la vez (cambiar estado, reprogramar y
  // cancelar). ADMIN ya no gestiona citas directamente (solo registra ausencias, H18).
  it('no ofrece marcar atendida una cita que todavía no ha empezado', () => {
    renderDetalle({ fechaHora: DENTRO_DE_UNA_HORA, estado: 'CONFIRMADA' }, 'RECEPCIONISTA');

    expect(screen.queryByRole('button', { name: /Atendida/i })).toBeNull();
    expect(screen.queryByRole('button', { name: /No asistió/i })).toBeNull();
    // La cita sigue abierta: reprogramar y cancelar siguen disponibles para quien puede hacerlo.
    expect(screen.getByRole('button', { name: /Reprogramar/i })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Cancelar cita/i })).toBeInTheDocument();
  });

  it('ofrece marcar atendida una cita cuya hora de inicio ya pasó', () => {
    renderDetalle({ fechaHora: HACE_UNA_HORA, estado: 'CONFIRMADA' }, 'RECEPCIONISTA');

    expect(screen.getByRole('button', { name: /Atendida/i })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /No asistió/i })).toBeInTheDocument();
  });

  // El backend solo acepta ATENDIDA desde CONFIRMADA (nunca desde SIN_CONFIRMAR): una cita que
  // nadie confirmó a tiempo y cuya hora ya pasó no puede "atenderse" retroactivamente, aunque sí
  // registrarse como inasistencia. Ofrecer "Atendida" aquí garantizaba un 409 al hacer clic.
  it('no ofrece marcar atendida una cita sin confirmar cuya hora ya pasó, solo no asistió', () => {
    renderDetalle({ fechaHora: HACE_UNA_HORA, estado: 'SIN_CONFIRMAR' }, 'RECEPCIONISTA');

    expect(screen.queryByRole('button', { name: /Confirmar$/i })).toBeNull();
    expect(screen.queryByRole('button', { name: /Atendida/i })).toBeNull();
    expect(screen.getByRole('button', { name: /No asistió/i })).toBeInTheDocument();
  });

  // Revisión de la decisión 9 (2026-12-15): si recepción nunca confirma a tiempo, el MEDICO igual
  // puede registrar que atendió. Es la única excepción a la matriz, y solo para este rol.
  it('un MEDICO sí ofrece marcar atendida una cita sin confirmar cuya hora ya pasó', () => {
    renderDetalle({ fechaHora: HACE_UNA_HORA, estado: 'SIN_CONFIRMAR' }, 'MEDICO');

    expect(screen.queryByRole('button', { name: /Confirmar$/i })).toBeNull();
    expect(screen.getByRole('button', { name: /Atendida/i })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /No asistió/i })).toBeInTheDocument();
  });

  it('un MEDICO no ofrece marcar atendida una cita sin confirmar que todavía no empieza', () => {
    renderDetalle({ fechaHora: DENTRO_DE_UNA_HORA, estado: 'SIN_CONFIRMAR' }, 'MEDICO');

    expect(screen.queryByRole('button', { name: /Atendida/i })).toBeNull();
    expect(screen.queryByRole('button', { name: /No asistió/i })).toBeNull();
  });
});

describe('DetalleCitaModal · permisos del contrato', () => {
  it('un MEDICO registra la atención pero no cancela, reprograma ni confirma', () => {
    renderDetalle({ fechaHora: HACE_UNA_HORA, estado: 'CONFIRMADA' }, 'MEDICO');

    expect(screen.getByRole('button', { name: /Atendida/i })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /Cancelar cita/i })).toBeNull();
    expect(screen.queryByRole('button', { name: /Reprogramar/i })).toBeNull();
    expect(screen.queryByRole('button', { name: /Confirmar$/i })).toBeNull();
  });

  it('recepción confirma, cancela y reprograma', () => {
    renderDetalle({ fechaHora: DENTRO_DE_UNA_HORA, estado: 'SIN_CONFIRMAR' }, 'RECEPCIONISTA');

    expect(screen.getByRole('button', { name: /Confirmar$/i })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Cancelar cita/i })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Reprogramar/i })).toBeInTheDocument();
  });

  // ADMIN opera el negocio y registra ausencias de médico (H18), no agenda pacientes: aunque el
  // backend (SecurityConfig) lo autoriza igual que a RECEPCIONISTA, la pantalla lo deja en solo
  // lectura sobre las citas a propósito.
  it('ADMIN solo consulta: no confirma, cancela, reprograma ni cambia el estado', () => {
    renderDetalle({ fechaHora: HACE_UNA_HORA, estado: 'SIN_CONFIRMAR' }, 'ADMIN');

    expect(screen.queryByRole('button', { name: /Confirmar$/i })).toBeNull();
    expect(screen.queryByRole('button', { name: /Cancelar cita/i })).toBeNull();
    expect(screen.queryByRole('button', { name: /Reprogramar/i })).toBeNull();
    expect(screen.queryByRole('button', { name: /Atendida/i })).toBeNull();
    expect(screen.queryByRole('button', { name: /No asistió/i })).toBeNull();
  });
});

describe('DetalleCitaModal · quién canceló', () => {
  it('anuncia la categoría del rol de la sesión, con RECEPCIONISTA', () => {
    const { alCancelar } = renderDetalle({ fechaHora: DENTRO_DE_UNA_HORA }, 'RECEPCIONISTA');

    fireEvent.click(screen.getByRole('button', { name: /Cancelar cita/i }));

    expect(screen.getByText(/cancelada por recepción/i)).toBeInTheDocument();

    const motivo = screen.getByRole('textbox');
    fireEvent.change(motivo, { target: { value: 'La paciente pidió moverla' } });
    fireEvent.click(screen.getByRole('button', { name: /Confirmar cancelación/i }));

    expect(alCancelar.llamadas).toBe(1);
    expect(alCancelar.motivo).toBe('La paciente pidió moverla');
  });

  it('muestra la categoría que guardó el servidor en una cita cancelada', () => {
    renderDetalle({
      estado: 'CANCELADA',
      motivoCancelacion: 'La paciente reprogramó por viaje',
      canceladaPor: 'RECEPCIONISTA',
      canceladaEn: HACE_UNA_HORA,
    });

    expect(screen.getByText('La paciente reprogramó por viaje')).toBeInTheDocument();
    expect(screen.getByText(/cancelada por recepción/i)).toBeInTheDocument();
  });
});

/** Sonda de la mutación: el mensaje del 409 tiene que llegar a la pantalla sin traducción. */
function SondaDelCambioDeEstado() {
  const agenda = useCitasDeLaAgenda({
    organizacionId: 'org-001',
    medicoIds: ['med-001'],
    desde: '2026-01-01T00:00:00.000Z',
    hasta: '2026-01-02T00:00:00.000Z',
  });

  return (
    <div>
      <button type="button" onClick={() => void agenda.cambiarEstado('apt-1', 'ATENDIDA')}>
        Marcar atendida
      </button>
      {agenda.aviso && <p role="status">{agenda.aviso.mensaje}</p>}
    </div>
  );
}

describe('useCitasDeLaAgenda · el 409 del backend se muestra tal cual', () => {
  const MENSAJE_DEL_BACKEND =
    'La cita no puede marcarse ATENDIDA en 2026-12-15T10:30-06:00: todavía no ha empezado. ' +
    'Marca la atención cuando haya pasado su hora de inicio';

  let consola: ReturnType<typeof vi.spyOn> | null = null;

  beforeEach(() => {
    // Sin esto, el interceptor de mocks (activo por defecto en las pruebas, `.env` trae
    // `VITE_USE_MOCKS=true`) reescribe `config.adapter` en cada petición e ignora por completo el
    // adaptador de abajo: la ruta cae en el mock real, que no conoce 'apt-1' y responde 404.
    vi.stubEnv('VITE_USE_MOCKS', 'false');

    // El registro del error es parte de la conducta (y debe ser un resumen, no el error completo).
    consola = vi.spyOn(console, 'error').mockImplementation(() => {});

    api.defaults.adapter = async (config) => {
      if ((config.method ?? 'get').toLowerCase() === 'patch') {
        throw new AxiosError(
          'Request failed with status code 409',
          'ERR_BAD_REQUEST',
          config,
          undefined,
          {
            data: { codigo: 409, error: 'Conflict', mensaje: MENSAJE_DEL_BACKEND },
            status: 409,
            statusText: 'Conflict',
            headers: {},
            config,
          } as AxiosResponse,
        );
      }

      return { data: [], status: 200, statusText: 'OK', headers: {}, config } as AxiosResponse;
    };
  });

  afterEach(() => {
    vi.unstubAllEnvs();
    consola?.mockRestore();
    consola = null;
  });

  it('publica el mensaje del backend en el aviso de la pantalla', async () => {
    renderConQueryClient(<SondaDelCambioDeEstado />);

    fireEvent.click(screen.getByRole('button', { name: /Marcar atendida/i }));

    const aviso = await screen.findByRole('status');
    expect(aviso).toHaveTextContent(MENSAJE_DEL_BACKEND);
    await waitFor(() => expect(consola).toHaveBeenCalled());
  });
});
