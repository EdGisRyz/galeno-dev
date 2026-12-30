import { Navigate, Outlet, useLocation } from 'react-router-dom';
import { useAuthStore } from '@/store/auth.store';
import type { UserRole } from '@/features/auth/auth.types';

interface ProtectedRouteProps {
  /** Roles con acceso a las rutas hijas (ADR-013). Sin la prop, cualquier sesión autenticada pasa. */
  allowedRoles?: UserRole[];
}

export function ProtectedRoute({ allowedRoles }: ProtectedRouteProps) {
  const { isAuthenticated, user, inicializando } = useAuthStore();
  const motivoDeSesionCerrada = useAuthStore((state) => state.motivoDeSesionCerrada);
  const location = useLocation();

  // Espera al refresco silencioso de arranque (ADR-011): mientras está en vuelo no se decide
  // nada, para no mostrar el login como si la sesión fuera anónima cuando solo está recargando.
  if (inicializando) {
    return null;
  }

  if (!isAuthenticated) {
    // El store registra por qué se cerró una sesión que existía y no se pudo recuperar (S2). Sin
    // ese motivo el login recibía a la persona sin ningún aviso, como si se hubiera equivocado de
    // contraseña; sin motivo registrado —primera visita, cierre a propósito— no se inventa uno.
    const destino = motivoDeSesionCerrada
      ? `/login?reason=${motivoDeSesionCerrada}`
      : '/login';
    return <Navigate to={destino} state={{ from: location }} replace />;
  }

  if (allowedRoles && (!user || !allowedRoles.includes(user.role))) {
    // Un rol de personal fuera de la matriz se trata igual que una ruta inexistente: aterriza en
    // `/pacientes` (mismo destino que el comodín) sin confirmar que la ruta existe. El mensaje de
    // «sin secciones» queda reservado a `PACIENTE`, que todavía no tiene portal ni secciones.
    if (user?.role === 'PACIENTE') {
      return <Navigate to="/login?reason=sin_acceso" replace />;
    }
    return <Navigate to="/pacientes" replace />;
  }

  return <Outlet />;
}
