import { fireEvent, screen, waitFor } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import type { AxiosResponse } from 'axios';
import { api } from '@/lib/axios';
import { AusenciasPanel } from '@/features/medicos/AusenciasPanel';
import type { Cita } from '@/features/citas/citas.types';
import type { Medico } from '@/features/medicos/medicos.types';
import { renderConQueryClient } from '@/test/testUtils';

/**
 * El aviso de solapamiento del panel de ausencias pide la agenda POR médico y rango, que es lo
 * único que expone el contrato: `GET /citas` —la colección plana— ya no existe y su `.catch`
 * vacío hacía que el aviso desapareciera sin decir nada. Aquí se fija la ruta consultada, el rango
 * que viaja, el aviso cuando hay citas y el error visible cuando el backend rechaza.
 */

vi.mock('@/lib/axios', () => ({
  api: {
    get: vi.fn(),
    post: vi.fn(),
    put: vi.fn(),
    patch: vi.fn(),
    delete: vi.fn(),
  },
  // El store conecta el cliente HTTP al cargarse; aquí no hay red que conectar.
  conectarSesionHttp: vi.fn(),
}));

const getMock = vi.mocked(api.get);

const ORGANIZACION_ID = 'org-001';
const MEDICO: Medico = {
  id: 'med-0001',
  organizacionId: ORGANIZACION_ID,
  consultorioId: 'con-0001',
  nombre: 'Médico de prueba',
  especialidad: 'General',
  cedula: '1234567',
  telefono: '5551234567',
  tarifaBase: 500,
  activo: true,
};

const RUTA_AGENDA = `/medicos/${MEDICO.id}/citas`;

/** El rango de la ausencia del 10 al 12 de marzo, en el ISO que exige el contrato: [10, 13). */
const INICIO_LOCAL = new Date(2026, 2, 10);
const FIN_LOCAL = new Date(2026, 2, 13);
const DESDE_ESPERADO = INICIO_LOCAL.toISOString();
const HASTA_ESPERADO = FIN_LOCAL.toISOString();

const CITA_BASE: Cita = {
  id: 'apt-0001',
  organizacionId: ORGANIZACION_ID,
  pacienteId: 'pac-0001',
  medicoId: MEDICO.id,
  consultorioId: MEDICO.consultorioId,
  fechaHora: new Date(2026, 2, 11, 9, 0).toISOString(),
  duracionMin: 30,
  estado: 'CONFIRMADA',
  motivo: 'Consulta',
  motivoCancelacion: null,
  canceladaEn: null,
  canceladaPor: null,
  citaOrigenId: null,
  createdAt: '2026-03-01T10:00:00.000Z',
};

function respuestaCon<T>(data: T): AxiosResponse<T> {
  return { data } as AxiosResponse<T>;
}

/** Rechazo con la forma que leen `resumenDeErrorHttp` y `mensajeDelBackend`. */
function rechazoHttp(estado: number, mensaje: string): Error {
  return Object.assign(new Error(`Request failed with status code ${estado}`), {
    config: { method: 'get', url: RUTA_AGENDA },
    response: { status: estado, data: { codigo: estado, error: 'Service Unavailable', mensaje } },
  });
}

function cargarAgenda(citas: Cita[]) {
  getMock.mockImplementation((url: string) => {
    if (url === RUTA_AGENDA) return Promise.resolve(respuestaCon(citas));
    return Promise.reject(new Error(`URL inesperada: ${url}`));
  });
}

/** Escribe el rango en el formulario, como lo haría quien captura la ausencia. */
function escribirRango(inicio: string, fin: string) {
  fireEvent.change(screen.getByLabelText(/fecha de inicio/i), { target: { value: inicio } });
  fireEvent.change(screen.getByLabelText(/fecha de fin/i), { target: { value: fin } });
}

/** Parámetros de rango de cada llamada a la agenda. */
function rangosPedidos(): Array<{ desde?: string; hasta?: string }> {
  return getMock.mock.calls
    .filter(([url]) => url === RUTA_AGENDA)
    .map(([, config]) => (config as { params?: { desde?: string; hasta?: string } }).params ?? {});
}

beforeEach(() => {
  getMock.mockReset();
  vi.mocked(api.post).mockReset();
  // Los fallos se registran en consola a propósito (resumen sin secretos): se silencia la salida.
  vi.spyOn(console, 'error').mockImplementation(() => {});
});

describe('AusenciasPanel · aviso de solapamiento contra el contrato de agenda', () => {
  it('pide la agenda del médico en el rango de la ausencia y nunca la colección /citas', async () => {
    cargarAgenda([CITA_BASE]);

    renderConQueryClient(<AusenciasPanel medico={MEDICO} />);
    escribirRango('2026-03-10', '2026-03-12');

    await waitFor(() =>
      expect(getMock).toHaveBeenCalledWith(RUTA_AGENDA, {
        params: { desde: DESDE_ESPERADO, hasta: HASTA_ESPERADO },
      }),
    );

    const rutas = getMock.mock.calls.map(([url]) => url);
    expect(rutas).not.toContain('/citas');
  });

  it('avisa cuando el rango tiene citas y no cuenta las canceladas', async () => {
    cargarAgenda([
      CITA_BASE,
      { ...CITA_BASE, id: 'apt-0002', fechaHora: new Date(2026, 2, 12, 8, 0).toISOString() },
      {
        ...CITA_BASE,
        id: 'apt-0003',
        estado: 'CANCELADA',
        motivoCancelacion: 'El paciente no asistió',
      },
    ]);

    renderConQueryClient(<AusenciasPanel medico={MEDICO} />);
    escribirRango('2026-03-10', '2026-03-12');

    expect(
      await screen.findByText(/hay 2 citas programadas en este rango de fechas/i),
    ).toBeInTheDocument();
  });

  it('muestra el mensaje del backend cuando la agenda no se puede consultar', async () => {
    const MENSAJE = 'La agenda del médico no está disponible en este momento.';
    getMock.mockImplementation((url: string) => {
      if (url === RUTA_AGENDA) return Promise.reject(rechazoHttp(503, MENSAJE));
      return Promise.reject(new Error(`URL inesperada: ${url}`));
    });

    renderConQueryClient(<AusenciasPanel medico={MEDICO} />);
    escribirRango('2026-03-10', '2026-03-12');

    expect(await screen.findByText(MENSAJE)).toBeInTheDocument();
  });

  it('no pide la agenda con un rango invertido y explica por qué', async () => {
    cargarAgenda([]);

    renderConQueryClient(<AusenciasPanel medico={MEDICO} />);
    escribirRango('2026-03-12', '2026-03-10');

    expect(await screen.findByText(/el rango de fechas no es válido/i)).toBeInTheDocument();
    // Ninguna petición sale con un rango invertido o vacío: el panel no pide nada que el backend
    // vaya a rechazar.
    for (const { desde, hasta } of rangosPedidos()) {
      expect(Date.parse(desde ?? '')).toBeLessThan(Date.parse(hasta ?? ''));
    }
  });

  it('no pide nada sin médico y explica por qué', async () => {
    renderConQueryClient(<AusenciasPanel medico={{ ...MEDICO, id: '' }} />);

    expect(await screen.findByText(/falta el médico/i)).toBeInTheDocument();
    expect(getMock).not.toHaveBeenCalled();
  });

  it('registra la ausencia igual cuando la agenda no responde', async () => {
    getMock.mockRejectedValue(rechazoHttp(500, 'Fallo interno'));

    renderConQueryClient(
      <AusenciasPanel medico={{ ...MEDICO, id: 'med-0002', nombre: 'Médico sin agenda' }} />,
    );

    fireEvent.click(screen.getByRole('button', { name: /registrar ausencia/i }));

    const registradas = await screen.findByLabelText(/ausencias registradas/i);
    expect(registradas).toHaveTextContent('Vacaciones');
  });
});
