# F7: panel al estilo PokeDaisy

La pantalla de abajo se reorganiza como la de PokeDaisy en la AYN Thor (estudiada con Pokémon Rojo Fuego): barra dorada arriba, pestañas abajo, un Inicio de resumen y los gatillos repartidos entre panel y carrera.

## Qué cambia

| Parte | Antes | Ahora |
| --- | --- | --- |
| Marco | Pestañas arriba con «Mando: juego/panel» | Barra de estado dorada arriba (sección, mando, dinero, hora, batería) y pestañas abajo |
| Pestañas | Inicio, Equipo, Mapa, Bolsa | Casa (Inicio), Equipo, Dex, Mapa, Mochila, Más (cuadrícula), Ajustes (engranaje); en combate, solo Combate |
| Inicio | Menú de pausa | Equipo en tarjetas 2×3 con vida, mapa alrededor del jugador, entrenador (tiempo, medallas, Pokédex, nivel máximo y vidas) y cinco atajos |
| Menú de pausa | En Inicio | En **Más**, con el estilo nuevo |
| Pokédex | Superpuesta a Inicio | Pestaña propia |
| Combate | Fondo azul, marco dorado en la opción, lista para cambiar de Pokémon | Fondo y cajas de PokeDaisy, esquinas rojas, Poké Balls del equipo, vista INFO durante el texto (y con Y), eficacia en los movimientos, equipo en tarjetas con «ACTIVO» al cambiar |
| Ajustes | Solo en Ajustes de Indigo | También en el panel, con acceso a Ajustes de Indigo |
| L1 | L del juego (turbo) | Turbo del juego, también con el mando en el panel |
| R1 | Cambiar de pestaña en el panel | Pasar el mando al panel y devolverlo al juego |
| L2/R2 | Sin uso | Correr mientras se mantienen; en el panel, cambiar de pestaña |
| Pantalla de arriba | 4:3 con bandas negras a los lados | En el mapa, 16:9 con más casillas a los lados (sin estirar); menús, combates, tiendas y escenas con imágenes en 4:3 |

Los ajustes nuevos («Botón L1», «Botón R1», «Mapa arriba» y «Botones L2 y R2») están en su valor de PokeDaisy por defecto y se pueden cambiar en los dos sitios. La primera versión pasaba el mando también con L1, pero L es el turbo de Añil (su único uso del botón), así que L1 vuelve a ser el turbo.

## Prueba real

Fecha: 11 de diciembre de 2026. AYN Thor, Añil v4.14 (copia preparada M2), **compilación de diagnóstico** (`io.github.adrigm.indigo.diagnostic`, firmada con una clave local de prueba y con las bibliotecas nativas de la 0.2.0-beta.2). La partida era una copia; la app normal y sus partidas no se tocaron.

| Caso | Resultado |
| --- | --- |
| Inicio con Partida 1 (Bosque Verde) | Seis tarjetas con icono animado, nivel y vida; mapa con «Necesitas el mapa o la Pokégear» (la partida aún no lo tiene); entrenador con tiempo, 0 medallas, Pokédex 11/13 y nivel máximo 14; atajos Guardar, Volar, Vial, Radar, Opciones |
| R1 en el mapa | El mando pasa al panel («MANDO: PANEL»), cursor rojo en la primera tarjeta; la cruceta recorre tarjetas, mapa, entrenador y atajos |
| L1 en el mapa | Turbo ×2, ×2,5 y ×1 con su icono arriba; el mando sigue en el juego. Con el mando en el panel también cambia el turbo sin quitárselo al panel |
| R1 con el mando en el panel | Devuelve el mando al juego |
| R2 con el mando en el panel | Recorre Equipo, Dex, Mapa, Mochila, Más y Ajustes; cada pestaña pide y muestra sus datos |
| L2 mantenido en el mapa | El jugador corre (más del doble de casillas en 1 s que andando); soltarlo vuelve a andar; L2 solo no abre nada |
| Combate salvaje | Aparece solo la pestaña Combate, el panel toma el mando, Luchar y los movimientos funcionan; al terminar vuelve a Inicio con los niveles y la Pokédex al día |
| B en el mapa | Abre Inicio abajo con el mando en el panel |
| INFO en combate (Weedle y Caterpie salvajes) | Durante el texto: Charmander y el rival con tipos y vida, «Ascuas: Eficaz ×2», débil a volador, roca y fuego; resiste lucha, veneno, bicho, planta y hada (Weedle) o lucha, tierra y planta (Caterpie). Con el rival debilitado, la caja del rival queda vacía |
| Y en combate | Abre INFO sobre la orden y la vuelve a cerrar |
| Cambio de Pokémon en combate | El equipo en tarjetas 2×3 con «ACTIVO» en Charmander; B vuelve a las órdenes |
| Toques | Una tarjeta abre el resumen en Equipo; las filas de Ajustes cambian el valor (comprobado en el archivo de preferencias) y «Más ajustes de Indigo…» abre Ajustes; Atrás vuelve al juego con el panel |

Pruebas aisladas de Ruby: `test-pause-menu.rb` (66, con 8 nuevas de la carrera), `test-menus.rb` (74, con 5 nuevas del entrenador), `test-exploration-bridge.rb` (26), `test-battle-panel.rb` (47, con 7 nuevas del INFO) y `test-widescreen.rb` (41, nuevo), todas correctas.

### Mapa panorámico

Misma Thor y misma compilación de diagnóstico, con la partida en Ciudad Verde. Para provocar combates, tiendas, imágenes, la evolución y el objeto clave se añadió un disparador temporal que no está en el código subido.

| Caso | Resultado |
| --- | --- |
| Exterior (Ciudad Verde y la ruta del oeste) | La imagen ocupa los 1920 px de ancho con casi 3 casillas más a cada lado, sin estirar; el jugador queda en el centro y, junto al borde del mapa, la cámara se para en el borde |
| Interior pequeño | Sale centrado con negro alrededor, como la sala es más estrecha que la pantalla |
| Salir de un edificio y cambiar de mapa | Sigue panorámico, con el jugador en el centro |
| Texto de un PNJ | La caja ocupa todo el ancho |
| Ajuste «Mapa arriba» en marcha | Pasa a 4:3 y vuelve a 16:9 en un segundo sin moverse el jugador del centro; con un texto abierto espera a que se cierre |
| Tarjeta de entrenador desde el panel | En 4:3 detrás del fundido; al cerrarla, el mapa vuelve a 16:9 |
| Menú de pausa original (B con «Menú original») | En 4:3, con la columna de opciones entera |
| Tienda | El saludo en 16:9; la lista de compra en 4:3; al salir, 16:9 |
| Combate salvaje (interior y exterior) | Destellos de la transición, combate y huida en 4:3; el mapa vuelve con el fundido a pantalla completa en 16:9 |
| Imagen de evento sobre el mapa (créditos de Añil) | Mientras se ve, el mapa pasa a 4:3 con la imagen centrada y el jugador en el centro; al quitarla vuelve a 16:9 |
| Evolución al acabar un combate (dentro de la transición, como la del juego) | La pantalla de evolución en 4:3; cancelada con B, Charmander no cambia y el mapa vuelve en 16:9 |
| Pantalla de objeto clave («¡Has obtenido PokéRadar!») | En 4:3 y centrada; al cerrarla, el mapa vuelve a 16:9 |

## Pendiente

- La compilación firmada de la versión se hace en el PC con la clave de release; esta prueba no la sustituye.
- Abrir «Más ajustes de Indigo…» desde el panel tapa el juego hasta pulsar Atrás, como al abrirlo desde el menú lateral.
- El INFO no estima el porcentaje de daño ni marca el «mejor» Pokémon al cambiar, como hace PokeDaisy; tampoco hay atajo a la última Poké Ball.
