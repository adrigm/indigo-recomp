# M7 · Beta ARM64

Registro de la AYN Thor del 7 de diciembre de 2026. La [beta 0.1.0-beta.1](https://github.com/adrigm/indigo-recomp/releases/tag/v0.1.0-beta.1) contiene la app y el runtime ARM64. Los archivos de Añil y las partidas se aportan mediante la importación local.

| Dato | Valor |
| --- | --- |
| Aplicación | `io.github.adrigm.indigo` |
| Código de versión | 2 |
| SDK mínimo / destino | 21 / 37 |
| SHA del port compilado | `ba51b8c85fb6adfdcbdb1a3d0c11f19ae0f14cf5` |
| SHA del runtime | `88d16d3fbce67e74a0d219e2ab9e81588184b1a2` |
| SHA-256 de la APK | `d38b6fea4e4ca3971e6c2bc53098737e3aaf0d24a6c70fdbdc5ef57c6ad3c1ad` |

La APK se compiló en un worktree limpio con WSL2 en el PC Windows. Se comprobó la firma, el manifest y las siete bibliotecas ARM64. Una segunda compilación y firma en el mismo entorno reprodujo el SHA-256. El empaquetado cotejó el contenido de la APK firmada con la compilada y generó las fuentes correspondientes con los avisos. Los seis assets de GitHub se contrastaron con sus hashes locales. GitHub Actions estaba deshabilitado. [Flujo de compilación](LOCAL-BUILDS.md) · [Avisos de terceros](THIRD-PARTY.md).

## Validación de datos y actualizaciones

| Prueba | Resultado |
| --- | --- |
| Instalación limpia y preparación | Se instaló una versión interna no depurable con código 1. Se importaron copias privadas por el selector de Android y se creó y reabrió un guardado en Casa. |
| Canal de actualización | Con el canal estable se recibió el aviso de que no había una versión compatible. Al habilitar preliminares se encontró la versión 2 en GitHub. |
| Descarga e instalación | La app descargó y verificó la APK. Se volvió de Ajustes sin conceder permiso, luego se concedió y se canceló el instalador. El código instalado siguió siendo 1. Al repetir y confirmar, Android instaló el código 2. El SHA-256 de la APK instalada coincide con el asset de GitHub. |
| Conservación | Tras actualizar se conservaron las dos entradas de la biblioteca y las preferencias de juego comprobadas. La exportación SAF anterior y posterior a la actualización devolvió los mismos hashes para la partida y su copia `.bak`. |
| Restauración | Se importó el ZIP y se recuperó la copia privada anterior desde el mismo menú. La partida restaurada cargó en Casa con el panel abajo. |
| Diagnóstico separado | Se instaló la compilación de diagnóstico de M7 sobre la anterior en la Thor. Sus archivos de prueba conservaron los hashes. El lanzador incluye la exportación de partidas para pasarlas a la beta. |
| Ventanas y panel | Con una copia preparada usando el adaptador actual, el juego abrió centrado en frío. Al volver desde Inicio siguió el mismo proceso de juego. Se cerró y reabrió el panel con Select. El ajuste de Equipo quita el botón de ordenar y conserva el atajo X. |
| Exploración y combate | Se cargó una segunda partida de prueba importada del diagnóstico, se salió del Laboratorio y se recorrió Pueblo Paleta hasta el primer tramo de hierba. En un combate contra Mareep se eligió Ascuas desde el panel táctil. La escena y la animación se vieron arriba y las pestañas de exploración se ocultaron durante el combate. |
| Controles de entrada | 17 casos automatizados del puente y 80 aserciones sintéticas de recuperación. Se comprobaron casos de archivo malformado, conflictos y recuperación tras interrumpir una promoción de guardados. Las pruebas de metadatos incluyeron rechazar versión anterior, ABI, SDK, paquete, certificado o hash incompatibles. |

Los ZIP de diagnóstico anteriores al adaptador actualizado pueden abrir con un área de juego pequeña y guardar un tiempo de juego incorrecto. Se debe preparar un ZIP con las herramientas del commit actual y migrar con **Copias de partidas**. El tiempo ya grabado en una partida se conserva al actualizar.

## Renderizado y temperatura

Se tomaron 13 muestras de la superficie del juego en Casa durante 5 min 33 s con el panel abierto, incluidos cambios de pestaña. SurfaceFlinger registró entre 39,87 y 40,18 fotogramas presentados por segundo. El percentil 95 de los intervalos entre fotogramas quedó entre 33,53 y 33,55 ms. El PSS del proceso de juego fue de 427 a 439 MiB. Android informó 28 °C en la batería y estado térmico 0 en las muestras. Una muestra puntual en la misma sala con el panel cerrado dio 40,77 fotogramas por segundo y 419 MiB de PSS. La consola estaba conectada al PC durante la medición.

## Alcance

La validación de combate salvaje, de entrenador y doble está en [M6](M6-STATUS.md). Los casos de exploración y foco del mando están en [M5](M5-STATUS.md). La beta se probó en una Thor y en las escenas descritas. Quedan la autonomía en batería, recorridos más largos, otros dispositivos y las combinaciones de eventos fuera de esos recorridos. La evidencia pública se limita al informe depurado.
