# Entorno Android y AYN Thor

Este informe conserva la auditoría inicial. Durante M1 se instaló WSL 3.0.5 y se habilitó VirtualMachinePlatform; Windows requiere reiniciar antes de iniciar Linux. El estado posterior y las pruebas efectivamente ejecutadas están en [M1-STATUS.md](M1-STATUS.md).

Auditoría de solo lectura realizada el 7 de diciembre de 2026. No se instaló ninguna aplicación ni se modificaron ajustes del dispositivo. Este informe omite números de serie, identificadores físicos de pantallas, huellas RSA, direcciones de red, cuentas y aplicaciones personales.

## Herramientas del equipo

| Componente | Resultado observado |
| --- | --- |
| Android Studio | Instalado; build `AI-262.10968.63.2622.17032966` |
| Java incluido en Android Studio | OpenJDK `25.0.4.1` |
| Android SDK | Instalado en la ruta habitual `%LOCALAPPDATA%\Android\Sdk` |
| Platform Tools / ADB | `37.0.3-16887417`; ADB `1.0.41` |
| Plataforma SDK | `android-37.0`, Android 17 / API 37.0, revisión 2 según `source.properties` |
| Build Tools | `36.0.0` |
| Emulador e imagen | Instalados; imagen Google Play x86_64 API 37.0 |
| NDK y CMake del SDK | No encontrados en las rutas estándar del SDK |
| Command-line Tools / sdkmanager | No encontrados en el SDK inspeccionado |
| Gradle | Sin comando global ni distribuciones en la caché estándar inspeccionada |
| Docker / WSL | Docker no está en `PATH`; `wsl --list --quiet` informa que WSL no está instalado |
| Git y GitHub CLI | Disponibles; GitHub CLI tiene una sesión válida |

ADB y Java no estaban en `PATH`; tampoco estaban definidas `ANDROID_HOME`, `ANDROID_SDK_ROOT` o `JAVA_HOME`. Se usaron rutas absolutas para la auditoría. La ausencia de una instalación en estas rutas no descarta otras instalaciones fuera de ellas.

La cadena de compilación aún debe prepararse conforme a los requisitos de la revisión elegida de mkxp-z Android. El candidato incluye Gradle Wrapper y declara JDK 21, NDK r25c y SDK 37; véase [evaluación del runtime](runtime-evaluation.md). Falta preparar esas herramientas y el entorno Linux de dependencias nativas. CMake se utiliza en esa cadena de dependencias; no es necesariamente una instalación adicional del SDK de Windows.

No se instalaron dependencias durante esta entrega de planificación. Por preferencia del usuario, M1 preparará la cadena en este PC con WSL2 o Docker Linux local; no se usarán compilaciones de GitHub Actions. Cualquier paso de instalación que requiera intervención del usuario se identificará entonces.

## Dispositivo comprobado

La conexión pasó de `unauthorized` a `device` después de que el usuario autorizara la depuración USB en la consola.

| Dato | Resultado |
| --- | --- |
| Fabricante y modelo | AYN / AYN Thor |
| Sistema | Android 13 / API 33 |
| ABI anunciadas | `arm64-v8a`, `armeabi-v7a`, `armeabi` |
| SoC anunciado | `QCS8550` |
| GPU y API gráfica | Qualcomm Adreno 740 / OpenGL ES 3.2 |
| Actividades en pantallas secundarias | Función `android.software.activities_on_secondary_displays` anunciada |

El primer objetivo de compilación propuesto es `arm64-v8a`. Las ABI anunciadas y OpenGL ES son evidencia del dispositivo; no constituyen una prueba de arranque del motor.

## Pantallas

| Dato | Pantalla principal | Pantalla secundaria |
| --- | --- | --- |
| Nombre del sistema | Pantalla integrada | Screen-2 |
| ID lógico observado | `0` | `4` |
| Tamaño lógico en horizontal | 1920 × 1080 | 1240 × 1080 |
| Tamaño nativo informado | 1080 × 1920 | 1080 × 1240 |
| Densidad lógica informada | 369 dpi | 369 dpi |
| Modos anunciados | Aproximadamente 60 y 120 Hz | Aproximadamente 60 y 120 Hz |
| Tipo de display informado | `INTERNAL` | `INTERNAL` |
| Flags relevantes | `FLAG_TRUSTED` | `FLAG_TRUSTED`, `FLAG_PRESENTATION` |
| Viewport táctil | `INTERNAL`, asociado a display 0 | `EXTERNAL`, asociado a display 4 |

`cmd display get-displays android.hardware.display.category.PRESENTATION` devolvió **Screen-2** como pantalla válida. Es una señal concreta de que este firmware expone la segunda pantalla para presentaciones. Los IDs lógicos son valores de esta sesión: el código debe enumerar las pantallas, observar sus cambios y permitir seleccionar su función; no debe fijar el número `4`.

El sistema informó áreas disponibles para aplicaciones algo menores por sus barras. La interfaz debe usar métricas e insets de su propia ventana. La asignación visual a pantalla superior e inferior, el modo inmersivo y el tacto real se confirmarán con una aplicación de prueba.

## Entrada

- El sistema reconoce dos dispositivos táctiles con viewports independientes que corresponden a las dos pantallas.
- El mando integrado aparece como `Odin Controller`, con fuentes `KEYBOARD | GAMEPAD | JOYSTICK`.
- El mapa de teclas del firmware incluye DPAD, botones A/B/X/Y, L1/R1/L2/R2, START/SELECT y pulsaciones de sticks; también declara ejes Android estándar.
- Se detectaron ejes `X`, `Y`, `HAT_X` y `HAT_Y` con intervalos normalizados en el dispositivo de mando.

Esto comprueba la exposición de entradas por Android. Aún se deben comprobar pulsaciones físicas, zonas muertas, repetición, tacto simultáneo y qué sucede con el foco del juego al tocar la otra pantalla.

## Prueba de concepto recomendada

1. Enumerar pantallas con `DisplayManager`; mostrar nombre, tamaño, estado y rol elegido, sin identificadores físicos.
2. Abrir la superficie del juego en la principal y una actividad secundaria con `ActivityOptions.setLaunchDisplayId`, previa consulta a `isActivityStartAllowedOnDisplay` donde esté disponible. Probar primero con datos ficticios, sin recursos del juego.
3. Comparar con una `Presentation` nativa sencilla en la candidata secundaria: el firmware anuncia elegibilidad, pero siguen pendientes la política real de ventanas, el tacto y el foco. La elección final se hará tras la prueba.
4. Compartir un único estado y una cola de comandos entre la interfaz secundaria y el motor; no iniciar una segunda instancia del juego.
5. Comprobar controles, suspensión y reanudación, apagado de la segunda pantalla, selección de roles y recuperación a una sola pantalla.

La elegibilidad de `Screen-2` se ha observado mediante ADB; todavía no se ha probado `Presentation.show()` ni el lanzamiento de una actividad en ella. La documentación Android advierte de restricciones de política para ventanas en pantallas secundarias y, en particular, de pantallas internas. La decisión final depende de la prueba en este firmware.

## Comandos reproducibles de consulta

Ejemplo PowerShell con un único dispositivo autorizado. Estos comandos consultan información; los resultados completos de `dumpsys` se deben revisar y depurar antes de publicarlos.

```powershell
$adbTool = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
& $adbTool version
& $adbTool get-state
& $adbTool shell getprop ro.product.manufacturer
& $adbTool shell getprop ro.product.model
& $adbTool shell getprop ro.build.version.release
& $adbTool shell getprop ro.build.version.sdk
& $adbTool shell getprop ro.product.cpu.abilist
& $adbTool shell getprop ro.soc.model
& $adbTool shell dumpsys SurfaceFlinger | Select-String 'GLES:'
& $adbTool shell pm list features |
    Select-String 'activities_on_secondary_displays|opengles|vulkan'
& $adbTool shell cmd display get-displays android.hardware.display.category.PRESENTATION
& $adbTool shell dumpsys display
& $adbTool shell dumpsys input
& $adbTool shell cat /system/usr/keylayout/Vendor_2020_Product_0111.kl
```

## Referencias primarias

- [Android: Presentation](https://developer.android.com/reference/android/app/Presentation): ventana asociada a otra pantalla, selección del display y restricciones de política.
- [Android: DisplayManager](https://developer.android.com/reference/android/hardware/display/DisplayManager): enumeración de pantallas y categoría de presentación.
- [AOSP: política de lanzamiento de actividades](https://source.android.com/docs/core/display/multi_display/activity-launch): selección de pantalla y restricciones de lanzamiento.
