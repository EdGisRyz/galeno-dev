import { screen } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { MainLayout } from '@/layouts/MainLayout';
import { useAuthStore } from '@/store/auth.store';
import { authService } from '@/features/auth/auth.service';
import { CLAIMS, makeToken } from '../helpers/jwt';
import { renderConQueryClient } from '../testUtils';

/**
 * Secciones anunciadas: cobros no tiene backend todavía.
 *
 * Se muestra en el menú para que el alcance quede a la vista, pero **no navega**: abrir una
 * pantalla que solo tenía datos simulados deja un cartel de error que se lee como un defecto del
 * sistema. La prueba fija las dos mitades: el nombre sigue visible y no hay enlace que lo abra.
 *
 * Agenda y Expediente ya no están en este grupo: tienen una vista de demostración real (FullCalendar
 * sobre `mockAdapter`, nota de consulta real con diagnósticos/prescripciones de prueba) con su
 * propio aviso «Vista de demostración» dentro de la pantalla, así que sí navegan — es el patrón
 * que describe H5 del reporte técnico: pantallas navegables está bien, leerse como producto
 * terminado no.
 */

vi.mock('@/features/auth/auth.service', () => ({
  authService: {
    login: vi.fn(),
    refresh: vi.fn(),
    logout: vi.fn(),
  },
}));

const servicio = vi.mocked(authService);

const ANUNCIADAS = ['Cobros & Caja'];

function renderizarLayout() {
  return renderConQueryClient(
    <MemoryRouter initialEntries={['/agenda']}>
      <Routes>
        <Route path="/login" element={<div>pantalla-de-login</div>} />
        <Route element={<MainLayout />}>
          <Route path="/agenda" element={<div>agenda-clinica</div>} />
          <Route path="/pacientes" element={<div>directorio-de-pacientes</div>} />
        </Route>
      </Routes>
    </MemoryRouter>,
  );
}

beforeEach(() => {
  localStorage.clear();
  servicio.login.mockReset();
  servicio.logout.mockReset();
  servicio.logout.mockResolvedValue(undefined);

  useAuthStore.setState({
    accessToken: null,
    user: null,
    isAuthenticated: false,
    inicializando: false,
    tenantSlug: '',
    organizacionNombre: '',
    showInactivityWarning: false,
    lastActivity: Date.now(),
  });
});

describe('MainLayout · secciones anunciadas', () => {
  beforeEach(async () => {
    servicio.login.mockResolvedValue({
      accessToken: makeToken({ ...CLAIMS, tenantId: 'org-7f3c9a21' }),
    });
    await useAuthStore.getState().login(CLAIMS.email, 'secreta');
    renderizarLayout();
  });

  it('muestra las secciones anunciadas con su etiqueta', () => {
    for (const nombre of ANUNCIADAS) {
      expect(screen.getByText(nombre)).toBeInTheDocument();
      expect(screen.getAllByText('Próximamente')).toHaveLength(ANUNCIADAS.length);
    }
  });

  it('no ofrece un enlace que abra una pantalla sin backend', () => {
    for (const nombre of ANUNCIADAS) {
      expect(screen.queryByRole('link', { name: nombre })).toBeNull();
      const fila = screen.getByText(nombre).closest('[aria-disabled="true"]');
      expect(fila).not.toBeNull();
    }
  });

  it('las secciones que sí funcionan siguen siendo enlaces', () => {
    expect(screen.getByRole('link', { name: /Pacientes/ })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: /Consultorios/ })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: /Médicos/ })).toBeInTheDocument();
    // Agenda y Expediente ya tienen una vista de demostración real: navegan igual que las
    // secciones con backend, con su propio aviso dentro de la pantalla.
    expect(screen.getByRole('link', { name: /Agenda y Citas/ })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: /Expediente Clínico/ })).toBeInTheDocument();
  });
});
