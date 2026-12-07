# Compilación y verificación en este PC

Las APK y las comprobaciones de las PR se ejecutan en este PC. GitHub se utiliza para alojar código, revisar cambios y distribuir releases. No se añadirán workflows de GitHub Actions ni runners autohospedados por defecto. El bootstrap y build ARM64 de M1 ya se han ejecutado en WSL2; la automatización completa de PR sigue pendiente.

El 7 de diciembre de 2026 se desactivó GitHub Actions en la configuración de `adrigm/indigo-recomp` y se verificó `enabled: false`. No se crearon workflows. Mantener esta configuración mientras siga vigente la preferencia del usuario.

## Preparación de M1

Se instaló WSL 3.0.5 y se habilitó VirtualMachinePlatform. Después del reinicio se importó Ubuntu Base 24.04.5 en la distribución dedicada `IndigoBuild`; bootstrap, compilación inicial y recompilación incremental completados. La APK de diagnóstico está probada en Thor. El detalle y los límites de reproducibilidad están en [M1-STATUS.md](M1-STATUS.md).

El entorno se prepara con `pwsh -File tools/setup-local-environment.ps1`; `-DownloadOnly` verifica la imagen Ubuntu sin intentar arrancar WSL. La entrada de compilación es `pwsh -File tools/build-runtime.ps1 -Jobs 12`; después del bootstrap se puede usar `-SkipBootstrap` para reconstruir. Los archivos descargados, la distribución y los artefactos permanecen en `.local/`.

## Entorno previsto

M1 utiliza Windows + WSL2/Ubuntu. Las rutas locales previstas son:

- **Windows + WSL2/Ubuntu:** checkout y compilación dentro del sistema de archivos Linux. ADB de Windows puede instalar y probar el APK resultante en la Thor.
- **Docker Linux local:** el `build.ps1` del runtime candidato ya utiliza Docker; fijar la imagen por digest y conservar su definición en el proyecto cuando se integre.

La [evaluación del runtime](runtime-evaluation.md) fija la evidencia del upstream auditado. La cadena utilizada incluye JDK 21, Ruby anfitrión 3.1.6, NDK r25c (`25.2.9519653`), SDK/target 37, Build Tools 36.0.0, AGP 9.5.0 y Gradle 9.9.1. Las dependencias requieren compiladores, CMake, autotools, pkg-config, bison, xxd y Python. Nuestros scripts restringen ARM64 y fijan las fuentes, versiones y hashes. Los paquetes APT se registran en el informe y Maven incluye hashes observados; sus baselines no están congeladas todavía.

## Flujo local para cada PR

1. Resolver el SHA exacto de la PR y crear un `git worktree` separado, con una rama local identificable. No construir encima del directorio de trabajo principal ni introducir archivos privados del juego en el checkout público.
2. Ejecutar en ese worktree la futura orden única de compilación y verificación local. **Interfaz propuesta, aún inexistente:** `pwsh -File tools/verify-local.ps1 -BuildAndroid -Abi arm64-v8a`. El script deberá preparar el entorno elegido, comprobar los locks, compilar y devolver un error si falla cualquier comprobación obligatoria.
3. Registrar SHA de la PR, SHA del runtime, locks y versiones de herramientas, variante, ABI, resultado de compilación y SHA-256 del APK. Conservar logs y artefactos en `.local/`, fuera de Git.
4. Instalar la variante de prueba con ADB y registrar resultados de [las pruebas del dispositivo](TEST-PLAN.md): arranque, guardado/carga, controles, ambas pantallas, tacto, foco y suspensión según el alcance de la PR. No presentar una compilación correcta como una prueba funcional completada.
5. Asociar el informe al SHA comprobado. Cualquier cambio posterior en la PR invalida la correspondencia y exige una nueva verificación de ese commit. Solo ejecutar código de PR revisado en este PC; mantener claves de firma y credenciales fuera del worktree y del contenedor de compilación.

Hasta implementar esa orden completa de verificación de PR, la compilación usa `tools/build-runtime.ps1`; las pruebas del dispositivo se ejecutan aparte con los helpers `test-runtime-android.ps1`, `prepare-runtime-smoke.ps1` e `install-runtime-smoke.ps1`. El runtime se prepara desde el commit fijado en una copia Linux privada; no se copia al repositorio público.

## Releases desde artefactos locales

Una release se preparará a partir de un commit verificado, con firma de distribución, APK y suma SHA-256 generados localmente. Se publicarán mediante `gh release create` / `gh release upload`, desde este PC, conforme a la [política de actualizaciones](UPDATES.md). Se incluirán notas, identificación del commit, resultados de pruebas y el código fuente correspondiente de los componentes distribuidos.

Las claves de firma no se subirán a GitHub. Las APK públicas y sus fuentes correspondientes no incluirán los archivos privados del juego. No se activará Actions para compilar ni publicar releases salvo que el usuario cambie esta preferencia.
