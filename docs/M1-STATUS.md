# M1: runtime ARM64 compilado y probado en Thor

Registro del 7 de diciembre de 2026, zona Europe/Madrid. **Se ha compilado localmente una APK de diagnóstico ARM64, instalado en la AYN Thor y ejecutado dos pruebas del motor con contenido original del proyecto. Ambas terminaron con resultado `passed`. Añil todavía no se ha probado en Android: corresponde a M2.** No se ha usado GitHub Actions.

Evidencia pública revisada: [informe de validación depurado](validation/m1-thor-2026-12-07.json) y [captura del diagnóstico en Thor](validation/m1-runtime.png).

## APK construida

| Dato | Resultado |
| --- | --- |
| Runtime base | `BookerRues9/mkxp-z-android-reworked`, commit `88d16d3fbce67e74a0d219e2ab9e81588184b1a2` |
| Identidad propia | `io.github.adrigm.indigo.diagnostic` |
| Versión | `0.1.0-dev-debug`, `versionCode` 1 |
| ABI incluida | Únicamente `arm64-v8a` |
| SDK mínimo / destino | 21 / 37 |
| Archivo | `indigo-diagnostic-0.1.0-dev-arm64-v8a-debug.apk` |
| Tamaño | 16 140 857 bytes |
| SHA-256 | `4f01618acc74a73e42d361e9461b8884eac1d1c1ec454808300ea84693df0e8f` |

El build verificó manifest, identidad, firma de diagnóstico propia y bibliotecas ELF ARM64. Se comprobaron dependencias de carga y alineación de segmentos de las siete bibliotecas nativas. La APK no incluye recursos ni scripts de Añil.

La primera compilación y una repetición incremental de unos ocho segundos terminaron correctamente. La comparación de ambos archivos APK confirmó el mismo SHA-256. No se ha repetido todavía una compilación limpia e independiente en otro entorno.

## Entorno de compilación utilizado

El reinicio de Windows resolvió el bloqueo inicial `HCS_E_SERVICE_NOT_AVAILABLE`. La distribución dedicada `IndigoBuild` funciona con WSL2 y compila dentro de su sistema de archivos Linux.

| Componente | Versión utilizada o verificada |
| --- | --- |
| WSL / sistema Linux | WSL 3.0.5 / Ubuntu Base 24.04.5 amd64 |
| JDK de compilación | OpenJDK 21; paquete Ubuntu `21.0.13.1+2-1~24.04.1` |
| CMake anfitrión | 3.28.3 |
| Ruby anfitrión | 3.1.6 |
| Ruby ejecutado en Android | 3.1.7, plataforma `aarch64-linux-android-android` |
| NDK | r25c, `25.2.9519653` |
| SDK / Build Tools | `android-37.0`, revisión 2 / 36.0.0 |
| Platform Tools | 37.0.3; revisión real incorporada al lock y verificada |
| Command-line Tools Linux | Archivo fijado `13114758` |
| Android Gradle Plugin / Gradle | 9.5.0 / 9.9.1 |

[environment.lock.json](../environment.lock.json) fija el entorno base. [native-dependencies.lock.json](../native-dependencies.lock.json) fija las fuentes nativas, submódulos, archivos descargados y herramientas. El informe de cada build registra paquetes Ubuntu, hashes de dependencias Maven y fuentes, parches y scripts utilizados.

El wrapper se invoca mediante `bash ./gradlew`, sin cambiar su modo de archivo en cada compilación.

## Prueba del motor y controles

Se desplegó únicamente el fixture original de [diagnostics/runtime-smoke](../diagnostics/runtime-smoke), con RGSS1 y gráficos lógicos de 512 × 384. Se seleccionó **Indigo Runtime Smoke** desde el launcher, que abrió internamente la Activity del motor sin exportarla.

| Prueba | Primera ejecución | Segunda ejecución |
| --- | --- | --- |
| `run_id` | `thor-m1-local` | `thor-m1-audio` |
| Duración solicitada | 90 segundos | 120 segundos |
| Resultado final | `passed` | `passed` |
| Motivo de salida | `duration_reached` | `duration_reached` |
| Frames registrados | 5 369 | 6 960 |
| Tiempo registrado | 89 987 ms | 119 995 ms |
| Eventos de entrada registrados | 57 | 16 |
| Finalización, hora de Madrid | 13:09:38 CET | 13:13:52 CET |

Los dos JSON finales aprobaron sus ocho checks: Ruby/Marshal, escritura y lectura en `System.data_directory`, preparación y actualización gráfica, preparación y consulta de entrada, evento obligatorio y API de audio. Los frames proceden del diagnóstico; no son un benchmark de Añil.

El usuario confirmó que veía la imagen y podía manejar el diagnóstico con el mando físico durante la primera prueba. Los eventos JSON no identifican por sí solos si su origen es físico o sintético; esa confirmación se conserva como observación separada.

## Audio audible

El primer tono de 300 ms fue aceptado por la API, pero el usuario no lo oyó. Con tonos de 440 Hz y 800 ms repetidos cada cinco segundos, la segunda ejecución registró **24 reproducciones aceptadas y cero errores**. El usuario confirmó: «se escucha». Esa observación acredita audibilidad durante esta sesión.

Los JSON originales mantienen `audibility` y `manual_observations` en `not_observed`, porque el fixture no escucha ni observa su propia salida. No se han alterado esos archivos para introducir la confirmación humana.

## Suspensión de pantalla y reanudación

Durante la segunda ejecución se ordenó apagar y volver a encender la pantalla mediante ADB. El log de SDL registró `onPause` a las 13:12:18.570 y `onResume` a las 13:12:21.213 CET. La evidencia JSON avanzó de 1 497 frames antes de la pausa a 1 653 después y, posteriormente, a 2 667.

Tras reanudar, una pulsación larga `LEFT` inyectada mediante ADB se registró en el frame 2 605, a los 46 991 ms. El número de eventos pasó de 15 a 16. Esto comprueba que el bucle y la entrada volvieron a funcionar en ese ciclo corto; esa entrada concreta fue sintética.

La prueba no cubre cierre de tapa, suspensión prolongada, pérdida de pantalla secundaria, todos los botones ni foco entre dos interfaces. Esos casos siguen en el [plan de pruebas](TEST-PLAN.md).

## Evidencia y límites

La [evidencia pública depurada](validation/m1-thor-2026-12-07.json) recoge hashes, comprobaciones y observaciones humanas. La captura muestra únicamente el contenido original del diagnóstico después de reanudar:

![Diagnóstico ARM64 ejecutándose en la Thor](validation/m1-runtime.png)

Los artefactos e informes de build están en `.local/artifacts/`; los JSON originales, capturas y logcat filtrados, en `.local/android-tests/m1-thor/`. Los registros completos son privados y están excluidos de Git. La [validación publicada](validation/m1-thor-2026-12-07.json) contiene una selección depurada.

El estado `device-not-tested` del informe automático de build describe exclusivamente lo que ejecuta la orden de compilación. Las pruebas de dispositivo posteriores se documentan aquí y en sus archivos propios; no se ha reescrito retrospectivamente el informe de build.

Quedan límites de reproducibilidad: los paquetes APT están registrados, pero no fijados a un snapshot; los hashes Maven están recogidos, pero falta una línea base de verificación revisada. La APK usa una firma de diagnóstico y todavía no es una release del juego para usuarios finales.

**M1 acredita el runtime nativo con el fixture propio.** La importación y jugabilidad de Añil, sus partidas y la retirada funcional de su actualizador y Discord siguen pendientes de M2. El panel de doble pantalla y su foco siguen pendientes de M3. La copia privada original de Añil permanece fuera de este diagnóstico.

## Repetir la compilación local

Desde la raíz del proyecto, con PowerShell 7:

```powershell
pwsh -File tools/build-runtime.ps1 -Jobs 12
```

La orden compila y verifica la APK localmente; no la instala ni valida automáticamente el juego. La preparación del fixture y su despliegue están separados mediante `tools/prepare-runtime-smoke.ps1` y `tools/install-runtime-smoke.ps1`. Este último rechaza un destino existente para preservar resultados anteriores. El helper `tools/test-runtime-android.ps1` verifica instalación y Activity/proceso; abrir el launcher no equivale a ejecutar el motor.

## Fuentes

- [Scripts de preparación y compilación](../tools/linux/) y [verificación de fuentes y APK](../tools/runtime-build.py).
- [Entorno Android inspeccionado](android-environment.md) y [evaluación del runtime base](runtime-evaluation.md).
- [Microsoft: instalación de WSL](https://learn.microsoft.com/windows/wsl/install), [WSL 3.0.5](https://github.com/microsoft/WSL/releases/tag/3.0.5) y [Ubuntu Base y checksums](https://cdimage.ubuntu.com/ubuntu-base/releases/24.04/release/).
