# Editor Master (app nativa de Android)

Porteo del complemento Editor Master de Jieshuo (AndroLua) a una app nativa en Kotlin con Jetpack Compose.
Paquete: `com.accesibilidadydesarrollo.editormaster`.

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
