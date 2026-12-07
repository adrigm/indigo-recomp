# Indigo Android

Port de **Pokémon Añil** a Android ARM64, pensado para la **AYN Thor**: el juego en la pantalla superior y un panel táctil nativo de equipo, combate, mapa y bolsa en la inferior.

**Estado a 7 de diciembre de 2026. Añil se ejecuta en la pantalla superior de la AYN Thor. El panel inferior reúne equipo, mapa y bolsa durante la exploración y se dedica a las decisiones del combate durante un encuentro. El lanzador permite intercambiar las pantallas o usar solo una.**

El [registro de M6](docs/M6-STATUS.md) documenta el combate en dos pantallas. El [registro de M5](docs/M5-STATUS.md) recoge la exploración y el [registro de M2](docs/M2-STATUS.md) detalla cómo preparar e importar tu copia.

La [beta ARM64](https://github.com/adrigm/indigo-recomp/releases/tag/v0.1.0-beta.1) se distribuye con su código fuente y sumas SHA-256. El [registro de M7](docs/M7-STATUS.md) recoge la prueba de actualización y recuperación en la Thor.

El runtime ARM64 compila mkxp-z como motor nativo Android y conserva la lógica Ruby del juego. Las funciones de exploración del panel usan los datos y las reglas de Añil. El botón **Mando** y **Select** cambian el control entre el juego y el panel, que admite cruceta, A, B y L/R.

Añil usa una base fija. La preparación de la copia local retira el actualizador original y la integración con Discord. En la beta, **Buscar actualizaciones** consulta [GitHub Releases](https://github.com/adrigm/indigo-recomp/releases) para actualizar la app y sus adaptadores. **Copias de partidas** exporta o recupera los guardados desde el menú lateral. [Actualizaciones y recuperación](docs/UPDATES.md).

**Las compilaciones y validaciones de PR se harán en este PC.** GitHub Actions está desactivado en la configuración del repositorio y no hay workflows: GitHub alojará código, PR y releases con APK compiladas localmente. Véase [compilación local](docs/LOCAL-BUILDS.md).

## Plan

1. Preparar una compilación ARM64 reproducible del runtime y registrar sus dependencias.
2. Arrancar la copia local del juego; verificar audio, controles, carga y guardado.
3. Probar ambas pantallas de la Thor, el tacto, el foco del mando y la suspensión.
4. Panel nativo de equipo en vivo y de consulta: implementado en M4.
5. Mapa, bolsa, control por mando y acciones de exploración validadas por el juego.
6. Decisiones de combate por tacto y mando en la pantalla inferior.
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
| [Estado de M2](docs/M2-STATUS.md) | Importación de la base fija, adaptador y pruebas de juego en la Thor |
| [Estado de M3](docs/M3-STATUS.md) | Panel de diagnóstico, asignación de pantallas y validación en la Thor |
| [Estado de M4](docs/M4-STATUS.md) | Equipo nativo en vivo, puente de consulta y pruebas en la Thor |
| [Estado de M5](docs/M5-STATUS.md) | Mapa, bolsa, mando y acciones de exploración |
| [Estado de M6](docs/M6-STATUS.md) | Combate en dos pantallas y validación en la Thor |

## Referencias

- Runtime mkxp-z-android-reworked compilado para ARM64 y probado con el diagnóstico propio y el inicio de Añil. [Repositorio del runtime](https://github.com/BookerRues9/mkxp-z-android-reworked) · [Commit fijado](runtime.lock.json).
- [PokeDaisy: pantallas y dispositivos](https://pokedaisy.com/docs/devices/): referencia de experiencia de uso, con juego y panel en pantallas distintas. La integración con Añil se diseñará sobre Essentials.

## Archivos del juego

Este repositorio contiene planificación, herramientas y código propio del port. Cada usuario aporta su copia del juego. Los gráficos, música, datos, scripts originales y partidas quedan fuera del repositorio y de las APK públicas.

La carpeta privada local `Pokemon Anil v4.14/` está ignorada por Git. Guarda los paquetes de importación, las dependencias descargadas y los informes sin depurar en `.local/`. Android permite importar la copia preparada con su selector de documentos.

## Herramientas iniciales

En PowerShell 7, desde la raíz del proyecto:

```powershell
pwsh -File tools/inspect-game.ps1 -GamePath './Pokemon Anil v4.14'
pwsh -File tools/checkout-runtime.ps1
pwsh -File tools/build-runtime.ps1 -Jobs 12
```

La primera orden inventaría la copia local sin ejecutar el juego ni mostrar sus scripts. La segunda prepara el checkout de auditoría. La tercera prepara Ubuntu en WSL2 y compila el runtime ARM64 en su sistema de archivos Linux, dejando APK, hashes e informes en `.local/artifacts/`. La instalación y el diagnóstico en el dispositivo son pasos separados; véase [compilación local](docs/LOCAL-BUILDS.md).

## Instalar la beta

1. Descarga la APK ARM64 de una [versión preliminar](https://github.com/adrigm/indigo-recomp/releases) e instálala con Android.
2. Prepara tu copia de Añil en el PC con `pwsh -File tools/prepare-anil.ps1 -GamePath './Pokemon Anil v4.14' -CreateZip`, ajustando la ruta a tu carpeta.
3. Copia el ZIP privado al dispositivo y toca **+ → Importar juego desde ZIP** en Indigo Android. Elige la copia en el lanzador para jugar.
4. Usa **Pantallas** en el menú lateral para elegir la asignación. Si vienes del diagnóstico, lleva tus guardados con **Copias de partidas**.

## Licencia

El material propio del proyecto se publica bajo [GPL-3.0](LICENSE). La licencia de cada dependencia y la procedencia de las fuentes distribuidas figuran en los [avisos de terceros](docs/THIRD-PARTY.md). Proyecto independiente, sin afiliación con los titulares de Pokémon ni con el autor de Añil.
