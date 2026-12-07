# M5 — Mapa, bolsa y mando en la AYN Thor

El panel inferior ofrece **Equipo**, **Mapa** y **Bolsa**. El mapa sitúa al jugador en los gráficos originales importados según su región y progreso. La bolsa muestra bolsillos, cantidades y descripciones. El reordenado del equipo y el uso de objetos se ejecutan mediante las pantallas y operaciones de Añil.

## Mando

| Botón | Función |
| --- | --- |
| **Select** | Alternar el mando entre juego y panel |
| **L / R** | Cambiar de pestaña con el foco en el panel |
| **Cruceta** | Navegar por fichas, objetos y controles |
| **A** | Seleccionar o confirmar |
| **B** | Cancelar la confirmación activa o devolver el mando al juego |

El botón táctil de foco permanece visible en las tres pestañas. Al iniciar una acción que abre una pantalla de Añil, el mando vuelve al juego para continuar el flujo original. En modo de una pantalla, **Panel Indigo** se abre desde el menú del runtime.

## Datos y acciones

- Al desbloquear el mapa original, el panel muestra su imagen y las capas disponibles por progreso. La zona actual se obtiene de los metadatos de Añil. Un interior sin coordenadas puede usar la última ubicación visitada con datos regionales.
- La bolsa se consulta por bolsillo y página. El panel ofrece el uso de objetos con una acción de uso registrada en el juego. Cuando el objeto requiere elegir un Pokémon, la elección y el consumo se realizan en la pantalla original.
- El puente ejecuta las peticiones desde el hilo del motor. El juego comprueba sesión, revisión, fase, argumentos y estado actual antes de iniciar la acción. [Protocolo del panel](bridge-protocol.md).

## Validación

La prueba local `ruby tools/test-exploration-bridge.rb` comprueba el rechazo por cambio de sesión, revisión o estado, el bloqueo de fase, los argumentos y la ejecución única tras la confirmación de Android.

| Prueba en la Thor | Resultado |
| --- | --- |
| Mapa y progreso | El panel mostró Laboratorio y Kanto. Al habilitar el mapa en una copia de prueba, mostró el gráfico de Kanto. Se comprobó el punto contra el mapa original y su desplazamiento al pasar por Ruta 12 y Escuela. |
| Bolsa | Mostró nombres, cantidades y descripciones. El bolsillo Medicinas filtró el inventario y el bolsillo Poké Balls vacío no mostró objetos. |
| Menús originales | El panel abrió el mapa y la bolsa de Añil en la pantalla superior. Se pudo volver a la exploración. |
| Objeto elegido desde el panel | En el selector original se eligió a Charmander. Poción pasó de 2 a 1 y Charmander pasó de 13/22 a 22/22 PS. |
| Acción bloqueada | Durante un diálogo, el panel deshabilitó el uso de Poción. El intento por tacto conservó la cantidad en 1. |
| Reordenado | Se cambió el primer miembro de Charmander a Bulbasaur desde el panel. El orden llegó del estado confirmado por el motor. |
| Mando | Se recorrieron las pestañas, los objetos y las confirmaciones con entrada ADB. El usuario probó la compilación final en la Thor y confirmó que funciona. |

El cambio de región se verificó con datos de prueba. En esta copia de Añil, el segundo gráfico regional existe, pero los mapas jugables con posición definida pertenecen a la primera región.

La APK ARM64 se compiló localmente. SHA-256 de la compilación final `b20e5c311c91a403f1e50ab8d6913bbcf31bfbb979e790e0ad64e7b86c6f6cae`.
