# Compilación y verificación en este PC

Las APK y las comprobaciones de las PR se ejecutarán en este PC. GitHub se utilizará para alojar código, revisar cambios y distribuir releases. No se añadirán workflows de GitHub Actions ni runners autohospedados por defecto. Las herramientas de preparación de M1 están escritas; su ejecución Linux y la automatización completa de PR siguen pendientes de validación.

El 7 de diciembre de 2026 se desactivó GitHub Actions en la configuración de `adrigm/indigo-recomp` y se verificó `enabled: false`. No se crearon workflows. Mantener esta configuración mientras siga vigente la preferencia del usuario.

## Preparación de M1

Se instaló WSL 3.0.5 y Windows habilitó VirtualMachinePlatform, pendiente de reinicio. El intento de importar Linux falló con `HCS_E_SERVICE_NOT_AVAILABLE`; aún no hay build ni APK. El detalle está en [M1-STATUS.md](M1-STATUS.md).

El entorno se prepara con `pwsh -File tools/setup-local-environment.ps1`; `-DownloadOnly` verifica la imagen Ubuntu sin intentar arrancar WSL. La entrada de compilación es `pwsh -File tools/build-runtime.ps1 -Jobs 12`. Estos scripts están preparados; la ejecución completa de Linux y la compilación siguen pendientes del reinicio. Los archivos descargados, la distribución y los artefactos permanecen en `.local/`.

## Entorno previsto

Se elegirá una de estas rutas Linux locales para las dependencias nativas:

- **Windows + WSL2/Ubuntu:** checkout y compilación dentro del sistema de archivos Linux. ADB de Windows puede instalar y probar el APK resultante en la Thor.
- **Docker Linux local:** el `build.ps1` del runtime candidato ya utiliza Docker; fijar la imagen por digest y conservar su definición en el proyecto cuando se integre.

La [evaluación del runtime](runtime-evaluation.md) fija la evidencia del upstream auditado. Su toolchain declarada incluye JDK 21, Ruby anfitrión 3.1, NDK r25c (`25.2.9519653`), SDK/target 37, Build Tools 36.0.0, AGP 9.5.0 y Gradle 9.9.1. Las dependencias requieren compiladores, CMake, autotools, pkg-config, bison, xxd y Python. El script real del candidato es `tools/build-android.sh arm64-v8a`. Estas versiones se deben instalar y comprobar antes de dar por reproducible el build; no se han instalado como parte del plan inicial.

## Flujo local para cada PR

1. Resolver el SHA exacto de la PR y crear un `git worktree` separado, con una rama local identificable. No construir encima del directorio de trabajo principal ni introducir archivos privados del juego en el checkout público.
2. Ejecutar en ese worktree la futura orden única de compilación y verificación local. **Interfaz propuesta, aún inexistente:** `pwsh -File tools/verify-local.ps1 -BuildAndroid -Abi arm64-v8a`. El script deberá preparar el entorno elegido, comprobar los locks, compilar y devolver un error si falla cualquier comprobación obligatoria.
3. Registrar SHA de la PR, SHA del runtime, locks y versiones de herramientas, variante, ABI, resultado de compilación y SHA-256 del APK. Conservar logs y artefactos en `.local/`, fuera de Git.
4. Instalar la variante de prueba con ADB y registrar resultados de [las pruebas del dispositivo](TEST-PLAN.md): arranque, guardado/carga, controles, ambas pantallas, tacto, foco y suspensión según el alcance de la PR. No presentar una compilación correcta como una prueba funcional completada.
5. Asociar el informe al SHA comprobado. Cualquier cambio posterior en la PR invalida la correspondencia y exige una nueva verificación de ese commit. Solo ejecutar código de PR revisado en este PC; mantener claves de firma y credenciales fuera del worktree y del contenedor de compilación.

Hasta implementar esa orden única, las compilaciones seguirán los scripts reales del runtime fijado y se documentarán los comandos usados. El repositorio inicial no contiene todavía una aplicación Android compilable.

## Releases desde artefactos locales

Una release se preparará a partir de un commit verificado, con firma de distribución, APK y suma SHA-256 generados localmente. Se publicarán mediante `gh release create` / `gh release upload`, desde este PC, conforme a la [política de actualizaciones](UPDATES.md). Se incluirán notas, identificación del commit, resultados de pruebas y el código fuente correspondiente de los componentes distribuidos.

Las claves de firma no se subirán a GitHub. Las APK públicas y sus fuentes correspondientes no incluirán los archivos privados del juego. No se activará Actions para compilar ni publicar releases salvo que el usuario cambie esta preferencia.
