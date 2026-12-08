# Arquitectura

Estado a 8 de diciembre de 2026, versión 0.2.0-beta.1. Este documento describe lo que hay implementado. El detalle de cada hito está en los registros `M*-STATUS.md`, en el [protocolo del panel](bridge-protocol.md) y en los PR de cada fase.

## Componentes

| Capa | Qué hace | Dónde |
| --- | --- | --- |
| App Android | Arranque directo al juego, asistente de importación, Ajustes, actualizaciones y copias de partidas | `android/app/` |
| Motor | mkxp-z para ARM64 en el commit fijado, con SDL y Ruby; ejecuta los scripts de Añil en la pantalla de arriba | [runtime.lock.json](../runtime.lock.json), `patches/runtime/` |
| Adaptadores Ruby | Se cargan con el juego. Publican lo que enseña el panel y ejecutan sus órdenes con las funciones del propio juego | `android/adapter/` |
| Puente | `Android.bridge` (JNI): estado en JSON del juego al panel y una orden cada vez del panel al juego, con sesión y revisión | `PartyBridge`, `TeamFeed`, `ExplorationBridge` |
| Panel | La pantalla de abajo: pestañas Inicio, Equipo, Mapa y Bolsa, vistas superpuestas (resumen, tarjeta, Pokédex, reglas) y combate | `android/companion/` |

Hay un solo motor y una sola partida. El juego corre en el proceso `:game` y el panel vive en ese mismo proceso, así que no hace falta IPC entre ellos. Ajustes, el asistente y las actualizaciones corren en el proceso principal de la app.

## Arranque e importación

`HomeActivity` es el icono de la app. Si existe la copia preparada en `files/games/anil`, abre el juego en sus pantallas. Si no, el asistente pide el ZIP o la carpeta del juego con el selector de Android. `AnilPreparation` copia los recursos que el juego necesita y `AnilBundles` transforma los bundles de scripts: retira el actualizador y Discord y verifica el resultado con los digests fijados en `bundle-lock.json`. El original no se modifica. La copia lleva además el perfil Android de la app (`mkxp.json`, `indigo-android.rb`, que pasa los relojes del motor a segundos, y dos bibliotecas de Ruby); antes de cada arranque la app lo reescribe si la versión instalada trae otro. Las partidas viven aparte, en `files/saves/indigo-anil`, y sobreviven a una reimportación y a las actualizaciones.

## Pantallas y entrada

`GameDisplays` descubre las pantallas en cada arranque y abre el panel como una `Presentation` en la de abajo. `DisplayRouting` guarda la elección de Ajustes › Pantallas para el siguiente arranque. La `Presentation` nunca toma el foco: las teclas llegan por la ventana del juego, y `MainActivity` se las da primero al panel cuando el mando está en él (B en el mapa o Select). Así un toque abajo no le quita el mando al juego. Sin segunda pantalla, el juego funciona con sus menús originales.

## Flujo de datos

1. El panel pide una sección (`home`, `team`, `map`, `bag`, `battle`, `summary`, `card`, `dex`, `dexentry` o `rules`).
2. En el hilo del juego, `indigo_party.rb` construye el estado de esa sección a partir de copias de los objetos del juego y lo publica solo si ha cambiado.
3. Java lo convierte en un estado inmutable y la página lo dibuja.
4. Un toque o un botón produce una orden tipada con la sesión y la revisión que veía el panel. `indigo_exploration_commands.rb` la ejecuta en un punto seguro del hilo del juego, con las mismas funciones que usan sus menús, y publica el resultado.

El panel no escribe la partida ni accede a objetos Ruby. Una orden con una revisión antigua o de otra sesión se rechaza. Guardar sigue siendo cosa del menú del juego.

## Dibujo

Cada página dibuja en píxeles del juego y se amplía por un factor entero sin suavizado: en la pantalla de abajo de la Thor (1240×1080) es ×2. Las fuentes, marcos de ventana, iconos, sprites y sonidos se leen en ejecución de la copia importada (`GameFiles`, `GameArt`). Si falta un recurso, el panel usa una paleta índigo propia. Nada del juego va en el repositorio ni en la APK.

El panel tiene cuatro temas (`PanelTheme`), que se eligen en Ajustes › Tema del panel y se aplican al volver al juego. **Añil** usa las fuentes y los marcos de la copia. **Nítido** cambia la letra por una fuente limpia del sistema, con las mayúsculas a la altura de las del juego y sobre las mismas líneas base, y dibuja la página a la resolución de la pantalla (`PixelView` con un lienzo escalado) para que la letra salga nítida sin mover la maquetación. **Moderno** es claro y plano, con tarjetas redondeadas y la letra limpia. **Retro** usa colores pastel, marcos gruesos redondeados y la letra de píxeles del juego. Moderno y Retro dibujan también el equipo y la Bolsa con sus propias tarjetas y barras de PS (`PanelStyle.ownScreens`). El resumen, la Pokédex y la tarjeta copian pantallas del juego y conservan siempre el aspecto de Añil. Ningún tema copia imágenes de otros juegos: todo se dibuja en el panel.

## Actualizaciones

La app tiene identidad, firma y canal de releases propios, definidos en [project.json](../project.json). Una actualización sustituye la app, el runtime y los adaptadores, y conserva el juego importado y las partidas. Los pasos están en [actualizaciones propias](UPDATES.md).

## Rendimiento

El juego va a 40 fps, el ritmo de Essentials, con el panel abierto. El panel guarda cada página en capas y solo vuelve a dibujar lo que cambia. Los fps se miden con SurfaceFlinger sobre la capa del juego; `tools/bench-screens.ps1` captura cada vista y `tools/soak-test.ps1` repite las vistas durante horas mientras mide fps, temperatura y memoria.

## Fuentes de las decisiones

- [Presentation](https://developer.android.com/reference/android/app/Presentation): restricciones y ciclo de vida.
- [Storage Access Framework](https://developer.android.com/guide/topics/providers/document-provider): selección de documentos por el usuario.
- [PokeDaisy, pantallas y dispositivos](https://pokedaisy.com/docs/devices/): referencia funcional del reparto entre juego y panel; no se ha integrado código suyo.
