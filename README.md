# Editor Master (app nativa de Android)

Porteo del complemento Editor Master de Jieshuo (AndroLua) a una app nativa en Kotlin con Jetpack Compose.
Paquete: `com.accesibilidadydesarrollo.editormaster`.

## Nueva biblioteca de efectos de sonido
- Catálogo sin audio embebido: 36 categorías, 1,005 archivos multimedia (el informe original cuenta además `desktop.ini`). Los archivos se descargan al escucharlos o usarlos y se guardan temporalmente en caché.
- Incluye vistas de efectos para audio y video, búsqueda en categoría, favoritos, vista previa y colocación como pistas separadas con ajuste de 0.1 segundos y volumen.
- El exportado crea un archivo nuevo; no sobrescribe el original. Para video, el resultado conserva la pista de video y reemplaza la pista de audio con la mezcla.
- La categoría predeterminada es `36-WHOOSH`. Requiere conexión a internet para descargar efectos desde Google Drive.
- Gradle wrapper/Actions usa Gradle 8.7, Android Gradle Plugin 8.5.2 y Kotlin 1.9.24. Android IDE debe soportar JDK 17 y Android SDK 34.

## Compilar en Android IDE
Abre/importa esta carpeta descomprimida como proyecto Gradle. Usa JDK 17; Android SDK Platform 34 y Build Tools compatibles; deja que Gradle descargue dependencias. Selecciona la tarea `assembleDebug`. Si la app IDE no soporta Android Gradle Plugin 8.5.2/Kotlin 1.9.24, compila desde GitHub Actions con Gradle 8.7.

## Cómo compilar con GitHub
1. Crea un repositorio nuevo en GitHub y sube TODO el contenido de esta carpeta (respeta las carpetas).
2. La carpeta `.github` es oculta y algunos administradores de archivos no la muestran. Si no la subes,
   en GitHub usa "Add file > Create new file", escribe como nombre `.github/workflows/build.yml`
   y pega el contenido de `workflow-build.yml`.
3. Ve a la pestaña **Actions**. La compilación arranca sola al subir los archivos (o con "Run workflow").
4. Al terminar, entra a la ejecución y descarga el artefacto **EditorMaster-APK**: contiene `app-debug.apk`.

## Permisos
Medios (audio, video, imágenes) al abrir la app; micrófono solo al usar la búsqueda por voz.
Los resultados se guardan en Descargas/Editor Master.

## Notas
- El escaneo usa MediaStore (índice del sistema) en un hilo aparte: no recorre carpetas ni traba el teléfono.
- La actualización automática por GitHub del complemento Lua no aplica a una app nativa; se actualiza instalando un APK nuevo.
