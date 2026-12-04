import { test, beforeEach } from 'node:test';
import assert from 'node:assert/strict';
import { session, saveSession, clearSession, esAdministrador } from '../src/services/session.ts';
import { sanitizarUrlImagen, IMAGEN_POR_DEFECTO } from '../src/services/productoMapper.ts';

const storage = new Map();
globalThis.localStorage = {
  getItem: (key) => storage.get(key) ?? null,
  setItem: (key, value) => storage.set(key, value),
  removeItem: (key) => storage.delete(key),
};

function crearJwtFake(payload) {
  const b64 = (obj) => Buffer.from(JSON.stringify(obj)).toString('base64url');
  return `${b64({ alg: 'HS256', typ: 'JWT' })}.${b64(payload)}.firma`;
}

beforeEach(() => storage.clear());

test('session rechaza tokens expirados y limpia almacenamiento', () => {
  const expirado = crearJwtFake({ sub: 'ana@test.com', rol: 'CLIENTE', exp: Math.floor(Date.now() / 1000) - 60 });
  saveSession({ id: 1, nombre: 'Ana', correo: 'ana@test.com', rol: 'CLIENTE', token: expirado });

  assert.equal(session(), null);
  assert.equal(storage.has('menoss_session'), false);
});

test('session rechaza rol alterado en localStorage que no coincide con el JWT', () => {
  const tokenCliente = crearJwtFake({ sub: 'ana@test.com', rol: 'CLIENTE', exp: Math.floor(Date.now() / 1000) + 3600 });
  saveSession({ id: 1, nombre: 'Ana', correo: 'ana@test.com', rol: 'ADMINISTRADOR', token: tokenCliente });

  assert.equal(session(), null);
  assert.equal(esAdministrador(), false);
});

test('session acepta sesión vigente y clearSession cierra sesión', () => {
  const tokenAdmin = crearJwtFake({ sub: 'admin@test.com', rol: 'ADMINISTRADOR', exp: Math.floor(Date.now() / 1000) + 3600 });
  saveSession({ id: 2, nombre: 'Admin', correo: 'admin@test.com', rol: 'ADMINISTRADOR', token: tokenAdmin });

  assert.equal(session()?.correo, 'admin@test.com');
  assert.equal(esAdministrador(), true);

  clearSession();
  assert.equal(session(), null);
});

test('sanitizarUrlImagen bloquea esquemas peligrosos y permite rutas seguras', () => {
  assert.equal(sanitizarUrlImagen('javascript:alert(1)'), IMAGEN_POR_DEFECTO);
  assert.equal(sanitizarUrlImagen('data:text/html,<script>alert(1)</script>'), IMAGEN_POR_DEFECTO);
  assert.equal(sanitizarUrlImagen('//evil.example/x.png'), IMAGEN_POR_DEFECTO);
  assert.equal(sanitizarUrlImagen('/images/products/cafe.png'), '/images/products/cafe.png');
  assert.equal(sanitizarUrlImagen('https://cdn.shopmenoss.pe/img.png'), 'https://cdn.shopmenoss.pe/img.png');
});
