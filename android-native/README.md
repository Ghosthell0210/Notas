# Claridad Notes — APK Nativo de Android (Kotlin + Jetpack Compose)

Proyecto **100% nativo** (sin WebView ni Capacitor) con:
- **Base de datos local Room (SQLite)** offline-first.
- **Gemini IA directa** (`gemini-helium` vía Interactions REST API) usando `BuildConfig.GEMINI_API_KEY`.
- **Vista previa obligatoria** antes de aplicar mejoras de ortografía, estructura, título, categoría, etiquetas, resumen, tareas, ideas o recordatorios detectados.
- **Recordatorios nativos reales** con `AlarmManager`, notificaciones con acciones rápidas (*Completar* / *+1 hora*) y reprogramación tras reinicio (`BootReceiver`).

## Compilar el APK en GitHub Actions

1. Sube este proyecto a un repositorio privado de GitHub.
2. Ve a **Settings → Secrets and variables → Actions → New repository secret**.
3. Crea un *secret* llamado `GEMINI_API_KEY` con tu clave de Gemini API.
   - *(Nunca escribas tu clave en el código fuente ni la subas a Git).*
4. Ve a la pestaña **Actions**, selecciona **Compilar APK Nativo (Claridad Notes)** y pulsa **Run workflow** (también se ejecuta automáticamente al hacer *push* en `android-native/`).
5. Cuando termine, descarga el artefacto **`claridad-notes-native-apk`** (`claridad-notes-debug.apk`) e instálalo en tu teléfono Android.

## Nota de seguridad para APK privado

Como solicitaste un **APK privado de uso personal**, `GEMINI_API_KEY` se inyecta en `BuildConfig` en tiempo de compilación desde GitHub Secrets. No compartas este APK públicamente; cualquier clave compilada dentro de un binario Android puede extraerse. Se recomienda restringir su uso en Google Cloud / AI Studio.

## Sincronización con Firebase / Google en Android (opcional)

La versión web en AI Studio ya tiene Firebase Auth + Cloud Firestore configurado y desplegado. Si deseas activar también la sincronización con tu cuenta de Google dentro del APK nativo:
1. Registra la app Android `com.claridad.notes` en tu proyecto de Firebase con la huella SHA-1 de tu keystore.
2. Descarga `google-services.json`, codifícalo en Base64 y guárdalo como secret `GOOGLE_SERVICES_JSON_B64` en GitHub (el workflow ya lo restaura automáticamente en `android-native/app/google-services.json`).
