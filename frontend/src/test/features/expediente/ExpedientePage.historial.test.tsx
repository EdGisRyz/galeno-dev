import { fireEvent, screen, waitFor, within } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { AxiosResponse } from 'axios';
import { api } from '@/lib/axios';
import { ExpedientePage } from '@/features/expediente/ExpedientePage';
import type { Cita } from '@/features/citas/citas.types';
import type { NotaConsulta } from '@/features/expediente/expediente.types';
import type { Paciente } from '@/features/pacientes/pacientes.types';
import { useAuthStore } from '@/store/auth.store';
import { renderConQueryClient } from '@/test/testUtils';

/**
 * F8 · la lectura del historial por paciente, tal como la pide la pantalla.
 *
 * El contrato del historial no admite una lectura «completa»: `desde` y `hasta` son obligatorios y
 * viajan como parámetros de consulta. Esto es lo que ninguna otra prueba fija —`NotasPanel` simula
 * el servicio y las pestañas solo miran si el fallo de una lectura vacía a las demás—, y fue justo
 * lo que se rompió cuando las tres lecturas iban en un `Promise.all`: si el historial pedía mal el
 * rango, la pestaña quedaba vacía sin que nada avisara.
 *
 * Se congelan solo las fechas (`toFake: ['Date']`, sin tocar los temporizadores) para que el tramo
 * que calcula la página sea determinista y se pueda afirmar **literal**, sin usar la propia función
 * de producción como oráculo: cinco años de historial, con el `hasta` en mañana para que entre la
 * nota recién escrita.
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

const AHORA = new Date('2026-03-10T15:00:00.000Z');

const ORGANIZACION_ID = 'org-001';
const MEDICO_ID = 'med-0001';
const PACIENTE_ID = 'pac-0001';

const RUTA_PACIENTES = `/organizaciones/${ORGANIZACION_ID}/pacientes?incluirInactivos=true`;
const RUTA_MEDICOS = `/organizaciones/${ORGANIZACION_ID}/medicos?incluirInactivos=true`;
const RUTA_ORGANIZACION = `/organizaciones/${ORGANIZACION_ID}`;
const RUTA_HISTORIAL = `/pacientes/${PACIENTE_ID}/notas`;
const RUTA_AGENDA = `/medicos/${MEDICO_ID}/citas`;

/** [hace cinco años, mañana), en ISO: el tramo que exige el contrato del historial. */
const RANGO_ESPERADO = {
  desde: '2021-03-11T15:00:00.000Z',
  hasta: '2026-03-11T15:00:00.000Z',
};

const PACIENTE: Paciente = {
  id: PACIENTE_ID,
  organizacionId: ORGANIZACION_ID,
  nombre: 'María del Carmen Sánchez',
  telefono: '951-234-5678',
  fechaNacimiento: '1988-05-14',
  sexo: 'F',
  email: 'carmen.sanchez@email.com',
  notas: null,
  activo: true,
  createdAt: '2026-02-10T10:00:00.000Z',
  curp: 'SAGC880514MOCMRL09',
  ocupacion: null,
  domicilio: null,
  nombreResponsable: null,
  telefonoResponsable: null,
  parentesco: null,
};

const NOTA: NotaConsulta = {
  id: 'nota-0001',
  citaId: 'apt-0001',
  pacienteId: PACIENTE_ID,
  autorId: 'usr-doc-1',
  autorNombre: 'Dra. Elena Ruiz',
  contenido: 'Control de presión arterial en consulta.',
  tallaCm: null,
  pesoKg: null,
  temperaturaC: null,
  taSistolica: null,
  taDiastolica: null,
  frecuenciaCardiaca: null,
  frecuenciaRespiratoria: null,
  diagnosticoCie10: null,
  diagnosticoCie10Descripcion: null,
  diagnosticoTexto: 'Hipertensión arterial sistémica',
  tratamiento: 'Control en dos semanas.',
  cerradaEn: '2026-03-10T17:00:00.000Z',
  correccionDe: null,
  createdAt: '2026-03-10T16:30:00.000Z',
};

function respuestaCon<T>(data: T): AxiosResponse<T> {
  return { data } as AxiosResponse<T>;
}

/** Rechazo HTTP con la forma que lee `mensajeDelBackend`. */
function rechazoHttp(estado: number, mensaje: string): Error {
  return Object.assign(new Error(`Request failed with status code ${estado}`), {
    config: { method: 'get', url: RUTA_HISTORIAL },
    response: { status: estado, data: { codigo: estado, error: 'Service Unavailable', mensaje } },
  });
}

/** Directorio de la pantalla; cada prueba decide qué responde el historial del paciente. */
function responderDirectorio(historial: () => Promise<AxiosResponse<NotaConsulta[]>>) {
  getMock.mockImplementation((url) => {
    if (url === RUTA_HISTORIAL) return historial();
    if (url === RUTA_PACIENTES) return Promise.resolve(respuestaCon<Paciente[]>([PACIENTE]));
    if (url === RUTA_MEDICOS) {
      return Promise.resolve(
        respuestaCon([
          {
            id: MEDICO_ID,
            organizacionId: ORGANIZACION_ID,
            consultorioId: 'con-0001',
            nombre: 'Dra. Elena Ruiz Morales',
            especialidad: 'Medicina General',
            cedula: 'CED-10928374',
            telefono: '951-111-2233',
            tarifaBase: 500,
            activo: true,
          },
        ]),
      );
    }
    if (url === RUTA_ORGANIZACION) {
      return Promise.resolve(
        respuestaCon({
          id: ORGANIZACION_ID,
          nombre: 'Clínica San Rafael',
          plan: 'CLINICA',
          activo: true,
          createdAt: '2026-01-01T00:00:00.000Z',
        }),
      );
    }
    if (url === RUTA_AGENDA) return Promise.resolve(respuestaCon<Cita[]>([]));
    return Promise.reject(new Error(`URL inesperada: ${url}`));
  });
}

/** La petición del historial tal como salió: sin esto no se puede afirmar el rango. */
function peticionDelHistorial() {
  const llamada = getMock.mock.calls.find(([url]) => url === RUTA_HISTORIAL);
  expect(llamada).toBeDefined();
  return llamada as unknown as [string, { params: Record<string, string> }];
}

beforeEach(() => {
  // Solo las fechas: `waitFor` sigue usando los temporizadores reales.
  vi.useFakeTimers({ toFake: ['Date'] });
  vi.setSystemTime(AHORA);

  useAuthStore.setState({
    accessToken: null,
    user: {
      id: 'usr-doc-1',
      email: 'dra.elena@sanrafael.com',
      role: 'MEDICO',
      tenantId: ORGANIZACION_ID,
      medicoId: MEDICO_ID,
    },
    isAuthenticated: true,
    inicializando: false,
    tenantSlug: ORGANIZACION_ID,
    lastActivity: Date.now(),
    showInactivityWarning: false,
  });
});

afterEach(() => {
  vi.useRealTimers();
});

async function elegirPaciente() {
  const selector = await screen.findByLabelText('Paciente');
  await waitFor(() =>
    expect(within(selector).getByRole('option', { name: PACIENTE.nombre })).toBeInTheDocument(),
  );
  fireEvent.change(selector, { target: { value: PACIENTE_ID } });
}

/** El historial vive en "Consultas Anteriores": la pestaña por defecto es "Consulta". */
async function irAConsultasAnteriores() {
  fireEvent.click(await screen.findByRole('button', { name: 'Consultas Anteriores' }));
}

describe('ExpedientePage · lectura del historial por paciente', () => {
  it('pide GET /pacientes/{id}/notas con el tramo del historial en params', async () => {
    responderDirectorio(() => Promise.resolve(respuestaCon([NOTA])));

    renderConQueryClient(<MemoryRouter><ExpedientePage /></MemoryRouter>);
    await elegirPaciente();
    await irAConsultasAnteriores();

    expect(await screen.findByText(NOTA.contenido)).toBeInTheDocument();

    const [ruta, config] = peticionDelHistorial();
    expect(ruta).toBe(RUTA_HISTORIAL);
    // El rango va en `params` (axios codifica el `+` del desplazamiento) y son solo esos dos.
    expect(config.params).toEqual(RANGO_ESPERADO);
  });

  it('oculta «Corregir» en una nota cerrada de otro médico y lo conserva en la propia', async () => {
    const notaAjena: NotaConsulta = {
      ...NOTA,
      id: 'nota-ajena',
      contenido: 'Nota cerrada de otra atención médica.',
      medicoId: 'med-0002',
    };
    responderDirectorio(() => Promise.resolve(respuestaCon([notaAjena])));

    const ajena = renderConQueryClient(<MemoryRouter><ExpedientePage /></MemoryRouter>);
    await elegirPaciente();
    await irAConsultasAnteriores();
    expect(await screen.findByText(notaAjena.contenido)).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /^Corregir$/i })).toBeNull();
    ajena.unmount();

    const notaPropia: NotaConsulta = {
      ...NOTA,
      id: 'nota-propia',
      contenido: 'Nota cerrada de la sesión.',
      medicoId: MEDICO_ID,
    };
    responderDirectorio(() => Promise.resolve(respuestaCon([notaPropia])));

    renderConQueryClient(<MemoryRouter><ExpedientePage /></MemoryRouter>);
    await elegirPaciente();
    await irAConsultasAnteriores();
    expect(await screen.findByText(notaPropia.contenido)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /^Corregir$/i })).toBeInTheDocument();
  });

  it('oculta «Cerrar nota» en un borrador de otro médico y lo conserva en el propio', async () => {
    const borradorAjeno: NotaConsulta = {
      ...NOTA,
      id: 'borrador-ajeno',
      contenido: 'Borrador de otra atención médica.',
      cerradaEn: null,
      medicoId: 'med-0002',
    };
    responderDirectorio(() => Promise.resolve(respuestaCon([borradorAjeno])));

    const ajena = renderConQueryClient(<MemoryRouter><ExpedientePage /></MemoryRouter>);
    await elegirPaciente();
    await irAConsultasAnteriores();
    expect(await screen.findByText(borradorAjeno.contenido)).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /Cerrar nota/i })).toBeNull();
    ajena.unmount();

    const borradorPropio: NotaConsulta = {
      ...NOTA,
      id: 'borrador-propio',
      contenido: 'Borrador de la sesión.',
      cerradaEn: null,
      medicoId: MEDICO_ID,
    };
    responderDirectorio(() => Promise.resolve(respuestaCon([borradorPropio])));

    renderConQueryClient(<MemoryRouter><ExpedientePage /></MemoryRouter>);
    await elegirPaciente();
    await irAConsultasAnteriores();
    expect(await screen.findByText(borradorPropio.contenido)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Cerrar nota/i })).toBeInTheDocument();
  });

  it('si la nota no trae medicoId, mantiene las acciones de escritura como antes', async () => {
    responderDirectorio(() => Promise.resolve(respuestaCon([NOTA])));

    renderConQueryClient(<MemoryRouter><ExpedientePage /></MemoryRouter>);
    await elegirPaciente();
    await irAConsultasAnteriores();
    expect(await screen.findByText(NOTA.contenido)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /^Corregir$/i })).toBeInTheDocument();
  });

  it('si la lectura del historial falla, muestra el mensaje del backend', async () => {
    responderDirectorio(() =>
      Promise.reject(rechazoHttp(503, 'El expediente del paciente no está disponible.')),
    );

    renderConQueryClient(<MemoryRouter><ExpedientePage /></MemoryRouter>);
    await elegirPaciente();
    await irAConsultasAnteriores();

    // El mensaje del backend, no el texto genérico de la pantalla.
    expect(
      await screen.findByText('El expediente del paciente no está disponible.'),
    ).toBeInTheDocument();
    expect(
      screen.queryByText(/No fue posible obtener las notas de este paciente/i),
    ).toBeNull();

    // La lectura se intentó con el contrato correcto: el fallo es del servicio, no del rango.
    const [, config] = peticionDelHistorial();
    expect(config.params).toEqual(RANGO_ESPERADO);
  });
});
