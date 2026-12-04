export interface Session {
  id: number;
  nombre: string;
  correo: string;
  rol: 'CLIENTE' | 'ADMINISTRADOR';
  token: string;
}

const SESSION_KEY = 'menoss_session';

interface JwtPayload {
  sub?: unknown;
  rol?: unknown;
  exp?: unknown;
}

function decodificarPayload(token: string): JwtPayload | null {
  try {
    const payload = token.split('.')[1];
    if (!payload) return null;
    const base64 = payload
      .replace(/-/g, '+')
      .replace(/_/g, '/')
      .padEnd(Math.ceil(payload.length / 4) * 4, '=');
    return JSON.parse(atob(base64)) as JwtPayload;
  } catch {
    return null;
  }
}

export function clearSession() {
  localStorage.removeItem(SESSION_KEY);
}

export function session(): Session | null {
  try {
    const s = JSON.parse(localStorage.getItem(SESSION_KEY) || 'null');
    const payload = typeof s?.token === 'string' ? decodificarPayload(s.token) : null;
    const expira = typeof payload?.exp === 'number' ? payload.exp * 1000 : null;
    const rolValido = s?.rol === 'CLIENTE' || s?.rol === 'ADMINISTRADOR';
    const rolCoincide = payload?.rol === undefined || payload.rol === s?.rol;

    if (
      !s?.id ||
      !s?.nombre ||
      !s?.correo ||
      !rolValido ||
      !rolCoincide ||
      !expira ||
      expira <= Date.now()
    ) {
      clearSession();
      return null;
    }

    return s as Session;
  } catch {
    clearSession();
    return null;
  }
}

export function saveSession(s: Session) {
  localStorage.setItem(SESSION_KEY, JSON.stringify(s));
}

export function esAdministrador(s: Session | null = session()) {
  return s?.rol === 'ADMINISTRADOR';
}

export function logout() {
  clearSession();
  window.location.assign('/login');
}
