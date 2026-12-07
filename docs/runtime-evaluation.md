# Evaluación del runtime Android

Auditoría del 7 de diciembre de 2026. Repositorio evaluado: [BookerRues9/mkxp-z-android-reworked](https://github.com/BookerRues9/mkxp-z-android-reworked), commit [`88d16d3fbce67e74a0d219e2ab9e81588184b1a2`](https://github.com/BookerRues9/mkxp-z-android-reworked/commit/88d16d3fbce67e74a0d219e2ab9e81588184b1a2). La copia de inspección está en `.local/upstream/` y se excluye de la publicación.

## Decisión provisional

Es una base razonable para la primera prueba: proporciona una aplicación Android con motor C++/SDL y Ruby, carga juegos RGSS y permite importar los datos del usuario. Hay que demostrar la compatibilidad con la copia concreta de Añil antes de adoptar definitivamente el motor.

El resultado sería un port con runtime compilado para Android ARM64, conservando los scripts y datos del juego. No convierte automáticamente Ruby en Kotlin ni recompila el ejecutable Windows. El acompañante de la pantalla inferior sí se implementaría con interfaz Android.

## Evidencia del código

| Área | Ruta en el commit auditado | Consecuencia |
| --- | --- | --- |
| Entrada Android | `app/src/main/java/com/hatkid/mkxpz/launcher/LauncherActivity.java` | Biblioteca e importación; puede simplificarse para un único juego. |
| Ejecución | `app/src/main/java/com/hatkid/mkxpz/MainActivity.java` | Extiende `SDLActivity`; prepara ruta, configuración, controles y parches antes de cargar SDL. |
| Aislamiento | `app/src/main/AndroidManifest.xml` | `MainActivity` vive en `:game`; el proceso termina al cerrar porque Ruby no se reinicializa. El acompañante debe respetar ese ciclo de vida. |
| Motor | `app/jni/mkxp-z/src/main.cpp`, `app/jni/mkxp-z.mk` | Entrada C++ y biblioteca `mkxp-z`, enlazada con SDL, OpenAL y Ruby. |
| Scripts adicionales | `app/jni/mkxp-z/src/config.cpp`, `app/jni/mkxp-z/binding/binding-mri.cpp` | `preloadScript` se ejecuta antes de los scripts del juego; sirve para instalar adaptadores sin publicar ni modificar el paquete original. |
| Puente existente | `app/jni/mkxp-z/binding/android-binding.cpp`, `MainActivity.java` | `Android.bridge(cmd, arg)` llama mediante JNI a `MainActivity.bridge(String, byte[])`, que devuelve bytes a Ruby. Actualmente despacha funciones de OneShot. |
| Compatibilidad Windows | `app/src/main/assets/patches/win32api.rb` | Sustituye algunas llamadas y devuelve cero para las desconocidas; no equivale a disponer de las DLL Windows. |

Fuentes: [MainActivity](https://github.com/BookerRues9/mkxp-z-android-reworked/blob/88d16d3fbce67e74a0d219e2ab9e81588184b1a2/app/src/main/java/com/hatkid/mkxpz/MainActivity.java), [manifest](https://github.com/BookerRues9/mkxp-z-android-reworked/blob/88d16d3fbce67e74a0d219e2ab9e81588184b1a2/app/src/main/AndroidManifest.xml), [binding Android](https://github.com/BookerRues9/mkxp-z-android-reworked/blob/88d16d3fbce67e74a0d219e2ab9e81588184b1a2/app/jni/mkxp-z/binding/android-binding.cpp), [carga de scripts](https://github.com/BookerRues9/mkxp-z-android-reworked/blob/88d16d3fbce67e74a0d219e2ab9e81588184b1a2/app/jni/mkxp-z/binding/binding-mri.cpp).

## Toolchain declarada y verificación

| Componente | Versión declarada |
| --- | --- |
| ABI inicial del port | `arm64-v8a` (selección del proyecto; upstream ofrece cuatro ABI) |
| SDK de compilación / destino upstream | 37 / 37 |
| SDK mínimo upstream | 19; ARM64 necesita al menos 21 |
| Build Tools | 36.0.0 |
| NDK | 25.2.9519653, r25c |
| Android Gradle Plugin / Gradle | 9.5.0 / 9.9.1 |
| JDK de compilación / nivel Java | 21 / 17 |
| Ruby destino / Ruby anfitrión | Rama `mkxp-z-3.1.7` / 3.1 |

Las versiones proceden de [`deps.json`](https://github.com/BookerRues9/mkxp-z-android-reworked/blob/88d16d3fbce67e74a0d219e2ab9e81588184b1a2/deps.json), [`app/build.gradle`](https://github.com/BookerRues9/mkxp-z-android-reworked/blob/88d16d3fbce67e74a0d219e2ab9e81588184b1a2/app/build.gradle) y el wrapper. SDL está fijado a `release-2.32.10`; SDL_image a `release-2.8.12`; SDL_ttf a `release-2.24.0`; SDL_sound a `v2.0.6`; OpenAL a `1.24.3`; OpenSSL a `openssl-3.5.9`; PhysicsFS a `release-3.2.0`. El resto de versiones nativas también figura en ese manifiesto.

Se verificaron respuestas HTTP 200 para la [distribución Gradle](https://services.gradle.org/distributions/gradle-9.9.1-bin.zip) y el [POM de AGP en Google Maven](https://dl.google.com/dl/android/maven2/com/android/tools/build/gradle/9.5.0/gradle-9.5.0.pom). El [catálogo oficial del SDK](https://dl.google.com/android/repository/repository2-3.xml) anuncia plataformas `android-37.0`, `37.1` y `37.2`, NDK r25c y Build Tools 36.0.0. Estas comprobaciones confirman disponibilidad, no una compilación local.

El [workflow Android del commit auditado](https://github.com/BookerRues9/mkxp-z-android-reworked/actions/runs/47416996445) terminó correctamente el 4 de diciembre de 2026. Es evidencia de la compilación upstream en Ubuntu; no demuestra que Añil arranque ni que funcionen las dos pantallas. Esta auditoría no compiló ni instaló ese APK.

En Windows, [`build.ps1`](https://github.com/BookerRues9/mkxp-z-android-reworked/blob/88d16d3fbce67e74a0d219e2ab9e81588184b1a2/build.ps1) usa Docker con una imagen Linux. Las dependencias requieren herramientas de compilación, CMake, autotools, pkg-config, bison, xxd, Ruby y Python; después `ndk-build` y Gradle generan el APK. Tener Android Studio instalado no acredita que toda esta cadena esté disponible. Para este proyecto se preparará Docker Linux o Ubuntu/WSL2 en este PC: las PR y releases se compilarán localmente, sin GitHub Actions. Primera compilación propuesta: únicamente ARM64, mediante el script real `tools/build-android.sh arm64-v8a`; el README upstream contiene varios nombres de comandos deformados y conviene seguir los archivos ejecutables y el workflow como referencia de comandos, sin ejecutarlo en nuestro repositorio.

## Puente propuesto para el acompañante

Se ampliaría el puente existente con un espacio de comandos propio, por ejemplo `indigo.snapshot` e `indigo.poll_actions`. Son nombres propuestos, todavía sin implementar.

1. Un adaptador Ruby cargado mediante `preloadScript` instala los hooks una vez definidas las clases del juego. El preload ocurre antes de esas definiciones; no puede asumir que `Scene_Map`, el entrenador o el combate ya existen.
2. Desde el hilo del juego, el adaptador obtiene un snapshot de equipo, escena y mapa, lo serializa en un contrato versionado y llama a `Android.bridge`. Evita emitir cada frame cuando los datos no cambian.
3. Java valida tamaño y versión, actualiza un almacén de estado y publica la UI en el hilo principal Android. La llamada de Ruby no debe esperar a que el usuario toque la pantalla ni al dibujo de la UI.
4. Los botones inferiores escriben acciones en una cola acotada. Ruby las recoge mediante otra llamada al puente y las ejecuta en puntos seguros del bucle de juego.
5. Cada acción incluye identificador, contexto y respuesta de aceptación o rechazo. Seleccionar un movimiento o cambiar el equipo reutiliza las reglas del juego; la UI Android no cambia objetos Ruby desde otro hilo ni edita el guardado.

Esto ofrece intercambio en ambos sentidos aprovechando una función de solicitud/respuesta ya existente. La cola, el contrato, las validaciones, el almacén y los hooks específicos son trabajo nuevo. Para una primera demostración, el panel será de solo lectura y mostrará equipo y mapa; las acciones de combate se incorporan después de comprobar sincronización y foco.

## Dos pantallas: decisión que debe probarse en Thor

Hay que enumerar displays, sus flags y la admisión de actividades antes de escoger la API. No se debe suponer que la pantalla inferior tiene ID 1.

La documentación de [`Presentation`](https://developer.android.com/reference/android/app/Presentation) limita las presentaciones en displays internos anteriores a Android 16. Sin embargo, la [auditoría de esta Thor](android-environment.md) encontró Android 13 y una secundaria `INTERNAL` anunciada por el firmware con `FLAG_PRESENTATION` y en la categoría de presentación. Esta particularidad requiere una prueba real. La vía inicial propuesta es una `CompanionActivity` Android sobre el display elegido con [`ActivityOptions.setLaunchDisplayId`](https://developer.android.com/reference/android/app/ActivityOptions#setLaunchDisplayId(int)), tras comprobar `FEATURE_ACTIVITIES_ON_SECONDARY_DISPLAYS` e `isActivityStartAllowedOnDisplay`. Se comparará con `Presentation` antes de fijar la solución.

La actividad del acompañante debería compartir el proceso `:game` con el runtime para evitar IPC innecesario. Debe coordinarse el foco para que tocar abajo no pause el motor SDL de arriba, liberarse los botones al perder foco y cerrarse el panel al salir del juego. Hay que comprobar además suspensión, cierre de tapa, rotación, cambio de pantalla y retorno a una sola pantalla. Estas son hipótesis de diseño hasta probar el APK en el dispositivo.

## Riesgos antes de adoptar la base

- **Versiones concretas de Ruby/mkxp-z:** esta copia utiliza Essentials 21.1 y ya incluye un Ruby 3.1 de Windows; la etiqueta RGSS1 no implica que necesite Ruby 1.8. Hay que comprobar las extensiones del mkxp-z esperado por Añil y los módulos que carga el plugin de utilidades desde `Ruby Library 3.3.0`. El soporte RGSS1 del candidato no prueba por sí solo equivalencia de runtime, bibliotecas ni guardados.
- **Windows:** el parche genérico responde cero a teclas consultadas mediante `GetAsyncKeyState` y a funciones desconocidas. Puede permitir arrancar y fallar después en controles, audio o funciones de DLL. Se deben sustituir las llamadas necesarias de forma explícita.
- **Datos y rutas:** Linux/Android distingue mayúsculas; es necesario comprobar referencias, acentos, fuentes, RTP y carga de recursos. La importación debe conservar los originales y separar partidas de recursos.
- **Preload y control de flujo:** los menús y combates pueden tener bucles propios. Los hooks deben funcionar también durante esos bucles y no asumir que todo pasa por `Scene_Map.update`.
- **Reproducibilidad:** fijar el commit del runtime no basta para fijar las dependencias, porque `get_deps.sh` descarga tags e incluso una rama Ruby. Hay que registrar los SHA resueltos, hashes de tarballs y herramientas antes de producir versiones del port.
- **Permisos y firma:** upstream solicita acceso amplio al almacenamiento y permisos de OneShot, y puede firmar una versión release con clave debug. El port debe preferir importación mediante SAF, retirar funciones ajenas y usar una firma propia para sus versiones distribuibles.

## Licencias y fijación de dependencias

El [`LICENSE` de la raíz](https://github.com/BookerRues9/mkxp-z-android-reworked/blob/88d16d3fbce67e74a0d219e2ab9e81588184b1a2/LICENSE) contiene GPLv3. El motor conserva [`COPYING` GPLv2](https://github.com/BookerRues9/mkxp-z-android-reworked/blob/88d16d3fbce67e74a0d219e2ab9e81588184b1a2/app/jni/mkxp-z/COPYING) y cabeceras que permiten GPLv2 o posterior; el texto del README también habla de GPLv2 o posterior. La política conservadora para el nuevo código integrado es GPLv3, conservando avisos y licencias de cada dependencia. Antes de distribuir binarios se debe reunir el código fuente correspondiente y las instrucciones de compilación de todos los componentes incluidos.

La licencia del motor no concede derechos sobre los gráficos, música, datos ni scripts de Añil o Pokémon. El repositorio público contiene código propio y documentación; los archivos del juego se importan localmente.

Primero se registrará el commit auditado en un manifiesto del proyecto, sin descargar `main` automáticamente. Tras superar la prueba de compatibilidad se añadirá un submódulo fijado a ese SHA o un fork con historial y parches pequeños, junto con un lock de las dependencias transitivas. PokeDaisy se utiliza como referencia funcional; no se ha copiado su código ni sus recursos.

## Ruta mínima de validación

1. Compilar el runtime ARM64 fijado y arrancar la copia local: título, partida nueva, mapa, combate y guardar/cargar.
2. Crear una prueba de dos actividades que muestre contenido independiente en cada pantalla y confirme tacto, mando, foco y suspensión.
3. Conectar un snapshot de solo lectura del equipo; después mapa y estado de combate.
4. Añadir acciones de menú y combate con confirmación del hilo Ruby y pruebas de regresión de guardado.

Si el primer paso revela incompatibilidades grandes, registrar el fallo y evaluar otra versión de Ruby/mkxp antes de construir toda la interfaz inferior sobre una base que aún no ejecuta el juego.
