# TEAMHD-STREAM Android App (Android 5.0+ / API 21+)

Aplicacion oficial ligera para **TEAMHD-STREAM** compatible desde **Android 5.0 Lollipop (API 21)** hasta Android 15, incluyendo telefonos, tablets y TV Boxes.

## Caracteristicas
- Compatible desde **Android 5.0 (minSdk 21)** con `MultiDex` y hardware acceleration.
- Pantalla completa automatica en horizontal al reproducir video (con `FLAG_KEEP_SCREEN_ON` y modo inmersivo).
- Sesion persistente de 30 dias (`CookieManager` + cookies de terceros).
- Descargas directas VIP integradas con el `DownloadManager` de Android.
- Subida de avatar de perfil (`onShowFileChooser`).
- Compatible con control remoto / TV Box (`LEANBACK_LAUNCHER`).

## Cambiar URL del servidor
Edita `app/src/main/res/values/strings.xml`:
```xml
<string name="app_url">https://pruebas.teamhd.net</string>
```

## Como generar el APK (2 opciones)

### Opcion 1: Sin instalar nada (GitHub Actions - 2 minutos)
1. Crea un repositorio privado en GitHub y sube los archivos de este ZIP.
2. Ve a la pestana **Actions** -> **Compilar APK TEAMHD-STREAM** -> **Run workflow**.
3. Al terminar, descarga `TEAMHD-STREAM-Android5-APK` e instala el `.apk` en tu Android.

### Opcion 2: En Android Studio
1. Abre esta carpeta en Android Studio.
2. Espera a que sincronice Gradle.
3. Ve a **Build -> Build Bundle(s) / APK(s) -> Build APK(s)**.
