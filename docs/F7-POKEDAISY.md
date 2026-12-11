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
| Ajustes | Solo en Ajustes de Indigo | También en el panel, con acceso a Ajustes de Indigo |
| L1/R1 | Cambiar de pestaña en el panel | Pasar el mando al panel y devolverlo al juego |
| L2/R2 | Sin uso | Correr mientras se mantienen; en el panel, cambiar de pestaña |

Los dos ajustes nuevos («Botones L1 y R1» y «Botones L2 y R2») están activados por defecto y se pueden apagar en los dos sitios.

## Prueba real

Fecha: 11 de diciembre de 2026. AYN Thor, Añil v4.14 (copia preparada M2), **compilación de diagnóstico** (`io.github.adrigm.indigo.diagnostic`, firmada con una clave local de prueba y con las bibliotecas nativas de la 0.2.0-beta.2). La partida era una copia; la app normal y sus partidas no se tocaron.

| Caso | Resultado |
| --- | --- |
| Inicio con Partida 1 (Bosque Verde) | Seis tarjetas con icono animado, nivel y vida; mapa con «Necesitas el mapa o la Pokégear» (la partida aún no lo tiene); entrenador con tiempo, 0 medallas, Pokédex 11/13 y nivel máximo 14; atajos Guardar, Volar, Vial, Radar, Opciones |
| L1 en el mapa | El mando pasa al panel («MANDO: PANEL»), cursor rojo en la primera tarjeta; la cruceta recorre tarjetas, mapa, entrenador y atajos |
| R1 con el mando en el panel | Devuelve el mando al juego |
| R2 con el mando en el panel | Recorre Equipo, Dex, Mapa, Mochila, Más y Ajustes; cada pestaña pide y muestra sus datos |
| L2 mantenido en el mapa | El jugador corre (más del doble de casillas en 1 s que andando); soltarlo vuelve a andar; L2 solo no abre nada |
| Combate salvaje | Aparece solo la pestaña Combate, el panel toma el mando, Luchar y los movimientos funcionan; al terminar vuelve a Inicio con los niveles y la Pokédex al día |
| B en el mapa | Abre Inicio abajo con el mando en el panel |
| Toques | Una tarjeta abre el resumen en Equipo; las filas de Ajustes cambian el valor (comprobado en el archivo de preferencias) y «Más ajustes de Indigo…» abre Ajustes; Atrás vuelve al juego con el panel |

Pruebas aisladas de Ruby: `test-pause-menu.rb` (66, con 8 nuevas de la carrera), `test-menus.rb` (74, con 5 nuevas del entrenador), `test-exploration-bridge.rb` (26) y `test-battle-panel.rb` (40), todas correctas.

## Pendiente

- La compilación firmada de la versión se hace en el PC con la clave de release; esta prueba no la sustituye.
- Abrir «Más ajustes de Indigo…» desde el panel tapa el juego hasta pulsar Atrás, como al abrirlo desde el menú lateral.
- La vista INFO de PokeDaisy durante el texto del combate no está hecha: el panel sigue diciendo «Continúa en la pantalla del juego».
