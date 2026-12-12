import { fireEvent, screen, waitFor, within } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import type { AxiosResponse } from 'axios';
import { api } from '@/lib/axios';
import { ExpedientePage } from '@/features/expediente/ExpedientePage';
import type { Cita } from '@/features/citas/citas.types';
import type { Diagnostico, NotaConsulta } from '@/features/expediente/expediente.types';
import type { Paciente } from '@/features/pacientes/pacientes.types';
import { useAuthStore } from '@/store/auth.store';
import { renderConQueryClient } from '@/test/testUtils';

/**
 * F6 · las pestañas del expediente se cargan por separado.
 *
 * Antes las tres lecturas iban en un `Promise.all`: el fallo de una vaciaba las otras dos, y la
 * pantalla no distinguía «no hay diagnósticos» de «no se pudieron leer». Aquí se fija la conducta
 * contraria en las dos direcciones, más el corte entre lo real (notas de consulta) y lo que sigue
 * siendo demostración (CIE-10, diagnósticos, recetas), que se declara en su propia pestaña.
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
const MEDICO_ID = 'med-0001';
const PACIENTE_ID = 'pac-0001';

const RUTA_PACIENTES = `/organizaciones/${ORGANIZACION_ID}/pacientes?incluirInactivos=true`;
const RUTA_MEDICOS = `/organizaciones/${ORGANIZACION_ID}/medicos?incluirInactivos=true`;
const RUTA_ORGANIZACION = `/organizaciones/${ORGANIZACION_ID}`;
const RUTA_USUARIOS = `/organizaciones/${ORGANIZACION_ID}/usuarios`;
const RUTA_NOTAS = `/pacientes/${PACIENTE_ID}/notas`;
const RUTA_AGENDA = `/medicos/${MEDICO_ID}/citas`;
const RUTA_DIAGNOSTICOS = `/expediente/diagnosticos?paciente_id=${PACIENTE_ID}`;
const RUTA_PRESCRIPCIONES = `/expediente/prescripciones?paciente_id=${PACIENTE_ID}`;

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
  contenido: 'Control de presión arterial en consulta.',
  cerradaEn: '2026-03-10T17:00:00.000Z',
  correccionDe: null,
  createdAt: '2026-03-10T16:30:00.000Z',
};

const DIAGNOSTICO: Diagnostico = {
  id: 'diag-0001',
  paciente_id: PACIENTE_ID,
  codigo_cie10: 'I10',
  descripcion: 'Hipertensión arterial esencial',
  tipo: 'PRINCIPAL',
  estado: 'ACTIVO',
  fecha_diagnostico: '2026-03-01',
  created_at: '2026-03-01T10:00:00.000Z',
};

function respuestaCon<T>(data: T): AxiosResponse<T> {
  return { data } as AxiosResponse<T>;
}

/** Rechazo HTTP con la forma que leen `resumenDeErrorHttp` y `mensajeDelBackend`. */
function rechazoHttp(estado: number, mensaje: string): Error {
  return Object.assign(new Error(`Request failed with status code ${estado}`), {
    config: { method: 'get', url: RUTA_NOTAS },
    response: { status: estado, data: { codigo: estado, error: 'Service Unavailable', mensaje } },
  });
}

/** Rutas comunes a toda la pantalla; cada prueba decide qué responden notas y demo. */
function responderDirectorio(rol: 'MEDICO' | 'ADMIN') {
  getMock.mockImplementation((url) => {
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
    if (url === RUTA_USUARIOS) {
      return Promise.resolve(
        respuestaCon([
          {
            id: 'usr-doc-1',
            organizacionId: ORGANIZACION_ID,
            medicoId: MEDICO_ID,
            nombre: 'Dra. Elena Ruiz Morales',
            email: 'dra.elena@sanrafael.com',
            rol,
            activo: true,
            createdAt: '2026-01-02T00:00:00.000Z',
          },
        ]),
      );
    }
    if (url === RUTA_AGENDA) return Promise.resolve(respuestaCon<Cita[]>([]));
    if (url === RUTA_PRESCRIPCIONES) return Promise.resolve(respuestaCon([]));
    return Promise.reject(new Error(`URL inesperada: ${url}`));
  });
}

beforeEach(() => {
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

async function elegirPaciente() {
  const selector = await screen.findByLabelText('Paciente');
  await waitFor(() =>
    expect(within(selector).getByRole('option', { name: PACIENTE.nombre })).toBeInTheDocument(),
  );
  fireEvent.change(selector, { target: { value: PACIENTE_ID } });
  return selector;
}

describe('ExpedientePage · pestañas independientes', () => {
  it('las pestañas de demostración cargan aunque falle la lectura de notas', async () => {
    responderDirectorio('MEDICO');
    getMock.mockImplementation((url) => {
      if (url === RUTA_NOTAS) {
        return Promise.reject(rechazoHttp(503, 'El expediente no está disponible.'));
      }
      if (url === RUTA_DIAGNOSTICOS) return Promise.resolve(respuestaCon([DIAGNOSTICO]));
      if (url === RUTA_PACIENTES) return Promise.resolve(respuestaCon<Paciente[]>([PACIENTE]));
      if (url === RUTA_MEDICOS) return Promise.resolve(respuestaCon([]));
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
      if (url === RUTA_PRESCRIPCIONES) return Promise.resolve(respuestaCon([]));
      return Promise.resolve(respuestaCon([]));
    });

    renderConQueryClient(<ExpedientePage />);
    await elegirPaciente();

    // La pestaña de notas explica su propio fallo, con el mensaje del backend.
    expect(await screen.findByText('El expediente no está disponible.')).toBeInTheDocument();

    // Y la demo sigue viva: antes del corte, este `Promise.all` dejaba las dos pestañas vacías.
    fireEvent.click(screen.getByRole('button', { name: /diagnósticos/i }));
    expect(await screen.findByText(DIAGNOSTICO.descripcion)).toBeInTheDocument();
    expect(getMock).toHaveBeenCalledWith(RUTA_DIAGNOSTICOS);
  });

  it('un fallo de la demo no vacía las notas reales', async () => {
    responderDirectorio('MEDICO');
    getMock.mockImplementation((url) => {
      if (url === RUTA_NOTAS) return Promise.resolve(respuestaCon([NOTA]));
      if (url === RUTA_DIAGNOSTICOS) {
        return Promise.reject(rechazoHttp(503, 'El catálogo de demostración no responde.'));
      }
      if (url === RUTA_PACIENTES) return Promise.resolve(respuestaCon<Paciente[]>([PACIENTE]));
      if (url === RUTA_MEDICOS) return Promise.resolve(respuestaCon([]));
      if (url === RUTA_AGENDA) return Promise.resolve(respuestaCon<Cita[]>([]));
      if (url === RUTA_PRESCRIPCIONES) return Promise.resolve(respuestaCon([]));
      return Promise.resolve(respuestaCon([]));
    });

    renderConQueryClient(<ExpedientePage />);
    await elegirPaciente();

    expect(await screen.findByText(NOTA.contenido)).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: /diagnósticos/i }));
    expect(await screen.findByText('El catálogo de demostración no responde.')).toBeInTheDocument();

    // Volver a las notas las encuentra intactas: la demo no comparte el estado de carga.
    fireEvent.click(screen.getByRole('button', { name: /notas de consulta/i }));
    expect(await screen.findByText(NOTA.contenido)).toBeInTheDocument();
  });

  it('la nota real no lleva el aviso de demostración; las pestañas de demo sí', async () => {
    responderDirectorio('MEDICO');
    getMock.mockImplementation((url) => {
      if (url === RUTA_NOTAS) return Promise.resolve(respuestaCon([NOTA]));
      if (url === RUTA_DIAGNOSTICOS) return Promise.resolve(respuestaCon([DIAGNOSTICO]));
      if (url === RUTA_PACIENTES) return Promise.resolve(respuestaCon<Paciente[]>([PACIENTE]));
      if (url === RUTA_MEDICOS) return Promise.resolve(respuestaCon([]));
      if (url === RUTA_AGENDA) return Promise.resolve(respuestaCon<Cita[]>([]));
      if (url === RUTA_PRESCRIPCIONES) return Promise.resolve(respuestaCon([]));
      return Promise.resolve(respuestaCon([]));
    });

    renderConQueryClient(<ExpedientePage />);
    await elegirPaciente();
    await screen.findByText(NOTA.contenido);

    expect(screen.queryByText(/vista de demostración/i)).toBeNull();

    fireEvent.click(screen.getByRole('button', { name: /diagnósticos/i }));
    expect(await screen.findByText(/vista de demostración/i)).toBeInTheDocument();
    expect(await screen.findByText(DIAGNOSTICO.descripcion)).toBeInTheDocument();
  });

  it('un ADMIN lee las notas pero no las escribe', async () => {
    useAuthStore.setState({
      accessToken: null,
      user: {
        id: 'usr-admin-1',
        email: 'admin@sanrafael.com',
        role: 'ADMIN',
        tenantId: ORGANIZACION_ID,
        medicoId: null,
      },
      isAuthenticated: true,
      inicializando: false,
      tenantSlug: ORGANIZACION_ID,
      lastActivity: Date.now(),
      showInactivityWarning: false,
    });

    responderDirectorio('ADMIN');
    getMock.mockImplementation((url) => {
      if (url === RUTA_NOTAS) return Promise.resolve(respuestaCon([NOTA]));
      if (url === RUTA_PACIENTES) return Promise.resolve(respuestaCon<Paciente[]>([PACIENTE]));
      if (url === RUTA_MEDICOS) return Promise.resolve(respuestaCon([]));
      if (url === RUTA_USUARIOS) {
        return Promise.resolve(
          respuestaCon([
            {
              id: 'usr-doc-1',
              organizacionId: ORGANIZACION_ID,
              medicoId: MEDICO_ID,
              nombre: 'Dra. Elena Ruiz Morales',
              email: 'dra.elena@sanrafael.com',
              rol: 'MEDICO',
              activo: true,
              createdAt: '2026-01-02T00:00:00.000Z',
            },
          ]),
        );
      }
      return Promise.resolve(respuestaCon([]));
    });

    renderConQueryClient(<ExpedientePage />);
    await elegirPaciente();

    expect(await screen.findByText(NOTA.contenido)).toBeInTheDocument();
    expect(screen.getAllByText(/Dra\. Elena Ruiz Morales/).length).toBeGreaterThan(0);
    expect(screen.queryByRole('button', { name: /nueva nota/i })).toBeNull();
    expect(screen.queryByRole('button', { name: /^editar/i })).toBeNull();
    expect(screen.queryByRole('button', { name: /^corregir/i })).toBeNull();
  });
});
