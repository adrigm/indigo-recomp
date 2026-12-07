# M6 — Combate en dos pantallas

En un combate, el panel inferior se dedica a la decisión activa. Las pestañas de exploración se ocultan hasta que termina el encuentro. La presentación usa fondos oscuros y acentos de color para distinguir las acciones.

## Uso en la Thor

- Toca una acción abajo, o asigna el mando al panel con **Select** o el botón **Mando**. La cruceta recorre las opciones, A confirma y B cancela cuando la fase lo admite.
- La pantalla del juego conserva la escena, los Pokémon, las animaciones y los mensajes. Los menús de decisión cubiertos aparecen abajo con el panel secundario abierto. Si cierras el panel o desaparece la segunda pantalla, el juego recupera la presentación original.
- El resumen, algunos diálogos auxiliares y los controles especiales que abra el propio juego siguen disponibles arriba. Puedes devolver el mando al juego en cualquier momento con **Select**.

## Integración

El panel consulta las opciones del selector original y entrega una pulsación al mismo selector tras comprobar sesión, revisión, combate, turno, participante e identificador de decisión. El motor conserva las reglas, el consumo y la resolución del turno. [Protocolo del panel](bridge-protocol.md).

La prueba local `ruby tools/test-exploration-bridge.rb` cubre solicitudes antiguas, turno o Pokémon incorrecto, cancelación bloqueada, opciones deshabilitadas y entrega única.

## Validación en la Thor

Los encuentros de la matriz se iniciaron mediante el motor de Añil en una copia de prueba, con equipos y objetos temporales.

| Comprobación | Resultado |
| --- | --- |
| Salvaje, PP y doble toque | Impactrueno con 0 PP quedó deshabilitado. Dos toques seguidos sobre Gruñido consumieron un solo PP, de 40 a 39. Volver devolvió al menú de comandos. |
| Cambio y huida | Pikachu se sustituyó por Pidgey desde el panel y la opción Huir devolvió al mapa. |
| Entrenador individual | Se eligieron Ataque Rápido y Onda Trueno contra Jano. El motor aplicó la parálisis a Weedle. |
| Doble | Contra Jano y Teresa se seleccionó Caterpie para Pikachu y Weedle para Pidgey. Se registraron dos decisiones de distintos Pokémon y el motor resolvió el turno. |
| Cambio forzado | Tras el debilitamiento de Magikarp, el panel exigió un reemplazo y Pikachu entró al combate. |
| Sin PP en todos los movimientos | Luchar mostró el aviso del juego y el motor ejecutó el movimiento de emergencia, con daño y retroceso. |
| Objeto y destinatario | En la compilación final se eligieron Poción, Usar y Pikachu abajo. Pikachu pasó de 24/37 a 37/37 PS y la bolsa pasó de cinco pociones a cuatro. |
| Reparto de pantallas | Se comprobó arriba la escena sin selectores durante comandos, movimientos, bolsa, destinatario y equipo. Al cerrar el panel reapareció el menú original. Al reabrirlo con Select se recuperó la separación. |
| Foco y pestañas | Con el mando asignado al juego, la cruceta desplazó la selección visible abajo. Con el mando asignado al panel, L/R no abrió las vistas de exploración durante el encuentro. Al escapar volvieron las pestañas. |
| Partidas | Los hashes de dos archivos de partida coincidieron antes y después de las pruebas. |

La cobertura física incluye los casos descritos. Megaevolución y cambio de posición se integran cuando el selector los ofrece y se verificaron con pruebas sintéticas. La APK ARM64 se compiló e instaló desde este PC. SHA-256 `70fdc21cfe46af4a74e5f7f9060fcadc3dd4d5c1fe7a7c4f54ce922f4c6c28ce`.
