# Plan de pruebas

Este es un plan de validación futura. Una auditoría estática, un build y una prueba jugable son resultados distintos. Registrar fecha, commit del proyecto, commit del runtime, versión/huella local del juego, configuración del dispositivo y resultado. Depurar logs antes de publicarlos.

Las compilaciones, pruebas y validaciones de PR se ejecutarán en este PC. Se conservará evidencia local identificada por commit y se publicará el resultado depurado cuando corresponda; no se crearán workflows de GitHub Actions.

## Preparación

- Usar copias privadas del juego y partidas de prueba. Conservar un respaldo previo a cualquier importación o conversión.
- Crear contenido propio mínimo para probar motor, displays y puente sin depender del juego.
- Tomar una referencia de funcionamiento del juego de PC y un baseline de Android con panel desactivado.

## Matriz de aceptación

| Área | Casos mínimos | Resultado esperado |
| --- | --- | --- |
| Build | Checkout limpio, dependencias fijadas, ARM64 | APK compilable e instalable; fuente y comandos identificados |
| Importación | Copia fija válida/incompleta, poco espacio y cancelación | Error recuperable y origen intacto |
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
| Distribución | Instalación limpia, actualización firmada, fallo de descarga y versión incompatible | Juego importado y partidas conservados; APK pública sin recursos originales |
| Funciones retiradas | Inicio con/sin red, carga de partida y retorno al título | Sin consulta de versión del juego original, mensajes del actualizador ni inicialización de Discord |
| Canal propio | Versión mayor, misma versión, prerelease, checksum erróneo y cancelación | Solo actualizaciones de la app; instalación Android explícita, sin tocar los datos del juego |

No se considera validado el combate hasta cubrir las mecánicas especiales presentes en los plugins de esta copia. No se considera validado todo el juego hasta documentar el alcance de la partida recorrida.

## Registro de esta primera entrega

Este apartado conserva las comprobaciones iniciales. La compilación posterior y la prueba real de APK del runtime se registran en [M1-STATUS.md](M1-STATUS.md).

- Se ha realizado inspección estática del juego y del código candidato del runtime.
- El estado de herramientas y la inspección ADB se registran en [android-environment.md](android-environment.md).
- `tools/inspect-game.ps1` se ejecutó sobre la copia local: 26.571 archivos y 803.272.565 bytes; inventario coherente con la auditoría. Los hashes de los contenedores permiten identificar la entrada sin publicar su contenido.
- `tools/checkout-runtime.ps1` se ejecutó tanto sobre el checkout de auditoría como desde una carpeta de prueba limpia; ambos terminaron en el SHA fijado en `runtime.lock.json`.
- Se comprobaron sintaxis PowerShell, enlaces Markdown locales y exclusiones Git del juego, `.local/`, configuración Android local y claves de firma.
- Se validó `project.json`, con build local y actualizador aún deshabilitado. GitHub Actions se desactivó y su API confirmó `enabled: false`.
- En M0 no se compiló ni instaló una APK. M1 posterior sí valida un diagnóstico original en Thor; las pruebas jugables de Añil, el reparto entre pantallas y sus guardados permanecen pendientes.
