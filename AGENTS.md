# Indigo Android: pautas del proyecto

- El objetivo es portar Pokémon Añil a Android ARM64 con juego arriba y panel nativo abajo en AYN Thor.
- Añil es una base fija: retirar del port su actualizador original y la integración Discord. Solo actualizar la app y mejoras propias mediante el canal de releases del proyecto, conservando el juego importado y las partidas. Ver docs/UPDATES.md y project.json.
- Las compilaciones y validaciones de PR se ejecutan en este PC. No crear ni activar GitHub Actions por defecto; no consumir minutos de Actions. Publicar en GitHub Releases los artefactos compilados localmente. Ver docs/LOCAL-BUILDS.md.
- Lee README.md y docs/PLAN.md antes de implementar. Distingue propuestas, código implementado y pruebas ejecutadas.
- La copia local del juego y `.local/` son entradas privadas. No añadas al repositorio recursos, scripts completos, binarios ni partidas del juego. Publica código propio y adaptadores; conserva las licencias y atribuciones de terceros que se integren.
- Fija las dependencias externas por commit. No trates la rama principal del runtime como una versión validada.
- Un solo motor y un solo estado de partida. Ejecuta las acciones del panel en el hilo del juego, con validación de fase y revisión del estado.
- Descubre los displays de Android; no fijes el identificador de la pantalla inferior. Verifica foco, tacto y ciclo de vida en el dispositivo.
- Usa copias para las partidas de prueba. Mantén fuera de commits y logs públicos números de serie, cuentas, rutas personales, firmas privadas y registros sin depurar.
- No declares una APK jugable ni compatibilidad completa sin una compilación y una prueba real documentadas.
