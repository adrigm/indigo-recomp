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

Los ajustes nuevos («Botón L1», «Botón R1» y «Botones L2 y R2») están en su valor de PokeDaisy por defecto y se pueden cambiar en los dos sitios. La primera versión pasaba el mando también con L1, pero L es el turbo de Añil (su único uso del botón), así que L1 vuelve a ser el turbo.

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

Pruebas aisladas de Ruby: `test-pause-menu.rb` (66, con 8 nuevas de la carrera), `test-menus.rb` (74, con 5 nuevas del entrenador), `test-exploration-bridge.rb` (26) y `test-battle-panel.rb` (47, con 7 nuevas del INFO), todas correctas.

## Pendiente

- La compilación firmada de la versión se hace en el PC con la clave de release; esta prueba no la sustituye.
- Abrir «Más ajustes de Indigo…» desde el panel tapa el juego hasta pulsar Atrás, como al abrirlo desde el menú lateral.
- El INFO no estima el porcentaje de daño ni marca el «mejor» Pokémon al cambiar, como hace PokeDaisy; tampoco hay atajo a la última Poké Ball.
