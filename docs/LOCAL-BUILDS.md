# Compilación y verificación en este PC

Las APK y las comprobaciones de las PR se ejecutan en este PC. GitHub aloja código, PR y releases. El runtime ARM64 se construye en WSL2. `tools/verify-local.ps1` comprueba la sintaxis de las herramientas, los locks y el puente Ruby y puede ejecutar el build.

El 7 de diciembre de 2026 se desactivó GitHub Actions en la configuración de `adrigm/indigo-recomp` y se verificó `enabled: false`. No se crearon workflows. Mantener esta configuración mientras siga vigente la preferencia del usuario.

## Preparación de M1

Se instaló WSL 3.0.5 y se habilitó VirtualMachinePlatform. Después del reinicio se importó Ubuntu Base 24.04.5 en la distribución dedicada `IndigoBuild`; bootstrap, compilación inicial y recompilación incremental completados. La APK de diagnóstico está probada en Thor. El detalle y los límites de reproducibilidad están en [M1-STATUS.md](M1-STATUS.md).

El entorno se prepara con `pwsh -File tools/setup-local-environment.ps1`; `-DownloadOnly` verifica la imagen Ubuntu sin intentar arrancar WSL. La entrada de compilación es `pwsh -File tools/build-runtime.ps1 -Jobs 12`; después del bootstrap se puede usar `-SkipBootstrap` para reconstruir. Los archivos descargados, la distribución y los artefactos permanecen en `.local/`.

## Entorno previsto

M1 utiliza Windows + WSL2/Ubuntu. Las rutas locales previstas son:

- **Windows + WSL2/Ubuntu:** checkout y compilación dentro del sistema de archivos Linux. ADB de Windows puede instalar y probar el APK resultante en la Thor.
- **Docker Linux local:** el `build.ps1` del runtime candidato ya utiliza Docker; fijar la imagen por digest y conservar su definición en el proyecto cuando se integre.

La [evaluación del runtime](runtime-evaluation.md) fija la evidencia del upstream auditado. La cadena utilizada incluye JDK 21, Ruby anfitrión 3.1.6, NDK r25c (`25.2.9519653`), SDK/target 37, Build Tools 36.0.0, AGP 9.5.0 y Gradle 9.9.1. Las dependencias requieren compiladores, CMake, autotools, pkg-config, bison, xxd y Python. Nuestros scripts restringen ARM64 y fijan las fuentes, versiones y hashes. Los paquetes APT se registran en el informe y Maven incluye hashes observados; sus baselines no están congeladas todavía.

## Código del proyecto y parches del runtime

| Carpeta | Contenido |
| --- | --- |
| `android/app/` | La app: asistente de importación, Ajustes, actualizaciones, copias de partidas, manifest y recursos de la release, y sus pruebas |
| `android/companion/` | Pantalla inferior: paneles, puente con el juego, pantallas y entrada. `IndigoTheme` reúne colores y piezas comunes |
| `android/adapter/` | Adaptadores Ruby que se cargan con el juego importado |
| `patches/runtime/` | Cambios propios sobre el runtime fijado, uno por archivo y en orden numérico |

`tools/runtime-build.py patch` aplica `patches/runtime/*.patch` a `/opt/indigo/runtime`. Solo reescribe un archivo que coincide con el commit fijado, ya tiene el contenido parcheado o conserva exactamente lo que escribió una ejecución anterior (por ejemplo, los parches de otra rama); cualquier otra edición se conserva y detiene el build. Lo escrito se anota en `indigo-applied-patches.json`, dentro del directorio git del runtime. Estos parches producen los mismos archivos que la beta 0.1.0-beta.1.

Para cambiar el runtime, edita los archivos en `/opt/indigo/runtime` dentro de WSL y ejecuta `python3 tools/runtime-build.py --source-root <proyecto> export-patches`. El comando reescribe cada parche a partir de ese checkout. Un archivo nuevo del runtime necesita antes un parche numerado propio. Un checkout preparado con un hito anterior a M7 debe restaurar esos archivos desde el commit fijado antes de parchear.

## Flujo local para cada PR

1. Resolver el SHA exacto de la PR y crear un `git worktree` separado, con una rama local identificable. No construir encima del directorio de trabajo principal ni introducir archivos privados del juego en el checkout público.
2. Ejecutar `pwsh -File tools/verify-local.ps1 -BuildAndroid -Abi arm64-v8a` en ese worktree. Si el entorno ya está preparado, añadir `-SkipBootstrap`.
3. Registrar SHA de la PR, SHA del runtime, locks y versiones de herramientas, variante, ABI, resultado de compilación y SHA-256 del APK. Conservar logs y artefactos en `.local/`, fuera de Git.
4. Instalar la variante de prueba con ADB y registrar resultados de [las pruebas del dispositivo](TEST-PLAN.md): arranque, guardado/carga, controles, ambas pantallas, tacto, foco y suspensión según el alcance de la PR. No presentar una compilación correcta como una prueba funcional completada.
5. Asociar el informe al SHA comprobado. Cualquier cambio posterior en la PR invalida la correspondencia y exige una nueva verificación de ese commit. Solo ejecutar código de PR revisado en este PC; mantener claves de firma y credenciales fuera del worktree y del contenedor de compilación.

Las pruebas del dispositivo se ejecutan aparte con los helpers `test-runtime-android.ps1`, `prepare-runtime-smoke.ps1` e `install-runtime-smoke.ps1`. El runtime se prepara desde el commit fijado en una copia Linux privada. Los builds que comparten distribución WSL se serializan para proteger ese directorio.

## Releases desde artefactos locales

Actualiza `application.versionName` y `application.versionCode` en [project.json](../project.json), confirma el cambio en Git y construye desde un checkout limpio.

```powershell
pwsh -File tools/verify-local.ps1 -BuildAndroid -Release -SkipBootstrap
pwsh -File tools/sign-release.ps1 -UnsignedApk <apk-sin-firmar>
pwsh -File tools/package-release.ps1 -Apk <apk-firmada> -BuildReport <build-report.json> -SourceCommit <sha-verificado> -ReleaseTag v0.2.0-beta.1 -Channel prerelease
```

La firma y el empaquetado también funcionan con Windows PowerShell 5.1 (`powershell -File …`). Sin PowerShell 7, el build de release se lanza directamente en WSL con `wsl.exe --distribution IndigoBuild --user root --exec bash <proyecto>/tools/linux/build-runtime.sh <proyecto> 12 release`, donde `<proyecto>` es la ruta del checkout vista desde WSL (`/mnt/c/...`). Una versión con guion, como `0.2.0-beta.1`, se publica en el canal `prerelease`; sin guion, en `stable`.

La firma se aplica en Windows con Build Tools 36.0.0, fuera de Gradle y WSL. `sign-release.ps1 -Initialize` recupera la huella pública del almacén local y solo genera una clave si el proyecto aún carece de certificado fijado. El almacén y la credencial protegida de la cuenta de Windows viven fuera del checkout. Una instalación de validación puede usar `build-runtime.ps1 -ReleaseBaseline` para la primera migración desde código 1. Sus artefactos quedan fuera del canal público.

Prepara la publicación preliminar en GitHub con los artefactos explícitos de `.local/releases/<tag>/`. Indica el commit exacto y añade el resultado de las pruebas de la Thor a las notas. Antes de publicar, contrasta los hashes de los assets subidos. Conserva la firma y aumenta el código de versión para cada publicación futura. [GitHub CLI para publicar](https://cli.github.com/manual/gh_release_create).

### Firma en el Mac

Desde la `0.3.0-beta.1` el certificado de distribución es uno nuevo, creado en el Mac del proyecto; el del PC queda retirado junto con las betas 0.2. El almacén PKCS12 está en `~/Library/Application Support/IndigoAndroid/signing/indigo-release.p12` (alias `indigo-release`) y su contraseña aleatoria en el Llavero de inicio de sesión, con el servicio `io.github.adrigm.indigo.release-signing`. La firma usa `apksigner` de Build Tools 36.0.0 con `--v4-signing-enabled false`, igual que `sign-release.ps1`, y la huella pública está fijada en [project.json](../project.json). Para firmar en el PC hay que copiar allí el almacén y crear su credencial de Windows con la misma contraseña.

La `0.3.0-beta.1` se compiló en el Mac con Gradle y las bibliotecas nativas publicadas en la `0.2.0-beta.2`, porque los locks nativos y del runtime no cambiaron; el [registro de la 0.3](RELEASE-0.3.md) explica cómo se comprobó.

Las claves de firma no se subirán a GitHub. Las APK públicas y sus fuentes correspondientes no incluirán los archivos privados del juego. No se activará Actions para compilar ni publicar releases salvo que el usuario cambie esta preferencia.
