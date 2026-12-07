# Entorno Android y AYN Thor

Registro del 7 de diciembre de 2026. La auditoría inicial fue de solo lectura; después M1 preparó WSL2, compiló e instaló una APK propia y ejecutó dos diagnósticos con resultado `passed`. El usuario confirmó imagen, mando físico y audio audible. Véanse [estado M1](M1-STATUS.md), [validación depurada](validation/m1-thor-2026-12-07.json) y [captura revisada](validation/m1-runtime.png). Añil y el panel de dos pantallas todavía no se han probado.

Este informe omite números de serie, identificadores físicos de pantallas, huellas RSA, direcciones de red, cuentas y aplicaciones personales.

## Herramientas del equipo

| Componente | Resultado observado |
| --- | --- |
| Android Studio | Instalado; build `AI-262.10968.63.2622.17032966` |
| Java incluido en Android Studio | OpenJDK `25.0.4.1`; el build Linux utiliza JDK 21 |
| Android SDK | Instalado en la ruta habitual `%LOCALAPPDATA%\Android\Sdk` |
| Platform Tools / ADB | `37.0.3-16887417`; ADB `1.0.41` |
| Plataforma SDK | `android-37.0`, Android 17 / API 37.0, revisión 2 según `source.properties` |
| Build Tools | `36.0.0` |
| Emulador e imagen | Instalados; imagen Google Play x86_64 API 37.0 |
| NDK y CMake del SDK Windows | No encontrados en las rutas inspeccionadas inicialmente; el build usa NDK y CMake dentro de WSL2 |
| Command-line Tools / sdkmanager Windows | No encontrados en el SDK inspeccionado inicialmente; instalados en la cadena Linux dedicada |
| Gradle | Se utiliza el wrapper fijado del runtime dentro de WSL2 |
| Docker / WSL | Build ejecutado con WSL 3.0.5 y Ubuntu Base 24.04.5 amd64; no se utilizó Docker |
| Git y GitHub CLI | Disponibles; GitHub CLI tiene una sesión válida |

En la auditoría inicial de Windows, ADB y Java no estaban en `PATH` y no estaban definidas `ANDROID_HOME`, `ANDROID_SDK_ROOT` o `JAVA_HOME`; se usaron rutas absolutas. Los scripts de compilación configuran sus propias variables dentro de Linux. Las instalaciones de Windows y WSL2 son entornos separados.

## Cadena Linux utilizada en M1

Tras el reinicio requerido por VirtualMachinePlatform, la distribución WSL2 dedicada arrancó y completó una compilación ARM64 y una repetición incremental. La APK resultante se instaló como `io.github.adrigm.indigo.diagnostic`, con una firma de diagnóstico propia.

| Componente Linux | Resultado verificado |
| --- | --- |
| JDK | OpenJDK 21; paquete Ubuntu `21.0.13.1+2-1~24.04.1` |
| CMake anfitrión | 3.28.3 |
| Ruby anfitrión / destino Android | 3.1.6 / 3.1.7 |
| NDK | `25.2.9519653` / r25c |
| SDK de compilación / Build Tools | `android-37.0`, revisión 2 / 36.0.0 |
| Platform Tools | 37.0.3, fijados y verificados |
| Command-line Tools | Archivo Linux `13114758`, con hash fijado |
| AGP / Gradle Wrapper | 9.5.0 / 9.9.1 |

Las fuentes y versiones están en [environment.lock.json](../environment.lock.json), [native-dependencies.lock.json](../native-dependencies.lock.json) y los [scripts Linux](../tools/linux/). La [evaluación del runtime](runtime-evaluation.md) conserva la auditoría del commit base. Los informes privados del build registran paquetes y hashes reales; APT todavía no está congelado a un snapshot y falta revisar la línea base de verificación Maven. Las compilaciones se ejecutan en este PC, sin GitHub Actions.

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

Se compiló e instaló la variante `arm64-v8a`. El diagnóstico original ejecutó Ruby/SDL, gráficos, entrada y audio en este dispositivo; véase [M1](M1-STATUS.md). Esta prueba del motor no acredita todavía compatibilidad con los scripts, recursos o partidas de Añil.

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

En M1 el usuario confirmó el manejo con el mando físico y el primer diagnóstico registró 57 eventos de entrada. Tras un ciclo corto de apagado y encendido de pantalla, el motor siguió avanzando y registró una entrada adicional inyectada por ADB. Son comprobaciones concretas de esa sesión; siguen pendientes cobertura de todos los controles, zonas muertas, repetición, tacto simultáneo y foco al tocar la otra pantalla.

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

- [Estado M1](M1-STATUS.md): APK, SHA-256, toolchain utilizada y pruebas Android ejecutadas.
- [Lock de entorno](../environment.lock.json), [lock de dependencias nativas](../native-dependencies.lock.json) y [verificador del build](../tools/runtime-build.py).
- [Android: Presentation](https://developer.android.com/reference/android/app/Presentation): ventana asociada a otra pantalla, selección del display y restricciones de política.
- [Android: DisplayManager](https://developer.android.com/reference/android/hardware/display/DisplayManager): enumeración de pantallas y categoría de presentación.
- [AOSP: política de lanzamiento de actividades](https://source.android.com/docs/core/display/multi_display/activity-launch): selección de pantalla y restricciones de lanzamiento.
