# Protocolo del panel, borrador v0

Propuesta para M4–M6; aún no implementada ni estabilizada. Transporte inicial candidato: mensajes JSON UTF-8 por `Android.bridge` de Ruby a Android y una cola JNI de comandos que Ruby consulta en sus puntos seguros.

## Estado publicado

Cada snapshot debe incluir `protocolVersion`, `sessionId`, `revision`, `scene`, `capabilities` y los datos disponibles del equipo, mapa, bolsa o combate. `sessionId` cambia al arrancar o cargar una partida; `revision` crece dentro de esa sesión.

Las capacidades expresan qué acciones permite el juego **en ese instante**. Una pantalla de carga, un diálogo, una animación y una selección de objetivo tienen conjuntos de acciones diferentes. Los IDs de Pokémon, objetos, mapas y movimientos se extraen de la versión importada. No asumir números de la Pokédex oficial como claves universales.

Ejemplo ficticio de cabecera:

```json
{
  "protocolVersion": 0,
  "sessionId": "example-session",
  "revision": 42,
  "scene": "overworld",
  "capabilities": ["view_party", "view_map"]
}
```

## Comandos

Campos mínimos: `requestId`, `sessionId`, `expectedRevision`, `action` y argumentos tipados. En combate añadir identificador de batalla, turno, fase y participante cuando sea necesario.

El motor valida sesión, contexto, fase y argumentos antes de actuar. Una revisión antigua se rechaza o revalida explícitamente según el tipo de acción. `requestId` evita consumir una solicitud dos veces. No aceptar código Ruby, rutas arbitrarias ni escritura libre de propiedades desde Android.

La respuesta contiene el `requestId`, estado aceptado/rechazado, motivo legible por el panel y revisión resultante. Una confirmación de recepción no equivale a una acción completada. Al cargar partida, recrear sesión o perder conexión, cancelar comandos pendientes y deshabilitar temporalmente los botones.

## Primeras capacidades

| Etapa | Consulta | Acción |
| --- | --- | --- |
| M4 | Equipo y ficha de miembro | Navegar en el panel |
| M5 | Posición, mapa y bolsa | Abrir menús, ordenar o usar objetos tras validación |
| M6 | Fase de combate y opciones legales | Elegir comando, movimiento, objetivo, cambio o cancelación |

## Límites a comprobar

Acotar tamaño de mensajes, profundidad JSON y cola; descartar snapshots supersedidos, aplicar presión inversa y reportar errores sin bloquear el juego. Definir los límites tras medir snapshots reales. Los nombres con tildes y otros caracteres, valores ausentes y mecánicas de plugins forman parte de la validación.
