# Shop Menoss

Tienda virtual full stack desarrollada con **React + TypeScript + Vite** (frontend), **Java 21 + Spring Boot 4** (backend), **PostgreSQL 17** y **Docker + Nginx**.

---

## Seguridad y autenticación

- **BCrypt obligatorio:** todas las contraseñas almacenadas deben usar hash BCrypt (`$2a`, `$2b` o `$2y`). El backend rechaza contraseñas en texto plano o hashes inválidos con `HTTP 401` sin emitir JWT.
- **Autenticación exclusiva por JWT (`Authorization: Bearer <token>`):** HTTP Basic y formularios por defecto están deshabilitados.
- **Validación en vivo de usuario y rol:** `JwtAuthFilter` verifica en cada solicitud que el usuario exista en PostgreSQL y aplica su rol vigente en base de datos (un token antiguo no conserva privilegios retirados ni sirve para cuentas eliminadas).
- **Limitación de intentos de login:** los intentos fallidos consecutivos por correo e IP se limitan en memoria y responden `HTTP 429 Too Many Requests`.
- **Registro público seguro:** `POST /api/auth/registro` siempre asigna el rol `CLIENTE`.
- **Idempotencia en pedidos:** `POST /api/pedidos` admite el encabezado opcional `Idempotency-Key` (máx. 64 caracteres) para evitar pedidos duplicados y dobles descuentos de stock en reintentos de checkout.

### Matriz de roles y autorización

| Rol | Permisos principales |
| --- | --- |
| **Visitante (sin token)** | `GET /api/health`, `POST /api/auth/registro`, `POST /api/auth/login`, `GET /api/productos` (solo activos), `GET /api/productos/{id}`, `GET /api/categorias`. |
| **`CLIENTE`** | Todo lo de visitante + `POST /api/pedidos`, `GET /api/pedidos` y `GET /api/pedidos/{id}` (únicamente sus propios pedidos). Recibe `403` en endpoints administrativos y `404` en pedidos ajenos. |
| **`ADMINISTRADOR`** | Acceso completo a `/api/admin/**`, `/api/inventario/**`, `GET /api/productos?incluirInactivos=true`, y escritura (`POST`/`PUT`/`DELETE`) en `/api/productos/**` y `/api/categorias/**`. |

---

## Configuración local de `JWT_SECRET` (sin Docker)

Spring Boot no carga automáticamente un archivo `.env` al ejecutar `mvnw spring-boot:run`. Define `JWT_SECRET` (mínimo 32 bytes) como variable de entorno antes de iniciar el backend. En PowerShell, desde la carpeta `backend`, puedes generar una clave aleatoria para la sesión actual sin mostrarla:

```powershell
$bytes = New-Object byte[] 32
$rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
$rng.GetBytes($bytes)
$env:JWT_SECRET = [Convert]::ToBase64String($bytes)
.\mvnw.cmd spring-boot:run
```

> **Importante:** no compartas ni subas secretos reales, `.env`, tokens JWT ni certificados a GitHub. El archivo `.env.example` contiene únicamente nombres de variables y marcadores de ejemplo.

---

## Ejecución con Docker

1. Crea `.env` a partir de `.env.example` y configura `POSTGRES_PASSWORD` y `JWT_SECRET` (al menos 32 caracteres).
2. Levanta los contenedores:

**Entorno local (PostgreSQL en Docker):**
```powershell
docker compose config --quiet
docker compose up -d --build
docker compose ps
```

**Entorno conectado al PostgreSQL remoto con SSL (`compose.remote.yaml` local):**
```powershell
docker compose -f compose.yaml -f compose.remote.yaml config --quiet
docker compose -f compose.yaml -f compose.remote.yaml up -d --build --no-deps backend frontend
docker compose -f compose.yaml -f compose.remote.yaml ps
curl.exe -i http://localhost:18088/api/health
```

> **Precaución:** no ejecutes `docker compose down -v` si deseas conservar los volúmenes de datos. Nginx utiliza el DNS interno de Docker (`127.0.0.11`) para re-resolver `backend` automáticamente si el contenedor del backend se recrea.

---

## Pruebas automatizadas

**Backend (requiere JDK 21, usa H2 en memoria):**
```powershell
cd backend
.\mvnw.cmd clean verify
```

**Frontend (Node 22+):**
```powershell
cd frontend
npm ci
npm run lint
npm test
npm run build
```

---

## Colección Postman

Consulta [`postman/README.md`](postman/README.md) para importar la colección v2.1 ([`postman/Shop-Menoss-API-Completa.postman_collection.json`](postman/Shop-Menoss-API-Completa.postman_collection.json)) y el entorno local ([`postman/Shop-Menoss-Local.postman_environment.json`](postman/Shop-Menoss-Local.postman_environment.json)).
