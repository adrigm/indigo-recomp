# Arquitectura

Estado a 11 de diciembre de 2026, versión 0.3.0-beta.1. Este documento describe lo que hay implementado. El detalle de cada hito está en los registros `M*-STATUS.md`, en el [protocolo del panel](bridge-protocol.md) y en los PR de cada fase.

## Componentes

| Capa | Qué hace | Dónde |
| --- | --- | --- |
| App Android | Arranque directo al juego, asistente de importación, Ajustes, actualizaciones y copias de partidas | `android/app/` |
| Motor | mkxp-z para ARM64 en el commit fijado, con SDL y Ruby; ejecuta los scripts de Añil en la pantalla de arriba | [runtime.lock.json](../runtime.lock.json), `patches/runtime/` |
| Adaptadores Ruby | Se cargan con el juego. Publican lo que enseña el panel y ejecutan sus órdenes con las funciones del propio juego | `android/adapter/` |
| Puente | `Android.bridge` (JNI): estado en JSON del juego al panel y una orden cada vez del panel al juego, con sesión y revisión | `PartyBridge`, `TeamFeed`, `ExplorationBridge` |
| Panel | La pantalla de abajo, al estilo de PokeDaisy: barra de estado, pestañas abajo (Inicio, Equipo, Dex, Mapa, Mochila, Más, Ajustes), vistas superpuestas (resumen, tarjeta, reglas) y combate | `android/companion/` |

Hay un solo motor y una sola partida. El juego corre en el proceso `:game` y el panel vive en ese mismo proceso, así que no hace falta IPC entre ellos. Ajustes, el asistente y las actualizaciones corren en el proceso principal de la app.

## Arranque e importación

`HomeActivity` es el icono de la app. Si existe la copia preparada en `files/games/anil`, abre el juego en sus pantallas. Si no, el asistente pide el ZIP o la carpeta del juego con el selector de Android. `AnilPreparation` copia los recursos que el juego necesita y `AnilBundles` transforma los bundles de scripts: retira el actualizador y Discord y verifica el resultado con los digests fijados en `bundle-lock.json`. El original no se modifica. La copia lleva además el perfil Android de la app (`mkxp.json`, `indigo-android.rb`, que pasa los relojes del motor a segundos, y dos bibliotecas de Ruby); antes de cada arranque la app lo reescribe si la versión instalada trae otro. El asistente acepta dos ediciones, cada una con sus hashes en el lock: la descarga española v4.14 y la traducción al inglés Pokémon Indigo 4.0.2 EN-6. La copia preparada es una sola y su registro (`indigo-prepared.json`) dice qué edición tiene. Las partidas viven aparte, en `files/saves/indigo-anil` (española) o `files/saves/indigo-anil-en` (inglesa), y sobreviven a una reimportación, a un cambio de edición y a las actualizaciones.

## Idioma

La app habla español o inglés: el asistente, Ajustes, las copias de partidas, las actualizaciones, el menú lateral del juego y el panel de abajo. Cada texto está en el código como una pareja, `Lang.t("Guardar", "Save")`, porque el panel dibuja casi todo su texto sin recursos de Android. Con «Automático» (Ajustes › Idioma · Language) manda el idioma en que corre el juego: la edición inglesa deja elegir Español o English al empezar y en la pantalla de carga, y el adaptador lo comunica en `look.language`. Si el juego no informa (la edición española no tiene selector), manda la edición de la copia preparada y, sin copia, el idioma del dispositivo. Los dos procesos comparten las preferencias `indigo_language` (la elección de Ajustes), `indigo_game_language` (lo que dijo el juego) e `indigo_edition_language` (la edición preparada); `GameSettings.refreshLanguage` aplica la combinación.

En el proceso del juego, `GameDisplays` aplica también ese idioma a los recursos de Android de la actividad, para que el menú lateral del motor (en inglés con traducción al español) no siga al dispositivo, y lo reconstruye si el idioma cambia durante la partida. Al motor se le pasa siempre el título «Pokémon Añil»: mkxp-z adivina la codificación del título y con «Pokémon Indigo» se cerraba al leer `Game.ini`. Con la app en inglés, el panel usa las imágenes de interfaz que la edición inglesa trae aparte en `Graphics/Translations/English` («HP» y «Lv.» en vez de «PS» y «Nv.», los tipos), cuando tienen la misma altura que la original; el juego no las carga.

Los adaptadores de Ruby escriben unos pocos textos propios (el menú de pausa en el panel, las filas y los avisos del combate). `indigo_lang.rb`, que se carga antes que los demás, lee `Settings::LANGUAGES[$PokemonSystem.language]` para el idioma del juego y pregunta a la app el suyo con `indigo.language`. Lo que se ve en el panel sigue a la app (`Lang.t`), y lo que muestra el propio juego, como la pregunta antes de Salir, sigue al juego (`Lang.game_t`). No usan `_INTL`: la traducción inglesa está indexada por el texto español y palabras cortas como «Guardar» significan otra cosa allí. Los nombres que da el juego (objetos, bolsillos, Pokédex, métodos de encuentro) llegan como el juego los da.

## Pantallas y entrada

`GameDisplays` descubre las pantallas en cada arranque y abre el panel como una `Presentation` en la de abajo. `DisplayRouting` guarda la elección de Ajustes › Pantallas para el siguiente arranque. La `Presentation` nunca toma el foco: las teclas llegan por la ventana del juego, y `MainActivity` se las da primero al panel cuando el mando está en él (B en el mapa, R1 o Select). L1 llega siempre al juego, que lo usa para su turbo. L2/R2 nunca llegan al juego: mientras se mantienen, `GameDisplays.runHeld()` responde a `indigo.run.held` y el adaptador hace que `Game_Player#can_run?` vea pulsado el botón de correr del juego. Así un toque abajo no le quita el mando al juego. Sin segunda pantalla, el juego funciona con sus menús originales.

## Mapa panorámico

`indigo_widescreen.rb` agranda la pantalla del juego a 684×384 (16:9 a la altura del juego) mientras se ve el mapa, y la devuelve a 512×384 para todo lo que se dibujó para 4:3. El mapa ya se dibuja con `Graphics.width`, así que enseña más casillas sin estirarse. El adaptador:

- Llama a `Graphics.resize_screen` y después a `Graphics.fixed_aspect_ratio = true`. En Android la ventana nunca cambia de tamaño, y sin esa segunda llamada mkxp-z no reajusta la imagen a la pantalla.
- Cambia `Game_Player::SCREEN_CENTER_X` y mueve `$game_map.display_x` en el mismo paso, para que la cámara siga con el jugador en el centro. Si un evento había movido la cámara, conserva el mismo centro.
- Crea las casillas del mapa (`TilemapRenderer`) siempre para el ancho panorámico, de modo que el ajuste se puede cambiar en marcha, y ajusta los visores que el mapa crea una sola vez (panorama, destellos e imágenes, estas centradas en 4:3).
- Pasa a 4:3 dentro de los fundidos (`pbFadeOutIn` y sus variantes), desde el primer fotograma de la transición de un combate hasta que acaba lo que le sigue (una evolución), mientras hay imágenes de evento en pantalla, y al abrir pantallas que el juego dibuja sobre el mapa sin fundido: el menú de pausa original, las tiendas, la pantalla de objeto clave, el Salón de la Fama, el Radar y otras de Añil.
- No cambia de ancho mientras hay un texto abierto: la caja de texto conserva el ancho con el que se abrió.

## Flujo de datos

1. El panel pide una sección (`home`, `team`, `map`, `bag`, `battle`, `summary`, `card`, `dex`, `dexentry` o `rules`).
2. En el hilo del juego, `indigo_party.rb` construye el estado de esa sección a partir de copias de los objetos del juego y lo publica solo si ha cambiado.
3. Java lo convierte en un estado inmutable y la página lo dibuja.
4. Un toque o un botón produce una orden tipada con la sesión y la revisión que veía el panel. `indigo_exploration_commands.rb` la ejecuta en un punto seguro del hilo del juego, con las mismas funciones que usan sus menús, y publica el resultado.

El panel no escribe la partida ni accede a objetos Ruby. Una orden con una revisión antigua o de otra sesión se rechaza. Guardar sigue siendo cosa del menú del juego.

## Dibujo

Cada página dibuja en píxeles del juego y se amplía por un factor entero sin suavizado: en la pantalla de abajo de la Thor (1240×1080) es ×2. Las fuentes, marcos de ventana, iconos, sprites y sonidos se leen en ejecución de la copia importada (`GameFiles`, `GameArt`). Si falta un recurso, el panel usa una paleta índigo propia. Nada del juego va en el repositorio ni en la APK.

## Actualizaciones

La app tiene identidad, firma y canal de releases propios, definidos en [project.json](../project.json). Una actualización sustituye la app, el runtime y los adaptadores, y conserva el juego importado y las partidas. Los pasos están en [actualizaciones propias](UPDATES.md).

## Rendimiento

El juego va a 40 fps, el ritmo de Essentials, con el panel abierto. El panel guarda cada página en capas y solo vuelve a dibujar lo que cambia. Los fps se miden con SurfaceFlinger sobre la capa del juego; `tools/bench-screens.ps1` captura cada vista y `tools/soak-test.ps1` repite las vistas durante horas mientras mide fps, temperatura y memoria.

## Fuentes de las decisiones

- [Presentation](https://developer.android.com/reference/android/app/Presentation): restricciones y ciclo de vida.
- [Storage Access Framework](https://developer.android.com/guide/topics/providers/document-provider): selección de documentos por el usuario.
- [PokeDaisy, pantallas y dispositivos](https://pokedaisy.com/docs/devices/): referencia funcional del reparto entre juego y panel; no se ha integrado código suyo.
