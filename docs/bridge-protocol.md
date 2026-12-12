# Protocolo del panel

La versión 1 usa JSON UTF-8 por el enlace JNI existente de `Android.bridge`. M4 introdujo la consulta del equipo, M5 añadió exploración, M6 incorporó las decisiones de combate y F2 trajo el menú de pausa a la pestaña **Inicio**.

## Estado publicado

Cada snapshot incluye `protocolVersion`, `sessionId`, `revision`, `scene`, `capabilities` y `party`. `sessionId` cambia al arrancar o cargar una partida. `revision` crece dentro de esa sesión.

M4 publica `view_party` cuando hay un jugador cargado. En el título y durante la carga, se publica un equipo vacío sin esa capacidad. El panel conserva el miembro seleccionado al reordenar un mismo equipo y vuelve al primero al cambiar de partida.

Ejemplo ficticio de cabecera:

```json
{
  "protocolVersion": 1,
  "sessionId": "example-session",
  "revision": 42,
  "scene": "overworld",
  "capabilities": ["view_party"],
  "party": []
}
```

Cada miembro incluye identidad de sesión, nombre, especie, nivel, PS actuales y máximos, estado, tipos, movimientos con PP y objeto equipado. El icono es una ruta relativa resuelta por el juego y leída del árbol privado importado. Las rutas fuera de las carpetas de iconos y huevos se rechazan.

Para dibujar **Equipo** como la pantalla de equipo del juego, cada miembro añade `itemId` (el nombre del dibujo del objeto en `Graphics/Items`), `gender` (0 macho, 1 hembra, 2 sin sexo), `shiny`, `egg`, `statusIcon` (la fila de `Graphics/UI/statuses.png`: debilitado, el estado o Pokérus, como el juego) y `typeIcons` (la fila de cada tipo en `Graphics/UI/types.png`). Cada movimiento añade `typeIcon`. Una fila desconocida llega como `null`. El snapshot añade además `look`, con `menuSkin` (el marco de menú elegido en las opciones, si el juego lo ofrece), `seVolume` (volumen de efectos, de 0 a 100) y `language`: `en` o `es` según el idioma que el jugador eligió en la edición inglesa, o vacío si el juego no ofrece idiomas.

Cuando se abre **Mapa**, el snapshot añade `map` con zona, región, celda y coordenadas del marcador sobre el PNG original. La ruta de la imagen y las capas dependen del progreso real del juego. `positionSource` indica si la posición procede de los metadatos de la zona o del último mapa visitado con coordenadas. `playerIcon` es el icono del jugador en `Graphics/UI/Town Map`, el mismo que dibuja la pantalla de mapa del juego, o `null`. `place` y `details` son los nombres que el Mapa del juego da a la casilla del jugador (lugar y punto de interés), o `null`. `fly` lista los destinos del Pokérider cuando el juego dejaría volar (`pb_can_fly_pokerider?` sin mensajes): `id` (índice del punto en el Mapa), casilla `x`/`y` y el `name` y `details` que la pantalla de vuelo muestra para esa casilla; la capacidad `fly` aparece solo si hay alguno. **Bolsa** añade `bag` con bolsillos, una página de hasta 40 objetos, cantidades, descripciones, `showQuantity` y `register` (0 nada, 1 «NO REG.», 2 registrado) como los dibuja la Bolsa, y `count`, los objetos de todo el bolsillo pedido. El bolsillo 0 agrupa todos los objetos y las páginas empiezan en 0; el panel muestra la Bolsa por bolsillos, como el juego, y pide el 1 al abrirse.

**Mapa** e **Inicio** añaden a `map` la lista `encounters` de los Pokémon salvajes del mapa del jugador, leída de las tablas de encuentros del juego (`GameData::Encounter` con la versión de encuentros actual y el filtro del modo clásico, como la página de área de la Pokédex): grupos `{ "method", "species" }` por forma de encontrarlos (los nombres de `USER_DEFINED_NAMES` o del tipo de encuentro, hasta 8 grupos y 16 especies por grupo, las más comunes antes), y cada especie con `seen`, `owned`, `icon` (ruta en `Graphics/Pokemon/Icons`) y `name` solo si se ha visto. Una lista vacía significa que el mapa no tiene encuentros.

En **Inicio** el snapshot añade `menu`, `map` y `trainer`: `money` (con el formato del juego), `seconds`, `badgeCount`, `badges` (ocho valores) y `seen`/`owned` de la Pokédex nacional (`null` sin Pokédex). En **Más** añade solo `menu`. La pestaña Ajustes del panel pide la sección `home`. El comando `indigo.run.held` devuelve `1` mientras el jugador mantiene L2 o R2 para correr. `indigo.widescreen` devuelve `1` si Ajustes › Mapa arriba está en «Panorámico» (lo normal) y `0` en «4:3 original»; el juego lo pregunta más o menos una vez por segundo. `indigo.language` devuelve `es` o `en`, el idioma en que la app escribe; el adaptador lo pregunta como mucho una vez por segundo para los textos propios que manda al panel.

En combate, `battle.info` lleva la vista INFO: `player` y `foe` (los Pokémon en pie de cada lado: `name`, `level`, `types` como filas de `types.png`, `status`, `hpPercent` e `icon`; los propios añaden `hp`, `totalHp` y `slot`), `moves` (los del Pokémon que elige, o el primero propio: `name`, `typeIcon`, `pp`, `maxPp`, `power`, `damaging` y `quarters`, cuartos de daño normal contra el primer rival según la tabla de tipos del juego, o `null`; los de daño con potencia fija añaden `damage`, el porcentaje de la vida total del rival que quitarían como mínimo y como máximo, y `ko`: 2 si lo debilitan seguro, 1 si pueden, 0 si no) y `matchup` del primer rival (`weak` con `type` y `times`, `resist` e `immune`). La eficacia no cuenta habilidades, objetos ni clima. El daño usa la fórmula de `Battle::Move#pbCalcDamage` con las estadísticas y sus cambios, el bonus de tipo (y Adaptable), la tabla de tipos, la quemadura (y Agallas) y el sol o la lluvia, entre el 85 y el 100 % del azar; deja fuera los críticos, los objetos, las demás habilidades y los efectos de campo, y no tira ningún dado del combate. Nada de esto cambia el combate.

Cuando se abre **Inicio** o **Más**, el snapshot añade `menu` con lo que mostraría el menú de pausa de Añil en ese momento: `entries` (Pokédex, Pokémon, Bolsa, tarjeta con el nombre del jugador, Guardar, Opciones y Salir, cada una solo si el juego la muestra), `shortcuts` (Volar, Vial con sus cargas, Radar y Repelente infinito, según los objetos de la bolsa; `on` indica si el vial tiene cargas o si el repelente está activo), `levelCap`, `lives` (solo en el modo de vidas), `night` y `gender`. Cada opción es `{ "id", "label", "on"? }`. Los iconos se leen de `Graphics/Pictures/DP Pause Menu` y `Graphics/Items` en la copia importada, sin distinguir mayúsculas.

Cuando **Equipo** abre «Datos» de un miembro, el panel pide la sección `summary` con el hueco del equipo (0 a 5) en lugar del bolsillo, y el snapshot añade `summary`, leído de una copia del Pokémon (`indigo_menus.rb`) con lo que enseña el resumen de Añil: `slot`, `id`, `egg`, `name`, `ball`, `sprite` (ruta en `Graphics/Pokemon`) y `memo` (lugar, forma, nivel y fecha de encuentro o eclosión, y naturaleza). Un huevo añade solo `eggSteps`. Los demás añaden la ficha (`species`, `level`, `gender`, `shiny`, `superShiny`, `statusIcon`, `pokerusCured`, `types`, `markings`, `shinyLeaf`, dueño e ID, experiencia, objeto, `happiness`, `shadow`, `hideNature`), las estadísticas (`hp`, `stats`, `base`, `iv`, `ev` en el orden PS, Ataque, Defensa, At. Esp., Def. Esp., Velocidad; `natureUp` y `natureDown`; habilidad y Poder Oculto) `moves` con tipo, categoría, potencia, precisión, PP y descripción, y `weak`: los tipos atacantes que le hacen el doble o el cuádruple según la tabla de tipos del juego (`Effectiveness.calculate`), sin contar habilidades ni objetos; el panel los enseña bajo las páginas que no tienen descripción. Es solo lectura: el panel no cambia nada del Pokémon. Si el resumen no se puede leer, llega `null` y el resto del snapshot sigue valiendo.

En **Inicio**, Pokédex y la tarjeta se abren en el panel (X las abre en el juego, como antes); Pokémon y Bolsa llevan a sus pestañas. Con la tarjeta abierta, el panel pide la sección `card` y el snapshot añade `card`: `name`, `id`, `money` (con el formato del juego), `points` (variable 234), `badgeCount`, `badges` (ocho valores), `seconds` de juego, `start` (fecha de inicio con el formato del juego, o `null` si el juego aún no la ha puesto: el panel no la escribe), `sprite` (ruta en `Graphics/Trainers`) y, para el dorso, `stars` (elige `card_N`), `fullName` (nombre con el título del entrenador), `fame` (`date` y `time` de la primera entrada en el Salón de la Fama, o `null`) y `online` (`wins`, `losses` y `trades`). `seconds` cuenta fotogramas entre `frame_rate`, como la tarjeta del juego.

Si hay un desafío Nuzlocke en marcha (o elegido a la espera de las primeras Poké Balls), `menu.challenge` es `true` e **Inicio** ofrece sus reglas con Y o tocando la línea de estado. El panel pide entonces la sección `rules` y el snapshot añade `challenge`: `active` (`false`, sin más datos, si no hay desafío), `rules` (en el orden del Libro de Reglas, sin la regla de derrota, cada una con su `id` y el `text` que el juego le da, o `null` donde el libro no muestra nada), `lives` (o `null` sin el modo vidas), `revives`, `maxParty` y `started`.

Con la Pokédex abierta, el panel pide la sección `dex`. El bolsillo 0 pide solo `dexMenu`, la lista de Pokédex que ofrece el juego (`dex`, `name`, `total`, `seen`, `owned`; -1 es la Nacional). Un bolsillo mayor es la Pokédex más dos, y la página es la primera fila pedida: el snapshot añade `dex` con `name`, `start`, `count`, `seen`, `owned` y hasta 40 `rows` (`number`, `seen`, `owned` y, solo si se ha visto, `name` y `sprite`). Como en el juego, la lista acaba en la última especie vista. La sección `dexentry` pide la ficha de la fila indicada (`dexEntry`, con las filas de alrededor en `dex`): nada si no se ha visto; nombre, número y dibujo si solo se ha visto; y además `category`, `height`, `weight` (en décimas), `text`, `types` y `footprint` si se ha capturado. La ficha añade `areas`, como la página de área del juego: `places` (hasta 32 lugares que el jugador ha visitado donde aparece la especie, cada uno con `name` y sus `methods`) y `unvisited`, cuántos lugares más hay sin visitar, que el panel solo cuenta.

`dex` y `dexentry` pueden llevar el filtro de la lista detrás de la sección (`dex:fo`), y la selección que lee Ruby lo añade como quinto campo. El filtro es `f` y una letra (`a` todas, `o` capturadas, `u` vistas sin capturar, `n` no vistas), y opcionalmente `t` con la fila de un tipo en `types.png` (solo cuenta para las capturadas, como en la búsqueda del juego) y `l` con una inicial (solo para las vistas). Con filtro, `start`, `count` y la posición de la ficha cuentan sobre la lista filtrada; `dex` y `dexEntry` devuelven el `filter` aplicado, y `dex` añade `types`, los tipos que se pueden elegir (`row`, `name`).

El adaptador se ejecuta en el hilo Ruby y comprueba cambios cada 200 ms en exploración y 100 ms en combate. Consulta el mapa o la bolsa cuando la pestaña correspondiente está abierta y deja de consultar el juego al cerrar el panel. El puente admite hasta 64 KiB, seis miembros, cuatro tipos por miembro y ocho movimientos por miembro. JNI recibe un mensaje y conserva como máximo uno pendiente. Android comprueba la versión y las revisiones en un hilo de análisis y entrega el modelo inmutable a la interfaz.

## Comandos de exploración

El estado `explorationReady` y las capacidades del snapshot habilitan los controles. Android conserva una solicitud pendiente como máximo. El juego la obtiene por `indigo.explore.take` en la forma ASCII `id|sesión|revisión|acción|argumentos…`. Los identificadores y argumentos se limitan a caracteres alfanuméricos, punto, guion y guion bajo. Si una solicitud permanece en cola más de 2,5 s, caduca.

| Acción | Argumentos | Operación |
| --- | --- | --- |
| `open_map` | Ninguno | Abre la pantalla original si está desbloqueada |
| `open_bag` | Opcional: el bolsillo (1-99) | Abre la bolsa original, en ese bolsillo si se indica |
| `reorder_party` | Identificadores de la permutación completa | Usa la operación de intercambio del equipo del juego |
| `use_item` | Identificador del objeto y miembro opcional | Usa el flujo de bolsa del juego y deja allí la elección del objetivo cuando corresponde |
| `pause_menu` | Identificador de una opción de `menu` | Ejecuta esa opción del menú de pausa con las mismas funciones del juego |
| `fly` | Índice del punto del Mapa (0-9999) | Vuela con el Pokérider a ese destino si sigue en `map.fly` |

Ruby recibe la petición durante el muestreo y la ejecuta desde la actualización exterior de `Scene_Map`. Revalida sesión, revisión, contexto y estado antes de aceptar. La primera respuesta `id|started` confirma que empieza el flujo y devuelve el mando al juego. La respuesta terminal `id|resultado` informa del éxito, la salida de un menú, la falta de efecto o el rechazo. El siguiente snapshot refleja el nuevo estado. Cerrar el panel invalida las peticiones que seguían en cola.

`pause_menu` responde `opened` cuando el menú original seguiría abierto después (Pokédex, equipo o bolsa sin elegir nada, tarjeta, opciones, guardado cancelado, atajos): el panel recupera entonces el mando con **Inicio** a la vista. Responde `ok` cuando el menú se cerraría (partida guardada, movimiento de campo, objeto clave, vuelo o vuelta al título) y `no_effect` cuando el juego no deja volar; en ese caso el propio juego explica el motivo.

### B en el mapa

El adaptador antepone `call_menu` a `Scene_Map`. Si el panel está abierto en otra pantalla, Ruby pregunta a Android con `indigo.menu.request`. Android responde `ok` cuando el ajuste **Botón B en el mapa** está en «Menú en la pantalla de abajo» (valor por defecto) y el panel sigue en otra pantalla; entonces muestra **Inicio** con el foco del mando y el juego solo reproduce el sonido de apertura. Con cualquier otra respuesta, sin segunda pantalla o con el panel cerrado, se abre el menú original. B o Select en el panel devuelven el mando al juego.

## Comandos de combate

Durante un combate, `battle` describe la decisión que admite el menú original. Incluye `battleId`, `decisionId`, `phase`, `turn`, `actorIndex`, nombre del Pokémon, `actorParty` (su posición en el equipo del jugador, o `null` si no es suyo, para mostrar su icono), indicación de cancelación y opciones con identificador opaco, etiqueta, detalle y disponibilidad. `cursorToken` señala la opción seleccionada en el juego. Durante el combate, el panel mantiene la vista de combate y no solicita datos de exploración.

Para dibujar **Combate** con los botones del juego, el menú de comandos añade `mode` (el modo de `CommandMenu`: normal, con Cancelar, con Llamar, Zona Safari o concurso), que elige la fila de cada botón en `Graphics/UI/Battle/cursor_command.png`. Cada movimiento del menú de lucha añade `typeIcon` (la fila de su tipo, que también es la de su botón en `cursor_fight.png`), `pp` y `maxPp`.

En la Bolsa del combate, cada objeto añade `item` (el nombre de su dibujo en `Graphics/Items`) y su cantidad como detalle. Detrás de los objetos llega una opción por bolsillo con algo que el filtro del juego deje usar, con `pocket` (su número, desde 1) y `current` (si es el que se ve). Elegir un bolsillo no lo cambia directamente: Ruby pulsa IZQUIERDA o DERECHA, una vez por fotograma y por el camino más corto, como haría el jugador, y responde a la petición al llegar. Así la Bolsa del juego actualiza su lista, su sonido y el último bolsillo visto por sus propios medios.

Con el panel en otra pantalla y el mando en el juego, la cruceta del menú de comandos mueve el cursor del juego según la disposición del panel (Luchar arriba; Mochila, Huir y Pokémon debajo) y no por la rejilla de 2×2 del juego, para que el marco de selección se mueva como se ve.

Con el panel en otra pantalla, el primer menú de comandos de cada Pokémon en cada turno empieza en Luchar: Ruby pone a 0 el último comando recordado (`@lastCmd`) antes de que el juego abra el menú. Dentro del turno el juego conserva su memoria, así que al volver de la Mochila el cursor sigue en Mochila. El panel empieza siempre en el cursor del juego. Con el ajuste **Mando en combate** en «En la pantalla de abajo» (valor por defecto), Android da el mando al panel en cuanto llega una decisión de un combate y lo devuelve al juego cuando el combate termina. Mientras no hay decisión abierta ni petición en curso (texto, animaciones, escenas del juego como el resumen), las pulsaciones siguen llegando al juego. B sin nada que cancelar no suelta el mando; Select sí, hasta el final de ese combate.

En el menú de comandos de un combate en que el juego dejaría lanzar Poké Balls (`pbCanUsePokeBall?`) y con alguna en la Bolsa, detrás de las órdenes llega una opción por cada Poké Ball de la Bolsa (hasta 32, en el orden del bolsillo) con `quick: true`, `item` y la cantidad, como las lista el menú rápido de Poké Balls de Añil (Deluxe Battle Kit). `current` marca aquella con la que abre ese menú, la última lanzada. Elegir una hace lo que ese menú: las comprobaciones del juego (con sus mensajes; si dice que no, la opción responde `unavailable` y vuelve la caja de órdenes), registra la Poké Ball como acción contra el Pokémon de enfrente, la recuerda como la última y confirma Mochila. Al cambiar de Pokémon (fase `switch`), la opción del miembro que mejor encaja contra el primer rival lleva `best: true`: el que más daño le haría por tipos con sus movimientos (con el bonus de tipo) para lo que le harían los tipos del rival, entre los que pueden salir; solo cuenta lo que ve el jugador y no se marca nadie si hay empate.

`battle_choose` envía los identificadores de batalla y decisión, el turno, el participante y el identificador de la opción. `battle_cancel` envía el mismo contexto sin opción. Ambas usan la sesión, revisión y confirmación de inicio del puente. Ruby comprueba que la decisión sigue abierta y que la opción sigue disponible antes de entregar una sola pulsación al selector que está ejecutando el juego. La siguiente decisión o una animación invalidan los identificadores anteriores.

## Primeras capacidades

| Etapa | Consulta | Acción |
| --- | --- | --- |
| M4 | Equipo y ficha de miembro | Navegar en el panel |
| M5 | Posición, mapa y bolsa | Abrir menús, ordenar o usar objetos tras validación |
| M6 | Fase de combate y opciones legales | Elegir comando, movimiento, objetivo, cambio o cancelación |
| F2 | Menú de pausa, nivel máximo y vidas | Abrir cada opción y atajo del menú de pausa; B en el mapa abre **Inicio** |

## Límites a comprobar

Acotar tamaño de mensajes, profundidad JSON y cola; descartar snapshots supersedidos, aplicar presión inversa y reportar errores sin bloquear el juego. Definir los límites tras medir snapshots reales. Los nombres con tildes y otros caracteres, valores ausentes y mecánicas de plugins forman parte de la validación.
