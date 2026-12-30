import { waitFor } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { AxiosError } from 'axios';
import type { AxiosResponse, InternalAxiosRequestConfig } from 'axios';
import { api, authApi } from '@/lib/axios';
import { AgendaPage } from '@/features/agenda/AgendaPage';
import { useAuthStore } from '@/store/auth.store';
import { CLAIMS, makeToken } from '../../helpers/jwt';
import { renderConQueryClient } from '../../testUtils';

/**
 * F (T6b): un `console.error(err)` con el `AxiosError` completo publica el token en la consola del
 * navegador, porque el error lleva `config.headers.Authorization`. Cualquiera que abra DevTools lo
 * ve. El registro debe ser un resumen seguro: método, ruta y estado. Nunca el error ni el config.
 *
 * El segundo bloque fija las rutas que consume la agenda contra el contrato real: las tres
 * colecciones del directorio cuelgan de la organización de la sesión (el backend ya no expone las
 * planas) y las citas se piden por la agenda de cada médico, con su rango obligatorio.
 */

const TOKEN = makeToken(CLAIMS);

/** Organización del claim `tenantId` de la sesión: la dueña de las tres colecciones. */
const ORGANIZACION_ID = 'org-001';

/** Ruta de cada colección del contrato anidado: `GET /organizaciones/{organizacionId}/…`. */
const RUTA_PACIENTES = `/organizaciones/${ORGANIZACION_ID}/pacientes?incluirInactivos=true`;
const RUTA_MEDICOS = `/organizaciones/${ORGANIZACION_ID}/medicos?incluirInactivos=true`;
const RUTA_CONSULTORIOS = `/organizaciones/${ORGANIZACION_ID}/consultorios?incluirInactivos=true`;

/** Colección plana que el backend ya no expone: la agenda no puede volver a pedirla. */
const RUTA_PACIENTES_PLANA = '/pacientes';

/** Agenda del médico de la sesión: la única que un MEDICO puede leer. */
const RUTA_AGENDA_DEL_MEDICO = `/medicos/${CLAIMS.medicoId}/citas`;

function respuesta(config: InternalAxiosRequestConfig, status: number): AxiosResponse {
  return {
    data: { mensaje: 'Sesión no válida' },
    status,
    statusText: 'Unauthorized',
    headers: {},
    config,
  } as AxiosResponse;
}

function rechazar401(config: InternalAxiosRequestConfig): never {
  throw new AxiosError(
    'Request failed with status code 401',
    'ERR_BAD_REQUEST',
    config,
    undefined,
    respuesta(config, 401),
  );
}

/** Texto de todo lo que llegó a `console.error`, sin depender de la forma de cada argumento. */
function textoDeLlamadas(llamadas: unknown[][]): string {
  return llamadas
    .map((args) =>
      args
        .map((arg) => {
          if (typeof arg === 'string') return arg;
          try {
            return JSON.stringify(arg);
          } catch {
            return String(arg);
          }
        })
        .join(' '),
    )
    .join(' | ');
}

let consola: string;

beforeEach(() => {
  vi.stubEnv('VITE_USE_MOCKS', 'false');
  localStorage.clear();

  vi.stubGlobal('location', { href: 'http://localhost/agenda' });

  // La API siempre responde 401 y el refresco tampoco sirve: la sesión se cierra y la agenda
  // registra el error de cada petición.
  api.defaults.adapter = async (config) => rechazar401(config);
  authApi.defaults.adapter = async (config) => rechazar401(config);

  useAuthStore.setState({
    accessToken: TOKEN,
    user: { id: 'usr-0001', email: 'medico@clinica.mx', role: 'MEDICO', tenantId: 'org-001' },
    isAuthenticated: true,
    inicializando: false,
    showInactivityWarning: false,
    lastActivity: Date.now(),
  });

  const espia = vi.spyOn(console, 'error').mockImplementation(() => {});
  consola = '';
  espia.mock.calls.length = 0;
});

afterEach(() => {
  vi.unstubAllEnvs();
  vi.unstubAllGlobals();
});

describe('AgendaPage · el token nunca llega a la consola', () => {
  it('registra un resumen sin el Bearer cuando una petición falla con 401', async () => {
    const espia = vi.mocked(console.error);

    renderConQueryClient(<MemoryRouter><AgendaPage /></MemoryRouter>);

    await waitFor(() => expect(espia).toHaveBeenCalled());

    consola = textoDeLlamadas(espia.mock.calls as unknown as unknown[][]);

    // Control positivo: sí se registró algo del fallo (el resumen), no se silenció el error.
    expect(consola).toContain('401');
    expect(consola).toMatch(/GET/i);

    // Y el token no aparece por ninguna vía: ni el string, ni la cabecera, ni el objeto de error.
    expect(consola).not.toContain(TOKEN);
    expect(consola).not.toContain('Authorization');
    expect(consola).not.toContain('Bearer');
  });
});

describe('AgendaPage · rutas del contrato del backend', () => {
  interface Peticion {
    url: string | undefined;
    params: Record<string, unknown> | undefined;
  }

  /**
   * Adaptador que anota cada petición y responde listas vacías. Se instala por prueba porque el
   * `beforeEach` deja la API rechazando todo con 401.
   */
  function espiarPeticiones(peticiones: Peticion[]) {
    api.defaults.adapter = async (config) => {
      peticiones.push({
        url: config.url,
        params: config.params as Record<string, unknown> | undefined,
      });
      return {
        data: [],
        status: 200,
        statusText: 'OK',
        headers: {},
        config,
      } as AxiosResponse;
    };
  }

  it('pide las tres colecciones de la organización y la agenda de su médico con rango', async () => {
    const peticiones: Peticion[] = [];
    espiarPeticiones(peticiones);

    useAuthStore.setState({
      accessToken: TOKEN,
      user: {
        id: 'usr-0001',
        email: 'medico@clinica.mx',
        role: 'MEDICO',
        tenantId: ORGANIZACION_ID,
        medicoId: CLAIMS.medicoId,
      },
      isAuthenticated: true,
      inicializando: false,
    });

    renderConQueryClient(<MemoryRouter><AgendaPage /></MemoryRouter>);

    // La agenda cuelga del médico y su rango es obligatorio en el contrato.
    await waitFor(() =>
      expect(peticiones.some((peticion) => peticion.url === RUTA_AGENDA_DEL_MEDICO)).toBe(true),
    );

    const urls = peticiones.map((peticion) => peticion.url);
    expect(urls).toContain(RUTA_PACIENTES);
    expect(urls).toContain(RUTA_MEDICOS);
    expect(urls).toContain(RUTA_CONSULTORIOS);

    // Ni la colección plana de pacientes ni la colección plana de citas: no existen en el backend.
    expect(urls).not.toContain(RUTA_PACIENTES_PLANA);
    expect(urls).not.toContain('/citas');

    // El tramo viaja con los dos extremos, `desde` y `hasta`.
    const agenda = peticiones.find((peticion) => peticion.url === RUTA_AGENDA_DEL_MEDICO);
    expect(typeof agenda?.params?.desde).toBe('string');
    expect(typeof agenda?.params?.hasta).toBe('string');
  });

  it('no pide ninguna colección si la sesión no trae organización', async () => {
    const peticiones: Peticion[] = [];
    espiarPeticiones(peticiones);

    useAuthStore.setState({
      accessToken: null,
      user: null,
      isAuthenticated: false,
      tenantSlug: '',
      organizacionNombre: '',
      inicializando: false,
    });

    renderConQueryClient(<MemoryRouter><AgendaPage /></MemoryRouter>);

    // Sin organización no hay colección que pedir: no se inventa un tenant ni se cae a una ruta
    // plana que el backend no expone.
    await waitFor(() => expect(useAuthStore.getState().user).toBeNull());
    expect(peticiones.filter((peticion) => peticion.url?.includes('/organizaciones/'))).toHaveLength(0);
    expect(peticiones.some((peticion) => peticion.url?.includes('/citas'))).toBe(false);
  });
});
