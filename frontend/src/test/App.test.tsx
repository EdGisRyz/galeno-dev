import { cleanup, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import App from '@/App';
import { authService } from '@/features/auth/auth.service';
import { useAuthStore } from '@/store/auth.store';
import type { UserRole } from '@/features/auth/auth.types';
import { CLAIMS, makeToken } from './helpers/jwt';
import { renderConQueryClient } from './testUtils';

/**
 * T7 · cableado de roles en `App` (ADR-013).
 *
 * `/agenda` la comparten `ADMIN` y `MEDICO`. S5 suma `RECEPCIONISTA` a cuatro secciones clínicas
 * —agenda, pacientes, consultorios y médicos— y deja Administración, Usuarios y Expediente fuera
 * de su alcance: recepción no tiene celdas sobre cuentas ni sobre la organización, y el backend
 * (`SecurityConfig`) le niega explícitamente la lectura de notas de consulta. Expediente, además,
 * queda fuera también del alcance de `ADMIN`: el contenido clínico es exclusivo del médico, tanto
 * para escribirlo como para leerlo (confidencialidad clínica, NOM-004). Una ruta vedada a un rol
 * de personal aterriza en `/pacientes`, igual que una ruta inexistente.
 * `PACIENTE` sigue sin pantalla: se le manda al login con `reason=sin_acceso` en vez de dejarlo
 * entrar a una agenda clínica que la matriz de ADR-013 no le concede.
 *
 * Cada pantalla real se sustituye por un marcador —haría red— y el emisor se mockea en su
 * frontera: el refresco de arranque sí se ejerce, porque es el que establece la sesión.
 */

vi.mock('@/features/auth/auth.service', () => ({
  authService: {
    login: vi.fn(),
    refresh: vi.fn(),
    logout: vi.fn(),
  },
}));

vi.mock('@/features/agenda/AgendaPage', () => ({
  AgendaPage: () => 'agenda-clinica',
}));

vi.mock('@/features/pacientes/PacientesPage', () => ({
  PacientesPage: () => 'pantalla-pacientes',
}));

vi.mock('@/features/consultorios/ConsultoriosPage', () => ({
  ConsultoriosPage: () => 'pantalla-consultorios',
}));

vi.mock('@/features/medicos/MedicosPage', () => ({
  MedicosPage: () => 'pantalla-medicos',
}));

vi.mock('@/features/expediente/ExpedientePage', () => ({
  ExpedientePage: () => 'pantalla-expediente',
}));

vi.mock('@/features/administracion/MarcaClinicaPage', () => ({
  MarcaClinicaPage: () => 'pantalla-marca',
}));

vi.mock('@/features/usuarios/UsuariosPage', () => ({
  UsuariosPage: () => 'pantalla-usuarios',
}));

const servicio = vi.mocked(authService);

/** Secciones clínicas que S5 abre también a recepción. */
const SECCIONES_CLINICAS = [
  { ruta: '/agenda', marcador: 'agenda-clinica' },
  { ruta: '/pacientes', marcador: 'pantalla-pacientes' },
  { ruta: '/consultorios', marcador: 'pantalla-consultorios' },
  { ruta: '/medicos', marcador: 'pantalla-medicos' },
];

/** Secciones que S5 mantiene vedadas para recepción (solo ADMIN). */
const SECCIONES_DE_ADMINISTRACION = [
  { ruta: '/administracion/marca', marcador: 'pantalla-marca' },
  { ruta: '/administracion/usuarios', marcador: 'pantalla-usuarios' },
];

/**
 * Secciones vedadas a recepción además de Administración: Expediente queda solo para MEDICO
 * porque el backend (`SecurityConfig`) le niega explícitamente la lectura de notas de consulta
 * ("RECEPCIONISTA no entra").
 */
const SECCIONES_VEDADAS_A_RECEPCION = [
  ...SECCIONES_DE_ADMINISTRACION,
  { ruta: '/expediente', marcador: 'pantalla-expediente' },
];

/** Sesión anónima con el refresco de arranque todavía en vuelo, como al abrir la pestaña. */
function reiniciarSesion() {
  useAuthStore.setState({
    accessToken: null,
    user: null,
    isAuthenticated: false,
    inicializando: true,
    tenantSlug: '',
    organizacionNombre: '',
    showInactivityWarning: false,
    lastActivity: Date.now(),
  });
}

/** Arranca `App` con un refresco que entrega una sesión del rol indicado. */
function montarAppConSesion(role: UserRole, ruta = '/agenda') {
  servicio.refresh.mockResolvedValue({ accessToken: makeToken({ ...CLAIMS, role }) });

  return renderConQueryClient(
    <MemoryRouter initialEntries={[ruta]}>
      <App />
    </MemoryRouter>,
  );
}

/** Etiquetas de la barra lateral, en orden: es lo que cada rol ve en el menú. */
function etiquetasDeLaBarra(): string[] {
  return screen.getAllByRole('link').map((enlace) => enlace.textContent?.trim() ?? '');
}

beforeEach(() => {
  localStorage.clear();
  servicio.refresh.mockReset();
  servicio.login.mockReset();
  servicio.logout.mockReset();

  reiniciarSesion();
});

describe('App · sesión anterior no recuperada (S2)', () => {
  it('un refresco de arranque fallido llega al login y explica el cierre', async () => {
    // Es el camino completo del hallazgo: la cuenta se desactiva con la sesión abierta, la
    // siguiente carga no puede refrescar y antes la pantalla volvía al login sin un solo mensaje.
    servicio.refresh.mockRejectedValue(new Error('401'));

    renderConQueryClient(
      <MemoryRouter initialEntries={['/agenda']}>
        <App />
      </MemoryRouter>,
    );

    expect(await screen.findByText('Iniciar Sesión')).toBeInTheDocument();
    expect(screen.getByText(/no se pudo recuperar/i)).toBeInTheDocument();
  });
});

describe('App · /agenda según ADR-013', () => {  it('un ADMIN llega a la agenda', async () => {
    montarAppConSesion('ADMIN');

    expect(await screen.findByText('agenda-clinica')).toBeInTheDocument();
  });

  it('un MEDICO llega a la agenda', async () => {
    montarAppConSesion('MEDICO');

    expect(await screen.findByText('agenda-clinica')).toBeInTheDocument();
  });

  it('un PACIENTE no llega a la agenda: se queda en el login', async () => {
    montarAppConSesion('PACIENTE');

    expect(await screen.findByText('Iniciar Sesión')).toBeInTheDocument();
    expect(screen.queryByText('agenda-clinica')).not.toBeInTheDocument();
  });
});

describe('App · recepción entra a las secciones clínicas (S5)', () => {
  it.each(SECCIONES_CLINICAS)('un RECEPCIONISTA llega a $ruta', async ({ ruta, marcador }) => {
    montarAppConSesion('RECEPCIONISTA', ruta);

    expect(await screen.findByText(marcador)).toBeInTheDocument();
  });

  it.each(SECCIONES_VEDADAS_A_RECEPCION)(
    'un RECEPCIONISTA no llega a $ruta: aterriza en pacientes',
    async ({ ruta, marcador }) => {
      montarAppConSesion('RECEPCIONISTA', ruta);

      expect(await screen.findByText('pantalla-pacientes')).toBeInTheDocument();
      // La sección vedada no se renderiza: la guarda anidada decide primero.
      expect(screen.queryByText(marcador)).not.toBeInTheDocument();
      expect(screen.queryByText('Iniciar Sesión')).not.toBeInTheDocument();
    },
  );

  it('en la barra ve los mismos enlaces que un médico, pero sin Expediente ni administración', async () => {
    montarAppConSesion('MEDICO');
    await screen.findByText('agenda-clinica');
    const barraDelMedico = etiquetasDeLaBarra();
    // Expediente ya tiene nota de consulta real: navega para MEDICO igual que las demás
    // secciones clínicas.
    expect(screen.getByRole('link', { name: 'Expediente Clínico' })).toBeInTheDocument();
    cleanup();

    reiniciarSesion();
    montarAppConSesion('RECEPCIONISTA');
    await screen.findByText('agenda-clinica');
    const barraDeRecepcion = etiquetasDeLaBarra();

    // Recepción ve los mismos enlaces reales que un médico, menos Expediente: el backend le
    // niega la lectura de notas de consulta, así que la sección directamente no existe para
    // este rol. Cobros, en cambio, se anuncia pero no navega (no tiene backend todavía), así que
    // el nombre está en la barra sin ser un enlace y no aparece en ninguna de las dos listas.
    expect(barraDeRecepcion).toEqual(
      barraDelMedico.filter((etiqueta) => etiqueta !== 'Expediente Clínico'),
    );
    expect(screen.getByRole('link', { name: /Agenda y Citas/ })).toBeInTheDocument();
    expect(screen.queryByText('Expediente Clínico')).not.toBeInTheDocument();
    expect(barraDeRecepcion).not.toContain('Administración');
    expect(barraDeRecepcion).not.toContain('Usuarios');
    // El badge del perfil identifica el rol de la sesión, no un valor por defecto.
    expect(screen.getByText('RECEPCIONISTA')).toBeInTheDocument();
  });
});

describe('App · Expediente es exclusivo del médico', () => {
  it('un ADMIN no llega a /expediente: aterriza en pacientes', async () => {
    montarAppConSesion('ADMIN', '/expediente');

    expect(await screen.findByText('pantalla-pacientes')).toBeInTheDocument();
    expect(screen.queryByText('pantalla-expediente')).not.toBeInTheDocument();
    expect(screen.queryByText('Iniciar Sesión')).not.toBeInTheDocument();
  });

  it('en la barra, un ADMIN ve lo mismo que un MEDICO menos Expediente', async () => {
    montarAppConSesion('MEDICO');
    await screen.findByText('agenda-clinica');
    const barraDelMedico = etiquetasDeLaBarra();
    cleanup();

    reiniciarSesion();
    montarAppConSesion('ADMIN');
    await screen.findByText('agenda-clinica');
    const barraDelAdmin = etiquetasDeLaBarra();

    // La administración conserva sus dos secciones propias y pierde Expediente, que el médico sí
    // tiene: el contenido clínico es exclusivo de quien lo escribe.
    expect(barraDelAdmin).toEqual([
      ...barraDelMedico.filter((etiqueta) => etiqueta !== 'Expediente Clínico'),
      'Administración',
      'Usuarios',
    ]);
    expect(screen.queryByText('Expediente Clínico')).not.toBeInTheDocument();
  });
});
