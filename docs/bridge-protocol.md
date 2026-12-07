# Protocolo del panel

M4 implementa la consulta del equipo en la versión 1. Usa JSON UTF-8 por el enlace JNI existente de `Android.bridge`. La cola de comandos para M5 y M6 sigue en diseño.

## Estado publicado

Cada snapshot de M4 incluye `protocolVersion`, `sessionId`, `revision`, `scene`, `capabilities` y `party`. `sessionId` cambia al arrancar o cargar una partida. `revision` crece dentro de esa sesión.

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

El adaptador se ejecuta en el hilo Ruby y comprueba cambios cada 200 ms. Al cerrar el panel, deja de consultar el equipo. El puente admite hasta 16 KiB, seis miembros, cuatro tipos por miembro y ocho movimientos por miembro. JNI recibe un mensaje y conserva como máximo uno pendiente. Android comprueba la versión y las revisiones en un hilo de análisis y entrega el modelo inmutable a la interfaz.

## Comandos para M5 y M6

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
