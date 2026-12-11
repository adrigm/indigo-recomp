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

### Calidad de vida

Cuatro mejoras después del rework, en la misma línea de PokeDaisy y del propio Añil:

| Parte | Qué hace |
| --- | --- |
| Daño estimado | Cada movimiento de daño dice, en Luchar y en INFO, qué porcentaje de la vida del rival quitaría («35-42%») y si lo debilita seguro («KO», en amarillo) o puede debilitarlo («KO posible»). Usa la fórmula de daño del juego con estadísticas, cambios de estadísticas, bonus de tipo, tabla de tipos, quemadura y sol o lluvia; no cuenta críticos, objetos, la mayoría de habilidades ni efectos de campo |
| «MEJOR» al cambiar | En el equipo del cambio, la tarjeta del que más daño haría por tipos al rival para el que recibiría, entre los que pueden salir. Si hay empate no se marca a nadie |
| Poké Ball rápida | En combates salvajes con Poké Balls en la Bolsa, un botón bajo las órdenes lanza una sin pasar por la Mochila, como el menú rápido de Añil: sale la última usada y ◀ ▶ (o sus flechas) recorren las demás en el orden del bolsillo. Pasa por las comprobaciones del juego y gasta la Poké Ball como si se eligiera en la Mochila |
| Pokémon de la zona | En **Mapa** (Y, o tocando la caja de abajo) y en **Inicio** cuando aún no hay mapa: los Pokémon salvajes del mapa por forma de encuentro, con la regla del Radar (silueta sin ver, gris visto, color capturado con su Poké Ball) y cuántos se tienen |
| Área en la Dex | La ficha de una especie tiene la página **Área** (derecha/izquierda o tocando la pestaña), sobre el fondo de área del juego: los lugares visitados donde vive y cómo se encuentra; los no visitados solo se cuentan |
| Filtros de la Dex | X en la lista abre un filtro: todas, capturadas, sin capturar o no vistas; un tipo (de las capturadas) y una inicial (de las vistas) |
| Botón ☰ | Con el panel en la pantalla de abajo, el botón del menú lateral ya no tapa el juego arriba; Atrás sigue abriendo el menú |

Prueba real del mismo día, en la Thor y con la compilación de diagnóstico, con la copia de la partida en Ciudad Verde y un disparador temporal de combate que no está en el código subido. No se guardó la partida.

| Caso | Resultado |
| --- | --- |
| Arriba con el panel abajo | Sin el botón ☰ |
| Combate salvaje contra Oddish Nv. 8 con Charmander Nv. 12 | Arañazo 23-31 %, Ascuas «Eficaz ×2 · 76-93 %», Dragoaliento 34-43 %, Gruñido sin cifra; lo mismo en INFO |
| Pokémon en ese combate | «MEJOR» en Nidoran♂ (Picotazo le hace el doble y resiste planta y veneno), «ACTIVO» en Charmander |
| Lanzar Poké Ball (×7) | El juego anuncia el lanzamiento, el Oddish se escapa, el turno sigue y el botón pasa a ×6; la cruceta llega al botón desde la fila de abajo y vuelve |
| Elegir la Poké Ball (con Super Ball y Honor Ball en la Bolsa) | Derecha en el botón pasa a Honor Ball ×1 y tocar la flecha derecha a Super Ball ×4; A la lanza y atrapa al Oddish. En el siguiente combate el botón ya sale con la Super Ball |
| Mapa en Ciudad Verde sin mapa | «POKÉMON DE CIUDAD VERDE», 2/6 capturados: Hierba con Mankey y Pidgey en color y dos siluetas, Surfeando y Pescando con siluetas |
| Inicio en Ciudad Verde | Los mismos grupos en la caja del mapa |
| Mapa en Ciudad Verde con el Mapa en la Bolsa (dado solo en memoria por el disparador temporal) | El mapa de Kanto con el Pokérider y la línea «Cruceta: destino · A: volar · X: mapa · Y: Pokémon de la zona». Y, o tocar la caja de abajo, cambia a los Pokémon de la zona, con la leyenda; Y o A vuelven al mapa |
| Inicio con el Mapa | La caja del mapa enseña el mapa alrededor del jugador, como antes |
| Dex: filtro Capturadas, luego tipo Lucha | La lista de capturadas, luego solo Mankey; la tira dice «Filtro: Capturadas, tipo Lucha» |
| Área de Mankey | Ciudad Verde y Ruta 20 (Hierba) y «Y en 1 sitio que aún no has visitado.» |
| Área de Charmander | «Área desconocida», como en el juego |

Pruebas aisladas: `test-battle-panel.rb` 68 (21 nuevas del daño, «MEJOR» y las Poké Balls), `test-menus.rb` 90 (16 nuevas de filtros, Pokémon salvajes y áreas), y las demás sin cambios.

## Pendiente

- La compilación firmada de la versión se hace en el PC con la clave de release; esta prueba no la sustituye.
- Abrir «Más ajustes de Indigo…» desde el panel tapa el juego hasta pulsar Atrás, como al abrirlo desde el menú lateral.
- El daño estimado no cuenta críticos, objetos, la mayoría de habilidades ni efectos de campo, y en combates dobles mira solo al primer rival.
- El área de la Dex es una lista de lugares; no se dibuja sobre el mapa de la región como en el juego.
