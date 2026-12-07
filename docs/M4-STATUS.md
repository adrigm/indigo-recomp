# M4 — Equipo en vivo en la AYN Thor

La APK ARM64 muestra el equipo de la partida abierta en el panel inferior. Cada ficha incluye icono, nombre, especie, nivel, PS, estado, tipos, movimientos con PP y objeto equipado. Los iconos se leen de la copia importada.

## Uso

- Con la disposición **Automático**, el juego se abre arriba y **Equipo** abajo. Toca una ficha para consultarla mientras el mando sigue controlando el juego.
- Toca **Mando: juego** para navegar por las fichas con la cruceta. Pulsa **B** o vuelve a tocar el botón para devolver el mando al juego.
- Puedes recuperar el panel con **Equipo** en el menú del juego. En modo **Una pantalla**, ese acceso abre las fichas sobre el juego.

## Integración

El adaptador Ruby se incluye en la APK. Se activa al arrancar una copia preparada de Añil y observa el equipo en el mismo hilo que ejecuta el juego. Basta actualizar la APK para utilizar una copia que ya se hubiera importado con M2.

El motor publica snapshots de solo lectura por JNI. El modelo Android valida las revisiones por sesión y conserva la selección al reordenar un mismo equipo. El [protocolo del panel](bridge-protocol.md) describe el formato, los límites y la frecuencia de muestreo.

## Validación local

| Comprobación | Resultado en la Thor |
| --- | --- |
| Inicio y carga de partida | El panel muestra el estado sin partida en el título. Al cargar una copia de prueba, muestra a Charmander con sus datos e icono. |
| Combate salvaje de Ruta 1 | En un turno contra Mareep, el panel pasó de 22/22 a 19/22 PS y Arañazo bajó de 35/35 a 34/35 PP. |
| Dos miembros, curación y orden | En una segunda copia, una prueba controlada añadió a un Bulbasaur con apodo con Ñ, Baya Aranja y envenenamiento. La curación pasó de 18/37 a 37/37 PS, limpió el estado y la ficha siguió seleccionada al invertir el orden. |
| Evolución | La escena original de evolución, iniciada con la prueba controlada, actualizó la especie a Ivysaur, su icono y su máximo de PS a 41. |
| Tacto y foco | Un toque cambió de ficha con el mando asignado al juego. Después de asignar el mando al equipo, una cruceta inyectada con ADB cambió de ficha y B devolvió el foco al juego. |
| Cierre y reapertura | Al reabrir el panel inferior desde el menú del juego, el equipo reapareció con el mismo motor activo. |
| Una pantalla | El panel integrado mostró la ficha sobre Añil. El detalle se pudo desplazar hasta el objeto equipado y B cerró el panel. |
| Actualización | La instalación sobre el runtime anterior conservó el import. Los hashes de dos archivos de partida verificados coincidieron antes y después de las pruebas. |

El diagnóstico de rendimiento se ejecutó en una compilación del mismo puente previa al último ajuste visual. En dos ventanas de 10 segundos en el mismo mapa se registraron 401 llamadas a la actualización gráfica en ambas. Con el panel cerrado, el adaptador no leyó el equipo y el coste p95 de su enlace fue de 0,073 ms. Con el panel abierto, el coste p95 fue de 0,663 ms y las 47 consultas sumaron 25,7 ms. Al abrir el panel se envió un snapshot. El equipo inmóvil no generó más envíos. El muestreo quedó en 200 ms. Estas cifras miden el adaptador Ruby en esa escena.

La compilación y la instalación se hicieron en este PC. SHA-256 de la APK probada `2757a2d084ba4ce45fc5b2907986cecf3897652f9c8ad807c07d00e3eafff724`.
