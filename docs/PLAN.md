# Plan de port a Android y dos pantallas

Fecha de partida: 7 de diciembre de 2026. Objetivo de producto: jugar a la copia local de Pokémon Añil en AYN Thor con controles físicos y un panel táctil útil en la pantalla inferior. Este documento distingue los hitos implementados y probados del trabajo pendiente; los registros enlazados detallan lo comprobado.

## Alcance técnico

Se compilará el motor C/C++ mkxp-z para Android ARM64. El juego seguirá ejecutando sus scripts Ruby de Pokémon Essentials; la interfaz del panel será Android nativa, con Kotlin como opción inicial. Esta vía conserva las reglas, eventos y formato de partida del juego, cuya equivalencia deberá verificarse. No se presupone que el ejecutable Windows ni sus DLL funcionen en Android.

El runtime propuesto por el usuario es el primer candidato. Se mantiene aislado y fijado por commit hasta superar una compilación limpia y el arranque de Añil. Una reescritura completa del juego en otro motor queda fuera de esta primera ruta.

Decisión de producto: la distribución de Añil es una base fija y no se buscarán ni descargarán actualizaciones del juego original. Se retirarán su actualizador y Discord del perfil del port. El canal propio actualizará únicamente la aplicación, los adaptadores y las mejoras, preservando recursos importados y partidas; ver [actualizaciones propias](UPDATES.md).

Restricción de infraestructura: las compilaciones y validaciones de PR se ejecutarán en este PC. No se crearán workflows de GitHub Actions por defecto. Los artefactos de las releases se compilarán localmente y se subirán a GitHub; ver [compilación local](LOCAL-BUILDS.md).

## Reparto de funciones

| Contexto | Pantalla superior | Pantalla inferior |
| --- | --- | --- |
| Exploración | Mapa jugable, personajes, diálogos y eventos originales | Equipo, localización, mapa regional, accesos a bolsa y ajustes |
| Menús | Menú original disponible durante la transición | Fichas y consultas; acciones habilitadas según el estado del juego |
| Combate | Escena, animaciones, mensajes y resultado | Luchar, movimientos, objetivos, cambio, bolsa y huida cuando proceda |
| Una pantalla / pantalla secundaria ausente | Juego con acceso al panel | Panel superpuesto o alternable en el mismo display |

Los datos ocultos del rival y las zonas aún desconocidas no se mostrarán por defecto. El panel no añadirá curaciones, viajes ni acciones que el juego no permita.

## M0 — Base de proyecto y auditoría

Entregables: repositorio público, plan, inventario del juego, evaluación del runtime y comprobación del entorno Android. Mantener el juego y las partidas fuera de Git. Registrar la discrepancia entre el nombre de la carpeta y la versión interna, y fijar una huella de la copia usada antes de modificarla.

Salida: estructura pública revisada y siguiente experimento definido. Las auditorías no equivalen a compatibilidad demostrada.

Entregado en esta primera etapa: repositorio público, auditorías estáticas, inspección ADB de la Thor y herramientas iniciales comprobadas. Las fases M1–M7 están registradas en [GitHub Issues](https://github.com/adrigm/indigo-recomp/issues). La compilación y prueba posteriores corresponden a M1.

## M1 — Runtime ARM64 reproducible

Completado el 7 de diciembre de 2026: build ARM64 local desde fuentes fijadas, APK firmada instalada en Thor y diagnóstico original aprobado con imagen, mando, sonido y suspensión/reanudación. La recompilación incremental produjo la misma APK. Ver [registro de M1](M1-STATUS.md). La validación no acredita todavía compatibilidad con Añil ni bit a bit desde una segunda máquina limpia; los límites de APT/Maven quedan documentados.

Depende de M0. Preparar en este PC SDK/NDK/JDK y entorno de dependencias nativas según el commit candidato. Verificar que todas las versiones declaradas se pueden resolver. Usar Docker con backend Linux o WSL2 local; Android Studio por sí solo no cubre toda la cadena de compilación del upstream. No se usará CI alojado para compilar.

Entregables: instrucciones exactas, versiones fijadas, APK de diagnóstico compilada desde fuente, logs depurados y primer arranque del motor con contenido de prueba propio. Fijar también los SHA/hashes de dependencias transitivas, incluida la rama de Ruby descargada por upstream. Asignar identificador de aplicación y firma propios antes de distribuir builds del proyecto.

Criterio de aceptación: un checkout limpio produce una APK ARM64 instalable en la Thor. Si el HEAD candidato no compila, registrar el fallo, seleccionar un commit o ajuste justificable y actualizar el lock. No cambiar versiones por tanteo sin dejar constancia.

## M2 — Añil jugable en una pantalla

Probado el 7 de diciembre de 2026 en la AYN Thor. La APK ARM64 compilada en este PC ejecutó la copia privada preparada, importada mediante el selector de Android. Se verificaron la introducción, exploración en Pueblo Paleta, selección del inicial, primer combate contra Azul, audio, confirmación y pausa con el mando físico, guardado y recarga. También se cargó una copia de una partida de Windows. El [registro de M2](M2-STATUS.md) recoge los pasos y el alcance de cada prueba.

Depende de M1. Crear copia de trabajo privada del juego. Determinar qué scripts carga realmente el runtime, el orden de plugins y cómo aplicar un adaptador propio sin modificar la instalación original. Resolver APIs Windows, rutas, fuentes y diferencias de mkxp-z mediante cambios mínimos y medidos.

Entregables: importación local mediante selector de archivos de Android a almacenamiento de la app; perfil de compatibilidad; controles físicos configurables; copia e importación/exportación de partidas. Retirar del perfil Android el actualizador original (comprobación, mensajes, descargas y ejecución) y Discord (carga de librería y callbacks), sin modificar la copia de origen. Medir espacio libre y dar errores recuperables durante la importación. No activar los ocho parches AAI que no forman parte del bundle actual.

Criterio de aceptación: título, nueva partida, exploración, combate, menú, audio, guardado y reanudación tras cerrar la app. Abrir únicamente copias de partidas de PC hasta comprobar la compatibilidad en ambos sentidos. Registrar qué zonas se han probado.

## M3 — Prueba real de las dos pantallas

Validado el 7 de diciembre de 2026 en la AYN Thor. Añil corrió arriba con un panel táctil abajo. Se probaron el intercambio desde el lanzador, el panel integrado, la suspensión y el retorno. El usuario comprobó el mando después de tocar la pantalla inferior y la recuperación del panel con el botón AYN. [Registro de M3](M3-STATUS.md).

Puede investigarse en paralelo con M2 tras M1. Enumerar displays y comprobar su tipo, flags y permisos. Probar una Activity de panel en el display secundario usando las APIs oficiales. Evaluar Presentation solo si el display y la versión de Android lo permiten.

Entregables: juego arriba y panel de diagnóstico abajo; elección e intercambio de pantallas; un solo motor; fallback a una pantalla. Medir cómo se enrutan botones y tacto al cambiar el foco.

Criterio de aceptación: tocar abajo permite seguir jugando arriba; ningún botón se duplica ni queda pulsado; suspensión, retorno, recreación de Activity y pérdida de display conservan un estado coherente. No fijar IDs de display en el código.

## M4 — Equipo en vivo y puente de estado

Implementado el 7 de diciembre de 2026: panel Android nativo de consulta del equipo y adaptador Ruby propio conectado mediante JNI. Muestra PS, estado, nivel, tipos, movimientos con PP y objeto equipado a partir del juego importado. En un encuentro salvaje en la Thor se comprobó la actualización natural de PS de 22/22 a 19/22 y de Arañazo de 35/35 a 34/35 PP. El [registro de M4](M4-STATUS.md) recoge las pruebas y sus límites.

Se apoya en M2 y M3. El adaptador consulta el estado en el hilo del juego aproximadamente cada 200 ms y publica snapshots versionados cuando cambia o se reabre el panel. Las fichas usan recursos de la copia importada. M4 mantiene el panel en modo de consulta; las acciones sobre la partida quedan para M5 y M6.

La validación contempla cambios de equipo, daño, curación, evolución y carga de partida, además de comparar el coste con el panel desactivado. La cobertura ejecutada y las mediciones se documentan en el registro de M4.

## M5 — Mapa, bolsa y acciones de exploración

Implementa el mapa regional y la bolsa en el mismo panel del equipo. Un botón visible y **Select** alternan el foco del mando. El panel permite navegar con cruceta, A, B y L/R. El motor conserva las acciones de exploración y valida su contexto antes de ejecutarlas. [Registro de M5](M5-STATUS.md).

Depende de M4. Mapa regional con posición y región reales; bolsa con cantidades y descripciones del juego. Añadir acciones de una en una, empezando por abrir los menús originales y, después, usar los métodos de juego apropiados.

Entregables: consultas de mapa/bolsa, cambio de orden y uso de objetos donde proceda, con respuesta de éxito o rechazo. Comprobar mapas interiores, cambios de región, eventos, cantidades cero y cargas de partida.

Criterio de aceptación: todas las acciones pasan por las reglas del motor y se rechazan durante diálogos, eventos o fases incompatibles. No escribir variables de partida directamente desde Android.

## M6 — Combate táctil en la pantalla inferior

Implementa las decisiones de los selectores de Añil en el panel inferior. Durante el combate la pantalla superior muestra la escena y los mensajes, y la vista inferior oculta las pestañas de exploración. [Registro de M6](M6-STATUS.md).

Depende de M4 y de la validación del combate original en M2; puede desarrollarse en paralelo con partes de M5. Integrar selección de comandos, movimientos y objetivos en los puntos de decisión del juego. No reconstruir sus reglas en Kotlin.

Entregables: comandos y PP actualizados, selección de objetivo cuando corresponda, cambio de Pokémon, objetos y huida, con cancelación y confirmación de estado. Incorporar las mecánicas concretas de los plugins de Añil al inventariarlas.

Criterio de aceptación: combates salvajes, entrenadores y dobles, cambios forzados, estados, falta de PP, animaciones y fin de combate sin bloqueos. Una pulsación repetida o un snapshot antiguo no pueden registrar dos turnos ni una acción inválida. El menú original seguirá siendo una vía de recuperación hasta completar la cobertura.

## M7 — Beta y distribución

La beta ARM64 se publicó con APK firmada, sumas SHA-256 y fuentes correspondientes. Se verificaron la instalación limpia de la versión interna, la actualización desde GitHub y la restauración de una partida en la Thor. El [registro de M7](M7-STATUS.md) documenta el alcance y las mediciones.

Depende de M2–M6. Pruebas prolongadas, rendimiento térmico, consumo, ciclo de vida, migraciones y actualización de APK conservando datos. Automatizar las comprobaciones con scripts locales reproducibles para PR y releases; inicialmente construir únicamente ARM64. Adjuntar evidencia depurada de las validaciones locales, sin ejecutar GitHub Actions.

Entregables: APK sin archivos originales del juego, código fuente correspondiente, instrucciones de importación, avisos de licencia, informe de compatibilidad y mecanismo de recuperación de partidas. Preparar GitHub Releases con versión, `versionCode`, checksum y notas de cambios; la instalación seguirá el flujo de Android. La clave de firma permanece privada y estable. El canal propio nunca descargará recursos ni versiones del juego original.

Criterio de aceptación: completar la matriz del [plan de pruebas](TEST-PLAN.md), identificar límites conocidos y verificar instalación limpia y actualización. No afirmar que todo el juego funciona basándose en el arranque o en una única sesión.

## Orden y decisiones pendientes

Ruta crítica: **M0 → M1 → M2 + M3 → M4 → M5 + M6 → M7**. M2 permite jugar a la copia importada, M4 añade el equipo nativo en vivo y M5 amplía el panel a exploración.

M6 incorpora los comandos de combate al panel. M7 ampliará las pruebas prolongadas, guardados y distribución.

## Después de la beta 0.1: mejora integral (F0–F6)

Tras la beta, el objetivo pasó a ser un companion con estilo Pokémon e integrado en una sola app, con PokeDaisy como referencia del reparto entre pantallas.

- **F0** base técnica: parches del runtime como archivos propios. **F1** una sola app que arranca directo al juego e importa la copia sin PC. **F2** B en el mapa abre el menú de pausa abajo. **F3** el panel con el aspecto del juego. **F4** companion completo: resumen, Pokédex, tarjeta, reglas Nuzlocke y vuelo.
- **F5** release 0.2.0-beta.1: guías nuevas, banco de capturas, prueba larga con fps, temperatura y memoria, y release firmada. El [registro de la 0.2](RELEASE-0.2.md) recoge las pruebas.
- **F6** temas del panel: Añil, Nítido (fuente limpia), Moderno (claro y plano) y Retro (pastel, marcos gruesos, al estilo de la 4.ª generación). Se eligen en Ajustes › Tema del panel; la [arquitectura](ARCHITECTURE.md) explica cómo se dibujan.
