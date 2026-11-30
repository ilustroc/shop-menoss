# shop-menoss

## Configuración local del backend

Spring Boot no carga automáticamente un archivo `.env` al ejecutar `mvn spring-boot:run`. Define `JWT_SECRET` como variable de entorno antes de iniciar el backend. En PowerShell, desde la carpeta `backend`, puedes generar una clave aleatoria para esta sesión sin mostrarla:

```powershell
$bytes = New-Object byte[] 32
$rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
$rng.GetBytes($bytes)
$env:JWT_SECRET = [Convert]::ToBase64String($bytes)
mvn spring-boot:run
```

La clave queda disponible en esa sesión de PowerShell. No la compartas, la agregues al repositorio ni la pegues en chats. Si el backend se comparte o se despliega, la persona responsable del entorno debe configurar `JWT_SECRET` allí mediante el mecanismo seguro de gestión de secretos de ese entorno. El archivo `.env.example` contiene nombres y marcadores de ejemplo; no pongas secretos reales en él.