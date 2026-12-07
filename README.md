# Indigo Android

Port de **Pokémon Añil** a Android ARM64, pensado para la **AYN Thor**: el juego en la pantalla superior y un panel táctil nativo de equipo, combate, mapa y bolsa en la inferior.

**Estado: M1 completado (7 de diciembre de 2026). Runtime ARM64 compilado localmente, instalado y probado en AYN Thor. Añil todavía no se ha probado.**

El [registro de M1](docs/M1-STATUS.md) documenta la compilación, firma, diagnóstico gráfico, mando, audio y suspensión/reanudación. La siguiente etapa es arrancar la copia fija de Añil y adaptar sus integraciones de escritorio.

La propuesta es compilar mkxp-z como motor nativo Android y conservar la lógica Ruby del juego. Una interfaz Android consumirá el estado de Pokémon Essentials mediante un puente controlado. La compatibilidad del juego completo sigue pendiente de pruebas.

Añil será una base fija: el port retirará su actualizador original y la integración con Discord. Solo se actualizarán nuestra app, sus adaptadores y mejoras mediante [GitHub Releases](https://github.com/adrigm/indigo-recomp/releases), conservando el juego importado y las partidas. La [política de actualizaciones](docs/UPDATES.md) y [project.json](project.json) preparan esa ruta; el actualizador Android aún no está implementado.

**Las compilaciones y validaciones de PR se harán en este PC.** GitHub Actions está desactivado en la configuración del repositorio y no hay workflows: GitHub alojará código, PR y releases con APK compiladas localmente. Véase [compilación local](docs/LOCAL-BUILDS.md).

## Plan

1. Preparar una compilación ARM64 reproducible del runtime y registrar sus dependencias.
2. Arrancar la copia local del juego; verificar audio, controles, carga y guardado.
3. Probar ambas pantallas de la Thor, el tacto, el foco del mando y la suspensión.
4. Conectar un panel de equipo en vivo, primero de consulta.
5. Añadir mapa, bolsa y acciones validadas por el juego.
6. Llevar las decisiones del combate a la pantalla inferior.
7. Validar sesiones largas, guardados y actualizaciones; publicar una APK sin archivos del juego.

El [plan detallado](docs/PLAN.md) contiene entregables, dependencias y criterios de aceptación. Las siete fases tienen seguimiento en [GitHub Issues](https://github.com/adrigm/indigo-recomp/issues). La [arquitectura](docs/ARCHITECTURE.md) describe la separación entre motor y panel.

## Evidencia y pruebas

| Documento | Contenido |
| --- | --- |
| [Auditoría del juego](docs/game-audit.md) | Motor, fuentes disponibles, versiones y puntos de integración |
| [Entorno Android](docs/android-environment.md) | Herramientas, conexión y pantallas de la Thor |
| [Evaluación del runtime](docs/runtime-evaluation.md) | Commit candidato, build, JNI y riesgos |
| [Plan de pruebas](docs/TEST-PLAN.md) | Cómo se verificará cada entrega |
| [Protocolo del panel](docs/bridge-protocol.md) | Contrato propuesto entre Ruby y Android |
| [Actualizaciones propias](docs/UPDATES.md) | Versionado, firma, releases y conservación de datos |
| [Compilación local](docs/LOCAL-BUILDS.md) | Preparación del PC, validación de PR y publicación sin Actions |
| [Estado de M1](docs/M1-STATUS.md) | Preparación realizada, bloqueo de Windows y continuación |

## Referencias

- [mkxp-z-android-reworked](https://github.com/BookerRues9/mkxp-z-android-reworked): runtime candidato compilado y probado con contenido propio. La compatibilidad con Añil sigue pendiente. Commit fijado en [runtime.lock.json](runtime.lock.json).
- [PokeDaisy: pantallas y dispositivos](https://pokedaisy.com/docs/devices/): referencia de experiencia de uso, con juego y panel en pantallas distintas. La integración con Añil se diseñará sobre Essentials.

## Archivos del juego

Este repositorio contiene planificación, herramientas y, en fases posteriores, código propio del port. Cada usuario aportará su copia del juego. Los gráficos, música, datos, scripts originales y partidas quedan fuera del repositorio y de las APK públicas.

La carpeta privada local `Pokemon Anil v4.14/` está ignorada por Git. Las descargas de dependencias y los informes sin depurar deben ir en `.local/`. La importación desde Android todavía está por implementar.

## Herramientas iniciales

En PowerShell 7, desde la raíz del proyecto:

```powershell
pwsh -File tools/inspect-game.ps1 -GamePath './Pokemon Anil v4.14'
pwsh -File tools/checkout-runtime.ps1
pwsh -File tools/build-runtime.ps1 -Jobs 12
```

La primera orden inventaría la copia local sin ejecutar el juego ni mostrar sus scripts. La segunda prepara el checkout de auditoría. La tercera prepara Ubuntu en WSL2 y compila el runtime ARM64 en su sistema de archivos Linux, dejando APK, hashes e informes en `.local/artifacts/`. La instalación y el diagnóstico en el dispositivo son pasos separados; véase [compilación local](docs/LOCAL-BUILDS.md).

## Licencia

El material propio del proyecto se publica bajo [GPL-3.0](LICENSE). Esto no concede derechos sobre el juego o sus recursos. Las dependencias conservan sus licencias; su integración y los avisos correspondientes se documentarán al incorporarlas. Proyecto independiente, sin afiliación con los titulares de Pokémon ni con el autor de Añil.
