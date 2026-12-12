import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import type { AxiosResponse } from 'axios';
import { api } from '@/lib/axios';
import { MarcaClinicaPage } from '@/features/administracion/MarcaClinicaPage';
import { useAuthStore } from '@/store/auth.store';
import type { MarcaClinica } from '@/types/futuro.types';

/**
 * La pantalla de marca de la clínica sigue leyendo y guardando igual después de mover su HTTP a
 * `marcaClinica.service.ts` (F10).
 *
 * Esta prueba es de **conservación**, no de comportamiento nuevo: la pantalla hablaba con la
 * instancia de `@/lib/axios` y ahora habla con el servicio, que importa esa misma instancia. Como
 * el simulacro de `@/lib/axios` es el mismo antes y después, no puede fallar antes del cambio y no
 * hay RED que capturar aquí: la prueba del guardarraíl es `pnpm lint`, y su RED quedó registrado
 * con los tres avisos de `no-restricted-imports` en las páginas.
 *
 * Lo que se fija, por la interfaz pública (etiquetas, texto visible y la petición):
 *
 * - la lectura pide la marca de la organización de la sesión y pinta sus dos valores;
 * - guardar envía color y tipografía a la misma ruta y con el mismo cuerpo de antes, y avisa;
 * - sin organización en la sesión no se pide nada y se avisa del error de carga.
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
const putMock = vi.mocked(api.put);

const ORGANIZACION_ID = 'org-001';
const RUTA_MARCA = `/organizaciones/${ORGANIZACION_ID}/marca`;

/** Misma marca que el mock entrega por defecto para cualquier tenant. */
const MARCA_GUARDADA: MarcaClinica = {
  organizacion_id: ORGANIZACION_ID,
  color_primario: '#7C3AED',
  fuente_titulos: 'Poppins',
};

const MENSAJE_ERROR_CARGA = /no fue posible cargar la configuración de marca/i;

function respuestaCon<T>(data: T): AxiosResponse<T> {
  return { data } as AxiosResponse<T>;
}

beforeEach(() => {
  getMock.mockReset();
  putMock.mockReset();
  // Los fallos de carga y guardado se registran en consola a propósito (resumen sin secretos).
  vi.spyOn(console, 'error').mockImplementation(() => {});

  useAuthStore.setState({
    accessToken: null,
    user: { id: 'usr-0001', email: 'admin@correo.mx', role: 'ADMIN', tenantId: ORGANIZACION_ID },
    isAuthenticated: true,
    inicializando: false,
    tenantSlug: ORGANIZACION_ID,
    lastActivity: Date.now(),
    showInactivityWarning: false,
  });
});

describe('MarcaClinicaPage · contrato de la marca', () => {
  it('lee la marca de la organización de la sesión y pinta color y tipografía', async () => {
    getMock.mockResolvedValue(respuestaCon(MARCA_GUARDADA));

    render(<MarcaClinicaPage />);

    const color = await screen.findByLabelText(/color personalizado/i);
    await waitFor(() => expect(color).toHaveValue('#7c3aed'));

    expect(screen.getByLabelText(/tipografía de encabezados/i)).toHaveValue('Poppins');
    expect(getMock).toHaveBeenCalledWith(RUTA_MARCA);
  });

  it('guardar envía color y tipografía a la misma ruta y avisa que se guardó', async () => {
    getMock.mockResolvedValue(respuestaCon(MARCA_GUARDADA));
    putMock.mockResolvedValue(respuestaCon(MARCA_GUARDADA));

    render(<MarcaClinicaPage />);

    const color = await screen.findByLabelText(/color personalizado/i);
    await waitFor(() => expect(color).toHaveValue('#7c3aed'));

    fireEvent.change(color, { target: { value: '#15803D' } });
    fireEvent.change(screen.getByLabelText(/tipografía de encabezados/i), {
      target: { value: 'Merriweather' },
    });
    fireEvent.click(screen.getByRole('button', { name: /guardar cambios/i }));

    await waitFor(() => expect(putMock).toHaveBeenCalledTimes(1));
    // El `input[type=color]` del navegador normaliza el hex a minúsculas; el cuerpo lleva lo que
    // el campo devuelve, igual que antes del cambio.
    expect(putMock).toHaveBeenCalledWith(RUTA_MARCA, {
      color_primario: '#15803d',
      fuente_titulos: 'Merriweather',
    });

    expect(
      await screen.findByText(/los cambios de marca se guardaron correctamente/i),
    ).toBeInTheDocument();
  });

  it('sin organización en la sesión no pide nada y avisa del error de carga', async () => {
    useAuthStore.setState({ user: null, isAuthenticated: false });

    render(<MarcaClinicaPage />);

    expect(screen.getByText(MENSAJE_ERROR_CARGA)).toBeInTheDocument();
    expect(getMock).not.toHaveBeenCalled();
  });
});
