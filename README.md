# Indigo

Port de **Pokémon Añil** a Android ARM64 para la **AYN Thor**. El juego va en la pantalla de arriba y la de abajo hace de menú del propio juego. Todo se dibuja con las fuentes, ventanas, iconos y sonidos de tu copia de Añil.

**Estado a 12 de diciembre de 2026: versión 0.4.0-beta.1.** Probada en una AYN Thor con Añil v4.14 (internamente 4.1.1) y con su traducción al inglés, Pokémon Indigo 4.0.2 EN-6. El [registro de la 0.4](docs/RELEASE-0.4.md) recoge las pruebas; los de la [0.3](docs/RELEASE-0.3.md) y la [0.2](docs/RELEASE-0.2.md), las anteriores.

## Qué hace

- **Una sola app.** Al abrirla arranca el juego. La primera vez pide tu copia de Añil (ZIP o carpeta) y la prepara dentro de la app. El original no se modifica.
- **En español o en inglés.** Acepta la descarga española v4.14 y la traducción de fans al inglés, **Pokémon Indigo 4.0.2 EN-6**, cada una con sus partidas aparte. La app, el panel y el menú lateral hablan el idioma que elijas dentro del juego (la edición inglesa deja elegir Español o English); Ajustes › **Idioma · Language** lo fija a mano.
- **Mapa panorámico arriba**, como PokeDaisy: en el mapa la pantalla de arriba usa todo el ancho de 16:9 y enseña más casillas a los lados, sin estirar nada. Los menús, los combates, las tiendas y las escenas con imágenes siguen en el 4:3 para el que se dibujaron. Ajustes › **Mapa arriba** lo quita o lo pone sin reiniciar.
- **La pantalla de abajo se organiza como PokeDaisy**: una barra dorada arriba (sección, quién tiene el mando, dinero, hora y batería) y las pestañas abajo: casa (**Inicio**), **Equipo**, **Dex**, **Mapa**, **Mochila**, **Más** (cuadrícula) y **Ajustes** (engranaje).
- **Inicio** reúne el equipo en tarjetas con su vida, un trozo del mapa con tu posición, el entrenador (tiempo, medallas y Pokédex) y cinco atajos (Guardar, Volar, Vial, Radar, Repelente, Opciones…). Una tarjeta abre el resumen del Pokémon; el mapa abre **Mapa**; el entrenador abre la tarjeta. Si aún no tienes el mapa, en su lugar salen los **Pokémon salvajes de la zona**, como en el Radar del juego: silueta negra si no lo has visto, gris si lo has visto y en color con su Poké Ball si ya lo tienes.
- **Más** tiene todo el menú de pausa: Pokédex, Pokémon, Bolsa, Tarjeta, Guardar, Opciones y Salir, con los atajos, el nivel máximo y las vidas del desafío Nuzlocke. **B en el mapa** abre **Inicio** abajo.
- **Ajustes** cambia desde el propio panel los botones del mando, el mapa panorámico, qué hace B en el mapa, dónde se maneja el combate y los sonidos, y lleva a **Ajustes de Indigo**.
- **Equipo**: los paneles del equipo del juego. **Datos** abre el resumen completo de Añil (información, notas, estadísticas, EV/IV y movimientos) y debajo enseña sus debilidades. **Cambiar**, o arrastrar un Pokémon sobre otro, cambia el orden.
- **Bolsa** por bolsillos, como la del juego, para usar objetos.
- **Mapa** de la región con tu posición. Con el Pokérider marca los destinos de vuelo y puedes volar desde abajo. **Y** (o tocar la caja de abajo) enseña los Pokémon salvajes de la zona y cuántos tienes ya.
- **Tarjeta** de entrenador (las dos caras), **Pokédex** (pestaña **Dex**) sin desvelar especies no vistas y **reglas del desafío** Nuzlocke. En la Dex, **X** filtra la lista (capturadas, sin capturar o no vistas, por tipo y por inicial) y la ficha tiene la página **Área**: dónde vive la especie y cómo se encuentra, nombrando solo los sitios que ya has visitado.
- **Combate**: la pantalla de abajo toma el mando en cuanto hay algo que elegir, con el cursor en **Luchar**, y lo devuelve al juego al terminar el combate. Mientras el juego muestra texto, A y B siguen avanzándolo arriba y abajo se ve la vista **INFO**, como en PokeDaisy: tu Pokémon y el rival con tipos y vida, tus movimientos con su eficacia contra el rival y sus debilidades, resistencias e inmunidades. Con una orden abierta, **Y** o el botón INFO la muestran. Las órdenes tienen la disposición de la 4.ª generación, las esquinas rojas de PokeDaisy en la opción del cursor y las Poké Balls del equipo arriba; los movimientos indican si son eficaces y cuánta vida del rival quitarían (un cálculo con la fórmula del juego, sin críticos, objetos ni la mayoría de habilidades), y al cambiar de Pokémon el equipo sale en tarjetas con el activo marcado y **MEJOR** en el que mejor encaja contra el rival. En combates salvajes hay un botón para **lanzar una Poké Ball** sin pasar por la Mochila: sale la última usada, y ◀ ▶ (o tocar sus flechas) cambia a las demás de la Bolsa, como el menú rápido de Poké Balls de Añil. La **Mochila** tiene un botón grande por bolsillo y los objetos en botones con su imagen, por páginas.
- Lo que el panel no dibuja (Opciones, Guardar, Salir, el PC…) abre la escena original arriba. Ninguna acción del panel escribe la partida por su cuenta: todas pasan por el juego.
- Con el panel en la pantalla de abajo, el botón **☰** de arriba desaparece para no tapar el juego; el menú lateral sigue abriéndose con Atrás.

## Instalar

1. Descarga la APK ARM64 de la [última versión](https://github.com/adrigm/indigo-recomp/releases) e instálala.
2. Abre **Indigo** y elige el ZIP o la carpeta de tu copia de **Pokémon Añil v4.14** o de **Pokémon Indigo 4.0.2 EN-6** (la traducción al inglés). La preparación tarda unos minutos.
3. Cuando diga «Juego preparado», juega. Desde entonces la app abre directamente el juego.

Para cambiar las pantallas, los botones del mando, qué hace B en el mapa, dónde se maneja el combate o los sonidos del panel, abre el menú lateral del juego con el gesto o el botón Atrás y elige **Ajustes de Indigo**. Ahí también están **Copias de partidas**, **Buscar actualizaciones** y **Volver a importar el juego**. Con el juego cerrado, Ajustes también está en el menú del icono, en los launchers que muestran sus accesos directos. Las [actualizaciones y copias](docs/UPDATES.md) se explican aparte.

## Controles

| Botón | En el juego | En el panel |
| --- | --- | --- |
| B en el mapa | Abre **Inicio** abajo (o el menú original, según Ajustes) | Atrás; sin nada abierto, devuelve el mando al juego |
| L1 | Turbo de Añil: ×1, ×2, ×2,5 (un icono arriba a la izquierda indica la velocidad) | Igual, también en combate |
| R1 | Pasa el mando al panel | Lo devuelve al juego (en combate, hasta que termine) |
| L2 / R2 (gatillos de abajo) | Correr mientras los mantienes | Cambiar de pestaña |
| Select | Pasa el mando al panel | Lo devuelve al juego |
| Cruceta, A | Como siempre | Elegir y confirmar |
| X | Como siempre | En Más, abre en el juego la pantalla elegida |
| Y | Como siempre | En Más, reglas del desafío Nuzlocke |
| Atrás (gesto o botón) | Menú lateral del juego, con **Ajustes de Indigo** | Menú lateral del juego |

Todo el panel se puede usar también tocando la pantalla, incluidas las órdenes de combate. Tocar «Mando» en la barra de arriba también pasa el mando.

R1 y L2/R2 siguen la disposición de PokeDaisy; L1 se queda con el turbo, que en Añil es el botón L (en las opciones del juego, «Modo turbo» elige si se puede usar siempre o solo en combates). Todo se cambia en **Ajustes** (en el panel o en Ajustes de Indigo): L1 puede pasar el mando como R1, R1 puede volver a ser R del juego y L2/R2 pueden no hacer nada. Correr con L2/R2 equivale a mantener el botón de correr del juego, así que respeta sus reglas (no se corre donde el juego no deja) y, si en las opciones del juego está «correr siempre», L2/R2 hacen andar.

## Archivos del juego

Este repositorio solo tiene código y herramientas propias del port. Cada usuario aporta su copia del juego. Los gráficos, la música, los datos, los scripts originales y las partidas no están en el repositorio ni en las APK. El panel lee las imágenes y los textos de la copia importada mientras juegas.

La carpeta local `Pokemon Anil v4.14/` y `.local/` están ignoradas por Git y son privadas.

## Desarrollo

- Las compilaciones y la validación de PR se hacen en un PC con WSL2, sin GitHub Actions: [compilación local](docs/LOCAL-BUILDS.md).
- Código: `android/app/` (la app, el asistente, ajustes, actualizaciones y copias), `android/companion/` (la pantalla de abajo y el puente), `android/adapter/` (adaptadores Ruby que se cargan con el juego) y `patches/runtime/` (cambios sobre el runtime mkxp-z fijado).
- Pruebas: `ruby tools/test-menus.rb`, `tools/test-pause-menu.rb`, `tools/test-exploration-bridge.rb`, `tools/test-battle-panel.rb` y `tools/test-widescreen.rb`. `tools/verify-local.ps1` las reúne con el build. `tools/bench-screens.ps1` captura cada vista del panel en la Thor con la build de diagnóstico.
- Documentos: [arquitectura](docs/ARCHITECTURE.md), [protocolo del panel](docs/bridge-protocol.md), [plan de pruebas](docs/TEST-PLAN.md) y [plan](docs/PLAN.md). El historial de los hitos M1 a M7 está en `docs/M*-STATUS.md`.

## Referencias

- [mkxp-z-android-reworked](https://github.com/BookerRues9/mkxp-z-android-reworked), compilado para ARM64 en el [commit fijado](runtime.lock.json).
- [PokeDaisy](https://pokedaisy.com/docs/devices/): referencia de cómo repartir juego y companion entre dos pantallas.

## Licencia

El material propio se publica bajo [GPL-3.0](LICENSE). Las licencias y la procedencia de las dependencias están en los [avisos de terceros](docs/THIRD-PARTY.md). Es un proyecto independiente, sin relación con los titulares de Pokémon ni con el autor de Añil.
