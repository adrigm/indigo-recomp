# Protocolo del panel

La versión 1 usa JSON UTF-8 por el enlace JNI existente de `Android.bridge`. M4 introdujo la consulta del equipo, M5 añadió exploración y M6 incorporó las decisiones de combate.

## Estado publicado

Cada snapshot incluye `protocolVersion`, `sessionId`, `revision`, `scene`, `capabilities` y `party`. `sessionId` cambia al arrancar o cargar una partida. `revision` crece dentro de esa sesión.

M4 publica `view_party` cuando hay un jugador cargado. En el título y durante la carga, se publica un equipo vacío sin esa capacidad. El panel conserva el miembro seleccionado al reordenar un mismo equipo y vuelve al primero al cambiar de partida.

Ejemplo ficticio de cabecera:

```json
{
  "protocolVersion": 1,
  "sessionId": "example-session",
  "revision": 42,
  "scene": "overworld",
  "capabilities": ["view_party"],
  "party": []
}
```

Cada miembro incluye identidad de sesión, nombre, especie, nivel, PS actuales y máximos, estado, tipos, movimientos con PP y objeto equipado. El icono es una ruta relativa resuelta por el juego y leída del árbol privado importado. Las rutas fuera de las carpetas de iconos y huevos se rechazan.

Cuando se abre **Mapa**, el snapshot añade `map` con zona, región, celda y coordenadas del marcador sobre el PNG original. La ruta de la imagen y las capas dependen del progreso real del juego. `positionSource` indica si la posición procede de los metadatos de la zona o del último mapa visitado con coordenadas. **Bolsa** añade `bag` con bolsillos, una página de hasta 40 objetos, cantidades y descripciones. El bolsillo 0 agrupa todos los objetos y las páginas empiezan en 0.

El adaptador se ejecuta en el hilo Ruby y comprueba cambios cada 200 ms en exploración y 100 ms en combate. Consulta el mapa o la bolsa cuando la pestaña correspondiente está abierta y deja de consultar el juego al cerrar el panel. El puente admite hasta 64 KiB, seis miembros, cuatro tipos por miembro y ocho movimientos por miembro. JNI recibe un mensaje y conserva como máximo uno pendiente. Android comprueba la versión y las revisiones en un hilo de análisis y entrega el modelo inmutable a la interfaz.

## Comandos de exploración

El estado `explorationReady` y las capacidades del snapshot habilitan los controles. Android conserva una solicitud pendiente como máximo. El juego la obtiene por `indigo.explore.take` en la forma ASCII `id|sesión|revisión|acción|argumentos…`. Los identificadores y argumentos se limitan a caracteres alfanuméricos, punto, guion y guion bajo. Si una solicitud permanece en cola más de 2,5 s, caduca.

| Acción | Argumentos | Operación |
| --- | --- | --- |
| `open_map` | Ninguno | Abre la pantalla original si está desbloqueada |
| `open_bag` | Ninguno | Abre la bolsa original |
| `reorder_party` | Identificadores de la permutación completa | Usa la operación de intercambio del equipo del juego |
| `use_item` | Identificador del objeto y miembro opcional | Usa el flujo de bolsa del juego y deja allí la elección del objetivo cuando corresponde |

Ruby recibe la petición durante el muestreo y la ejecuta desde la actualización exterior de `Scene_Map`. Revalida sesión, revisión, contexto y estado antes de aceptar. La primera respuesta `id|started` confirma que empieza el flujo y devuelve el mando al juego. La respuesta terminal `id|resultado` informa del éxito, la salida de un menú, la falta de efecto o el rechazo. El siguiente snapshot refleja el nuevo estado. Cerrar el panel invalida las peticiones que seguían en cola.

## Comandos de combate

Durante un combate, `battle` describe la decisión que admite el menú original. Incluye `battleId`, `decisionId`, `phase`, `turn`, `actorIndex`, nombre del Pokémon, indicación de cancelación y opciones con identificador opaco, etiqueta, detalle y disponibilidad. `cursorToken` señala la opción seleccionada en el juego. Durante el combate, el panel mantiene la vista de combate y no solicita datos de exploración.

`battle_choose` envía los identificadores de batalla y decisión, el turno, el participante y el identificador de la opción. `battle_cancel` envía el mismo contexto sin opción. Ambas usan la sesión, revisión y confirmación de inicio del puente. Ruby comprueba que la decisión sigue abierta y que la opción sigue disponible antes de entregar una sola pulsación al selector que está ejecutando el juego. La siguiente decisión o una animación invalidan los identificadores anteriores.

## Primeras capacidades

| Etapa | Consulta | Acción |
| --- | --- | --- |
| M4 | Equipo y ficha de miembro | Navegar en el panel |
| M5 | Posición, mapa y bolsa | Abrir menús, ordenar o usar objetos tras validación |
| M6 | Fase de combate y opciones legales | Elegir comando, movimiento, objetivo, cambio o cancelación |

## Límites a comprobar

Acotar tamaño de mensajes, profundidad JSON y cola; descartar snapshots supersedidos, aplicar presión inversa y reportar errores sin bloquear el juego. Definir los límites tras medir snapshots reales. Los nombres con tildes y otros caracteres, valores ausentes y mecánicas de plugins forman parte de la validación.
