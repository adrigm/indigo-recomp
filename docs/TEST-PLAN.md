# Plan de pruebas

Este es un plan de validación futura. Una auditoría estática, un build y una prueba jugable son resultados distintos. Registrar fecha, commit del proyecto, commit del runtime, versión/huella local del juego, configuración del dispositivo y resultado. Depurar logs antes de publicarlos.

## Preparación

- Usar copias privadas del juego y partidas de prueba. Conservar un respaldo previo a cualquier importación o conversión.
- Crear contenido propio mínimo para probar motor, displays y puente sin depender del juego.
- Tomar una referencia de funcionamiento del juego de PC y un baseline de Android con panel desactivado.

## Matriz de aceptación

| Área | Casos mínimos | Resultado esperado |
| --- | --- | --- |
| Build | Checkout limpio, dependencias fijadas, ARM64 | APK compilable e instalable; fuente y comandos identificados |
| Importación | Carpeta válida/incompleta, poco espacio, cancelación, actualización de datos | Error recuperable y origen intacto |
| Compatibilidad | Título, nueva partida, exploración, puertas, diálogo, menú, audio | Reglas y eventos equivalentes a la referencia de PC |
| Guardado | Nueva partida, copia de PC, exportación, cierre completo, reinstalación mediante actualización | Reanudación coherente y respaldo recuperable |
| Dos displays | Inicio desde ambas pantallas, asignación, intercambio, fallback | Un solo motor y panel en la pantalla elegida |
| Entrada | Tocar panel y mover personaje, mando en panel, cambio de foco, pulsación mantenida | Sin duplicados, pérdida de botones ni estados atascados |
| Ciclo de vida | Home/retorno, suspensión, recreación de Activities, cierre del proceso | Estado consistente, sin reinicio accidental del motor |
| Equipo | Daño, curación, estado, evolución, cambio de miembros y carga | Datos del panel iguales a los del juego |
| Mapa / bolsa | Interiores, regiones, transición de mapa, objeto agotado o no usable | Posición correcta y acciones legales |
| Combate | Salvaje, entrenador, doble, cambio forzado, objetivo, cancelación, sin PP | Turnos válidos y reglas del juego conservadas |
| Puente | Doble toque, revisión antigua, nueva sesión, cola llena, snapshot malformado | Rechazo explícito y juego recuperable |
| Rendimiento | Mismo recorrido y combate con/sin panel, sesión prolongada | FPS, memoria, tiempos de frame y temperatura medidos, sin degradación progresiva |
| Distribución | Instalación limpia y actualización firmada | Datos conservados; APK pública sin recursos originales |

No se considera validado el combate hasta cubrir las mecánicas especiales presentes en los plugins de esta copia. No se considera validado todo el juego hasta documentar el alcance de la partida recorrida.

## Registro de esta primera entrega

- Se ha realizado inspección estática del juego y del código candidato del runtime.
- El estado de herramientas y la inspección ADB se registran en [android-environment.md](android-environment.md).
- `tools/inspect-game.ps1` se ejecutó sobre la copia local: 26.571 archivos y 803.272.565 bytes; inventario coherente con la auditoría. Los hashes de los contenedores permiten identificar la entrada sin publicar su contenido.
- `tools/checkout-runtime.ps1` se ejecutó tanto sobre el checkout de auditoría como desde una carpeta de prueba limpia; ambos terminaron en el SHA fijado en `runtime.lock.json`.
- Se comprobaron sintaxis PowerShell, enlaces Markdown locales y exclusiones Git del juego, `.local/`, configuración Android local y claves de firma.
- No se ha compilado ni instalado una APK del proyecto. Las pruebas jugables, de tacto/foco y de guardados permanecen pendientes.
