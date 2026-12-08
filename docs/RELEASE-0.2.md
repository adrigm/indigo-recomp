# Release 0.2.0-beta.1

Registro de pruebas de la segunda beta. Todo se compiló en el PC del proyecto (WSL `IndigoBuild`) y se probó en una AYN Thor con la copia de Añil v4.14 del usuario (internamente 4.1.1). Ninguna prueba usó GitHub Actions ni la nube. Las capturas y los informes completos se quedan en la carpeta privada `.local/` del PC, porque muestran el juego.

## Qué trae

| Fase | Cambio | PR |
| --- | --- | --- |
| F0 | Parches del runtime como archivos propios, aplicables entre ramas | [#16](https://github.com/adrigm/indigo-recomp/pull/16) |
| F1 | Una sola app: arranca directo al juego e importa la copia (ZIP o carpeta) sin PC | [#17](https://github.com/adrigm/indigo-recomp/pull/17) |
| F2 | B en el mapa abre el menú de pausa en la pantalla de abajo | [#18](https://github.com/adrigm/indigo-recomp/pull/18) |
| F3 | El panel con el aspecto del juego: Equipo, Mapa, Bolsa y Combate de 4.ª generación | [#19](https://github.com/adrigm/indigo-recomp/pull/19) |
| F4 | Resumen completo con debilidades, Pokédex, tarjeta, reglas Nuzlocke y vuelo desde el mapa | [#20](https://github.com/adrigm/indigo-recomp/pull/20) |
| F5 | Guías nuevas, prueba larga, firma con Windows PowerShell 5.1 y cerrar el juego desde el aviso de actualización | este registro |

## Matriz de pruebas

| Área | Qué se probó | Resultado |
| --- | --- | --- |
| Pruebas automáticas | `test-menus.rb` (69), `test-pause-menu.rb` (58), `test-exploration-bridge.rb` (26), `GameFilesTest` (19), `AnilBundlesTest` (13), `AnilPreparationTest` (70) | Pasan |
| Importación | ZIP del Explorador y de tar.exe, carpeta, reimportación, ZIP cortado, copia ya preparada en el PC | Correcta en 16–17 s (ZIP) y 151 s (carpeta); los rechazos dejan la copia anterior intacta (#17) |
| Arranque y salida | Icono, Salir, HOME y volver, Ajustes con el juego abierto | El juego vuelve al mismo sitio; Salir no deja actividades detrás (#17, #19) |
| Menú de pausa abajo | B en el mapa, cada opción y atajo, ajuste «Menú original arriba» | Igual que el menú original (#18) |
| Foco del mando | Toques abajo, Select, HOME con la tecla del mando | El juego no pierde el mando; HOME 6 de 6 (#19) |
| Vistas del panel | Equipo, Mapa, Bolsa, Combate, resumen, tarjeta, Pokédex, reglas, vuelo | Coinciden con las escenas del juego en 3 partidas de prueba (#19, #20) |
| Datos ocultos | Especies no vistas y solo vistas, desafío sin empezar, destinos de vuelo sin visitar | No se muestran (#20) |
| Partidas | Cada ronda trabaja sobre copias y restaura la original | Mismo SHA-256 tras cada ronda (#19, #20) |
| Rendimiento | fps del juego con cada vista abierta | 39,9–40,1 fps, sin huecos de más de 40 ms (#20, ronda 5) |
| Prueba larga | 2 h con el panel recorriendo sus vistas: fps, temperatura, memoria y logcat | Pendiente |
| Release firmada | Build de release, firma, empaquetado, instalación encima de la 0.1 | Pendiente |
| Actualización desde la app | Buscar actualizaciones con la release publicada | Se comprobará al publicarla |

## Diferencias conocidas

- El marco del mapa no dibuja cuatro marcas blancas de 8×2 px de la pantalla del juego.
- Las líneas de vidas y resurrecciones de las reglas usan texto propio: el Libro de Reglas no tiene uno equivalente.
- El panel pregunta «¿Volar a…?» antes de volar; el juego vuela sin preguntar.
- En el launcher de la Thor no aparecen los accesos directos del icono. Ajustes se abre desde el menú lateral del juego (gesto Atrás).
