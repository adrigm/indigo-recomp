# Release 0.2

Registro de pruebas de las betas de la 0.2. Todo se compiló en el PC del proyecto (WSL `IndigoBuild`) y se probó en una AYN Thor con la copia de Añil v4.14 del usuario (internamente 4.1.1). Ninguna prueba usó GitHub Actions ni la nube. Las capturas y los informes completos se quedan en la carpeta privada `.local/` del PC, porque muestran el juego.

## 0.2.0-beta.2

Cambios en el combate sobre la beta.1, pedidos tras jugarla en la Thor.

| Cambio | PR |
| --- | --- |
| Marco dorado en la opción del cursor, también con la cruceta del juego, que sigue la disposición de la 4.ª generación | [#22](https://github.com/adrigm/indigo-recomp/pull/22) |
| Mochila de combate con un botón grande por bolsillo y los objetos en botones con su imagen, por páginas | [#22](https://github.com/adrigm/indigo-recomp/pull/22) |
| Sin botón Cerrar en la pantalla de abajo | [#22](https://github.com/adrigm/indigo-recomp/pull/22) |
| En combate, la pantalla de abajo toma el mando con el cursor en Luchar y lo devuelve al juego al terminar; ajuste «Mando en combate» | [#23](https://github.com/adrigm/indigo-recomp/pull/23) |

| Área | Qué se probó | Resultado |
| --- | --- | --- |
| Pruebas automáticas | `test-battle-panel.rb` (40), `test-menus.rb` (69), `test-pause-menu.rb` (58), `test-exploration-bridge.rb` (26) | Pasan |
| Menú de comandos y Mochila | Cruceta con el mando en el juego y en el panel, bolsillos, toques, lista de Pokémon, huida | Correctos en la Thor (#22, rondas 1 y 2) |
| Mando en combate | 5 combates salvajes: el panel toma el mando en el primer menú, B sin nada que cancelar no lo suelta, cambio de Pokémon y cambio forzado, Select hasta el final del combate, vuelta al mapa, ajuste en los dos valores, Atrás abre el menú lateral | Correcto en la Thor (#23, ronda 3); logcat limpio y Partida 1 sin cambios |

## 0.2.0-beta.1

Registro de pruebas de la segunda beta.

### Qué trae

| Fase | Cambio | PR |
| --- | --- | --- |
| F0 | Parches del runtime como archivos propios, aplicables entre ramas | [#16](https://github.com/adrigm/indigo-recomp/pull/16) |
| F1 | Una sola app: arranca directo al juego e importa la copia (ZIP o carpeta) sin PC | [#17](https://github.com/adrigm/indigo-recomp/pull/17) |
| F2 | B en el mapa abre el menú de pausa en la pantalla de abajo | [#18](https://github.com/adrigm/indigo-recomp/pull/18) |
| F3 | El panel con el aspecto del juego: Equipo, Mapa, Bolsa y Combate de 4.ª generación | [#19](https://github.com/adrigm/indigo-recomp/pull/19) |
| F4 | Resumen completo con debilidades, Pokédex, tarjeta, reglas Nuzlocke y vuelo desde el mapa | [#20](https://github.com/adrigm/indigo-recomp/pull/20) |
| F5 | Guías nuevas, prueba larga, firma con Windows PowerShell 5.1, cerrar el juego desde el aviso de actualización, relojes de mkxp-z en segundos y perfil Android al día tras actualizar | [#21](https://github.com/adrigm/indigo-recomp/pull/21) |

### Matriz de pruebas

| Área | Qué se probó | Resultado |
| --- | --- | --- |
| Firma | `sign-release.ps1 -Initialize` con Windows PowerShell 5.1 sobre el almacén del PC | La huella coincide con la de `project.json` |
| Pruebas automáticas | `test-menus.rb` (69), `test-pause-menu.rb` (58), `test-exploration-bridge.rb` (26), `GameFilesTest` (19), `AnilBundlesTest` (13), `AnilPreparationTest` (70) | Pasan |
| Importación | ZIP del Explorador y de tar.exe, carpeta, reimportación, ZIP cortado, copia ya preparada en el PC | Correcta en 16–17 s (ZIP) y 151 s (carpeta); los rechazos dejan la copia anterior intacta (#17) |
| Arranque y salida | Icono, Salir, HOME y volver, Ajustes con el juego abierto | El juego vuelve al mismo sitio; Salir no deja actividades detrás (#17, #19) |
| Menú de pausa abajo | B en el mapa, cada opción y atajo, ajuste «Menú original arriba» | Igual que el menú original (#18) |
| Foco del mando | Toques abajo, Select, HOME con la tecla del mando | El juego no pierde el mando; HOME 6 de 6 (#19) |
| Vistas del panel | Equipo, Mapa, Bolsa, Combate, resumen, tarjeta, Pokédex, reglas, vuelo | Coinciden con las escenas del juego en 3 partidas de prueba (#19, #20) |
| Datos ocultos | Especies no vistas y solo vistas, desafío sin empezar, destinos de vuelo sin visitar | No se muestran (#20) |
| Partidas | Cada ronda trabaja sobre copias y restaura la original | Mismo SHA-256 tras cada ronda (#19, #20) |
| Rendimiento | fps del juego con cada vista abierta | 39,9–40,1 fps, sin huecos de más de 40 ms (#20, ronda 5) |
| Prueba larga | 2 h con Partida 1 en el mapa y el panel recorriendo sus vistas (135 ciclos, 25 muestras), Thor cargando | Ver abajo: estable, sin errores |
| Release firmada | Build de release desde este commit, firma, empaquetado e instalación encima de la 0.1 | En las notas de la release v0.2.0-beta.1, con sus hashes |
| Actualización desde la app | Buscar actualizaciones con la release ya publicada | Se comprobará al publicarla |

### Prueba larga

El 8 de diciembre de 2026, de 06:08 a 08:08 (hora de Madrid), con `tools/soak-test.ps1` sobre la build de diagnóstico de 12dfbd9. La pantalla siguió encendida y nadie tocó la Thor. Esa ejecución usó una copia del script con el arreglo de la capa de SurfaceFlinger y de las temperaturas del kernel que ahora lleva la rama.

| Medida | Inicio | Máximo | Final |
| --- | --- | --- | --- |
| Fps del juego | 40,1 | 40,2 (mínimo 39,9; media 40,1) | 40,2 |
| CPU | 42,4 °C | 42,4 °C | 41,6 °C |
| PSS del proceso del juego y el panel | 476 413 kB | 492 649 kB | 486 645 kB |

La batería, cargando al 80 %, se mantuvo entre 24 y 25 °C. La memoria sube unos 10 MB en los primeros minutos y luego oscila sin tendencia. El sensor de carcasa marcó 30 °C fijos todo el tiempo, así que probablemente no se actualiza. El proceso del juego fue el mismo de principio a fin, sin líneas de error suyas en logcat ni entradas en el búfer de fallos. Partida 1 terminó con el mismo SHA-256.

### Relojes del motor

El runtime de Android da `Graphics.delta`, `Input.delta`, `System.delta` y `System.uptime` en microsegundos enteros; mkxp-z 2.4.2, el de la versión de Windows de Añil, los da en segundos. La beta 0.1 ya convertía `System.uptime`, del que sale el tiempo de juego. La 0.2 convierte también los otros tres, que Essentials usa como segundos en el teléfono, el clima y algún minijuego. Las partidas guardadas en Android antes de la primera conversión (7 de diciembre de 2026) conservan un tiempo de juego inflado.

La copia preparada guarda el perfil Android con el que se importó. Desde la 0.2, la app lo pone al día al abrir el juego si la versión instalada trae otro.

### Diferencias conocidas

- El marco del mapa no dibuja cuatro marcas blancas de 8×2 px de la pantalla del juego.
- Las líneas de vidas y resurrecciones de las reglas usan texto propio: el Libro de Reglas no tiene uno equivalente.
- El panel pregunta «¿Volar a…?» antes de volar; el juego vuela sin preguntar.
- En el launcher de la Thor no aparecen los accesos directos del icono. Ajustes se abre desde el menú lateral del juego (gesto Atrás).
