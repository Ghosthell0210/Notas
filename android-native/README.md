# Claridad Notes — APK Nativo de Android (Kotlin + Jetpack Compose) — v1.2.0

Proyecto **100% nativo** (sin WebView ni Capacitor) con:
- **Base de datos local Room (SQLite)** offline-first con migraciones seguras (`v1 → v2 → v3`) que conservan tus notas al actualizar la app.
- **Papelera de 30 días + Deshacer**: eliminar y archivar muestran barra *Deshacer*; la papelera permite restaurar, borrar definitivamente, vaciar y autopurga a los 30 días.
- **Entrada rápida**: **dictado por voz** (`RecognizerIntent`, sin permiso `RECORD_AUDIO`), recepción de texto compartido desde otras apps (`ACTION_SEND`, `text/plain`) y **widget nativo** de pantalla de inicio (`+ Nota`, `+ Voz`, resumen de pendientes).
- **Copias de seguridad JSON**: exporta e importa todas tus notas (fusión por fecha más reciente o restauración completa) con recordatorio opcional cada 30 días si no has exportado copia.
- **Gemini IA directa** (`gemini-helium` vía Interactions REST API) usando `BuildConfig.GEMINI_API_KEY`: vista previa obligatoria, **detección automática de repetición** (`Diario`/`Semanal`/`Mensual`), **Resumen del día** offline + *Prioridades IA*, y botón **Añadir tareas** desde respuestas del chat hacia cualquier nota.
- **Bloqueo opcional con huella/PIN** (`BiometricPrompt`, desactivado por defecto) en los ajustes de la app.
- **Recordatorios nativos repetitivos** (`Diario`, `Semanal`, `Mensual`) con `AlarmManager`: al sonar programan la siguiente fecha, soportan *Completar* sin saltar turnos, *+1 hora* / *Mañana* conservando el horario original y reprogramación tras reinicio, actualización o cambio de hora/zona horaria (`BootReceiver`).
- **Pantallas separadas** en `ui/screens/` y **pruebas unitarias JUnit 4** (`ReminderEngineTest`, `BackupManagerTest`, `GeminiResponseParserTest`, `AppPoliciesTest`, `BackendRegressionMatrixTest`).

## Compilar el APK en GitHub Actions

1. Sube este proyecto a un repositorio privado de GitHub.
2. Ve a **Settings → Secrets and variables → Actions → New repository secret**.
3. Crea un *secret* llamado `GEMINI_API_KEY` con tu clave de Gemini API (y opcionalmente `ANDROID_KEYSTORE_B64` / credenciales de firma para Release).
   - *(Nunca escribas tu clave en el código fuente ni la subas a Git).*
4. Ve a la pestaña **Actions**, selecciona **Compilar APK Nativo (Claridad Notes)** y pulsa **Run workflow** (también se ejecuta automáticamente al hacer *push* en `android-native/`).
5. El workflow ejecuta Debug (`:app:testDebugUnitTest :app:assembleDebug`) y Release con R8 (`:app:assembleRelease`) en procesos separados, calcula `sha256sum` y sube los artefactos de APK, informes de test (si falla) y `mapping.txt`.

## Nota de seguridad para APK privado

Como solicitaste un **APK privado de uso personal**, `GEMINI_API_KEY` se inyecta en `BuildConfig` en tiempo de compilación desde GitHub Secrets. No compartas este APK públicamente; cualquier clave compilada dentro de un binario Android puede extraerse. Se recomienda restringir su uso en Google Cloud / AI Studio.

## Sincronización con Firebase / Google en Android (opcional)

La versión web en AI Studio ya tiene Firebase Auth + Cloud Firestore configurado y desplegado. Si deseas activar también la sincronización con tu cuenta de Google dentro del APK nativo:
1. Registra la app Android `com.claridad.notes` en tu proyecto de Firebase con la huella SHA-1 de tu keystore.
2. Descarga `google-services.json`, codifícalo en Base64 y guárdalo como secret `GOOGLE_SERVICES_JSON_B64` en GitHub (el workflow ya lo restaura automáticamente en `android-native/app/google-services.json`).
