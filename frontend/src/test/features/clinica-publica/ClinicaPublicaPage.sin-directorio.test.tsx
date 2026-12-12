import { render, screen } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import type { AxiosResponse } from 'axios';
import { api } from '@/lib/axios';
import { ClinicaPublicaPage } from '@/features/clinica-publica/ClinicaPublicaPage';
import type { MedicoPublico } from '@/features/clinica-publica/clinicaPublica.service';
import type { Organizacion } from '@/features/organizaciones/organizaciones.types';

/**
 * El directorio público distingue «esa clínica no existe» de «falló el servicio» (F10).
 *
 * La pantalla llamaba a `api` con `validateStatus` solo en la lectura de la clínica, y ese detalle es
 * la conducta que el movimiento a `clinicaPublica.service.ts` tenía que conservar: un 404 de la
 * clínica es una **respuesta válida** que significa «Clínica no encontrada», mientras que un 404 de
 * la lista de médicos sí es un fallo de carga. Aquí se fija la asimetría por la interfaz pública.
 *
 * El transporte simulado es fiel a axios en lo que importa: honra el `validateStatus` que recibe
 * cada llamada y rechaza los estados fuera de 2xx cuando no lo hay. Por eso esta prueba falla si
 * alguien le quita esa opción a la lectura de la clínica —el 404 pasaría a ser un rechazo y la
 * pantalla mostraría el error de carga— o si se la añade a la de médicos.
 */

vi.mock('@/lib/axios', () => ({
  api: {
    get: vi.fn(),
    post: vi.fn(),
    put: vi.fn(),
    delete: vi.fn(),
  },
  // El store conecta el cliente HTTP al cargarse; aquí no hay red que conectar.
  conectarSesionHttp: vi.fn(),
}));

const getMock = vi.mocked(api.get);

const ORGANIZACION_ID = 'org-001';
const RUTA_CLINICA = `/publico/clinicas/${ORGANIZACION_ID}`;
const RUTA_MEDICOS = `${RUTA_CLINICA}/medicos`;

/** Textos de la pantalla que distinguen los dos desenlaces. */
const TEXTO_SIN_DIRECTORIO = /clínica no encontrada/i;
const MENSAJE_ERROR_CARGA =
  'No fue posible cargar el directorio de esta clínica. Inténtalo de nuevo.';

const ESPECIALIDAD = 'Medicina general';

const ORGANIZACION: Organizacion = {
  id: ORGANIZACION_ID,
  nombre: 'Clínica del Valle',
  plan: 'CLINICA',
  activo: true,
  createdAt: '2026-01-01T10:00:00.000Z',
};

const MEDICO_PUBLICO: MedicoPublico = {
  id: 'med-001',
  organizacionId: ORGANIZACION_ID,
  consultorioId: 'con-001',
  nombre: 'Dra. Marta Ruiz',
  especialidad: ESPECIALIDAD,
  cedula: '1234567',
  telefono: null,
  tarifaBase: null,
  activo: true,
  horarios: [
    {
      id: 'hor-001',
      medicoId: 'med-001',
      consultorioId: 'con-001',
      consultorioNombre: 'Consultorio 1',
      diaSemana: 1,
      horaInicio: '09:00:00',
      horaFin: '13:00:00',
      duracionConsulta: 30,
    },
  ],
  consultorio: 'Consultorio 1',
};

interface RespuestaFalsa {
  status: number;
  data: unknown;
}

/**
 * Transporte simulado con el comportamiento de axios en lo que esta pantalla depende: un estado
 * fuera de 2xx rechaza salvo que la llamada traiga un `validateStatus` que lo acepte.
 */
function servir(respuestas: Record<string, RespuestaFalsa>) {
  getMock.mockImplementation((url, config) => {
    const respuesta = respuestas[url];
    if (!respuesta) {
      return Promise.reject(new Error(`Ruta no simulada: ${String(url)}`));
    }

    const valida = config?.validateStatus ?? ((estado: number) => estado >= 200 && estado < 300);

    if (valida(respuesta.status)) {
      return Promise.resolve(respuesta as AxiosResponse);
    }

    return Promise.reject(
      Object.assign(new Error(`Request failed with status code ${respuesta.status}`), {
        config: { method: 'get', url },
        response: { status: respuesta.status, data: respuesta.data },
      }),
    );
  });
}

function renderizar() {
  return render(
    <MemoryRouter initialEntries={[`/clinica/${ORGANIZACION_ID}`]}>
      <Routes>
        <Route path="/clinica/:organizacionId" element={<ClinicaPublicaPage />} />
      </Routes>
    </MemoryRouter>,
  );
}

beforeEach(() => {
  getMock.mockReset();
  // El fallo de carga se registra en consola a propósito (resumen sin secretos).
  vi.spyOn(console, 'error').mockImplementation(() => {});
});

describe('ClinicaPublicaPage · 404 frente a fallo de carga', () => {
  it('un 404 de la clínica es «Clínica no encontrada», no un error de carga', async () => {
    servir({
      [RUTA_CLINICA]: { status: 404, data: { mensaje: 'Clínica no encontrada' } },
      [RUTA_MEDICOS]: { status: 200, data: [] },
    });

    renderizar();

    expect(await screen.findByText(TEXTO_SIN_DIRECTORIO)).toBeInTheDocument();
    expect(screen.queryByText(MENSAJE_ERROR_CARGA)).not.toBeInTheDocument();
    expect(getMock).toHaveBeenCalledWith(RUTA_CLINICA, { validateStatus: expect.any(Function) });
  });

  it('con clínica y médicos pinta el directorio sin avisos de error', async () => {
    servir({
      [RUTA_CLINICA]: { status: 200, data: ORGANIZACION },
      [RUTA_MEDICOS]: { status: 200, data: [MEDICO_PUBLICO] },
    });

    renderizar();

    expect(await screen.findByRole('heading', { name: ORGANIZACION.nombre })).toBeInTheDocument();
    expect(screen.getByText(MEDICO_PUBLICO.nombre)).toBeInTheDocument();
    expect(screen.getByText(ESPECIALIDAD)).toBeInTheDocument();
    expect(screen.queryByText(MENSAJE_ERROR_CARGA)).not.toBeInTheDocument();
    expect(screen.queryByText(TEXTO_SIN_DIRECTORIO)).not.toBeInTheDocument();
  });

  it('un 404 de la lista de médicos sí es un fallo de carga', async () => {
    servir({
      [RUTA_CLINICA]: { status: 200, data: ORGANIZACION },
      [RUTA_MEDICOS]: { status: 404, data: { mensaje: 'Clínica no encontrada' } },
    });

    renderizar();

    expect(await screen.findByText(MENSAJE_ERROR_CARGA)).toBeInTheDocument();
    expect(screen.queryByText(TEXTO_SIN_DIRECTORIO)).not.toBeInTheDocument();
    // La asimetría es del servicio: solo la lectura de la clínica lleva `validateStatus`.
    expect(getMock).toHaveBeenCalledWith(RUTA_MEDICOS);
  });
});
