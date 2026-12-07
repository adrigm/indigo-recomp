# Auditoría del juego local

Inspección de solo lectura realizada el 7 de diciembre de 2026 sobre la carpeta local `Pokemon Anil v4.14/`. No se ejecutó el juego ni sus DLL o actualizador. Este documento describe hechos observados y decisiones pendientes; no contiene código ni recursos del juego.

## Identificación comprobada

| Dato | Evidencia local |
| --- | --- |
| RPG Maker XP / RGSS1 | `Game.ini`: biblioteca `RGSS104E.dll`, scripts `Data\Scripts.rxdata`; mapas y tablas `.rxdata`. |
| Pokémon Essentials 21.1 | `Data/Scripts/001_Settings/002_Settings.rb`, constante `Essentials::VERSION`. |
| mkxp-z esperado | `Essentials::MKXPZ_VERSION = 2.4.2/d13f35c`; `Data/Scripts/003_Technical/002_MKXP_Compatibility.rb` lo identifica como compilación del 28 de octubre de 2025. No se consultó la versión ejecutando `Game.exe`. |
| Base LBDSKY 1.2.0 | `Data/Scripts/999_Main/999_Main.rb`. |
| Resolución lógica | 512 × 384 tanto en `mkxp.json` como en `Settings::SCREEN_WIDTH/SCREEN_HEIGHT`. |
| Versión discrepante | La carpeta se llama `v4.14`, la ventana anuncia `Pokémon Añil 4.0`, y tanto `Settings::GAME_VERSION` como `pu_config` declaran `4.1.1`. Hasta aclararlo, identificar esta distribución por huella del contenido y no inferir su versión a partir del nombre de carpeta. |

No se encontró `AGENTS.md` en la raíz del proyecto, sus ancestros inspeccionados ni dentro del juego.

## Inventario comprobado

La distribución contiene 26.571 archivos y 803.272.565 bytes (aproximadamente 766 MiB). Los tamaños no son una estimación del futuro APK: incluyen ejecutables Windows, librerías, duplicados y herramientas auxiliares.

| Carpeta | Archivos | Bytes |
| --- | ---: | ---: |
| `Audio` | 3.936 | 351.941.589 |
| `Graphics` | 17.824 | 296.024.290 |
| `Data` | 623 | 54.728.029 |
| `PBS` | 42 | 3.060.983 |
| `Plugins` | 387 | 4.646.111 |
| `Fonts` | 10 | 275.116 |
| `poke_updater` | 2.478 | 36.779.727 |
| `Ruby Library 3.3.0` | 1.246 | 15.110.647 |

Hay 219 mapas `MapNNN.rxdata`. Existen 356 fuentes Ruby en `Data/Scripts` y 328 en `Plugins`. Se conservan además `ScriptsBackup.rxdata` y versiones antiguas de animaciones. El repositorio público debe conservar esta distribución como entrada local ignorada; el código nuevo, los parches propios y las herramientas se pueden desarrollar sin incorporar los recursos originales.

## Qué scripts carga realmente la distribución

`Game.ini` selecciona `Data/Scripts.rxdata`. Una lectura limitada del formato Marshal, seguida de descompresión Zlib y comparación de contenido, confirmó lo siguiente sin evaluar Ruby:

- `Scripts.rxdata` tiene 450 entradas, de las que 356 contienen código. Las 356 fuentes en `Data/Scripts` coinciden byte a byte con contenido del archivo compilado.
- `ScriptsBackup.rxdata` tiene 428 entradas y constituye una instantánea diferente; no es el archivo seleccionado por `Game.ini`.
- `PluginScripts.rxdata` tiene 52 plugins y 320 scripts. Los 320 coinciden byte a byte con fuentes presentes en `Plugins`.
- Los ocho archivos Ruby adicionales están bajo `Plugins/[ANIL] Cambios Scripts y Plugins/001_Cambios Plugins/[AAI] Advanced AI System/`. No aparecen en el bundle de plugins actual. No activarlos ni mezclarlos automáticamente.

El arranque llama a `PluginManager.runPlugins` desde `999_Main.rb`. En `003_Technical/006_PluginManager.rb`, `needCompiling?` devuelve falso cuando `$DEBUG` es falso y `runPlugins` carga después `Data/PluginScripts.rxdata`. Por tanto, editar fuentes sueltas o añadir un plugin no basta para cambiar una ejecución normal: la preparación local debe producir bundles de forma explícita o inyectar una extensión propia en un punto de carga controlado. Primero hay que definir y verificar esa ruta; evitar depender de que el runtime active depuración.

## Puntos de integración para las dos pantallas

Estas ubicaciones son candidatas comprobadas por inspección estática. Que sus métodos puedan interceptarse con seguridad aún requiere pruebas en el runtime Android elegido.

| Función | Puntos existentes | Integración propuesta |
| --- | --- | --- |
| Equipo durante exploración | `$player.party`; `048_UI/006_UI_Party.rb`, `PokemonParty_Scene`, `PokemonPartyScreen`; extensiones de Following Pokémon y Summary Screen. | Publicar una instantánea de lectura del equipo; las acciones se ejecutan en el hilo del juego y con validación de escena. |
| Mapa y posición | `009_Game processing/003_Scene_Map.rb`, `Scene_Map#update`; `$game_map`, `$game_player`; `048_UI/010_UI_RegionMap.rb`, `PokemonRegionMap_Scene`; `071_Pokegear Themes/007_Pokegear_RegionMap.rb`. | Mostrar primero ubicación y mapa regional. Un minimapa local de colisiones o eventos necesita un diseño adicional; no es equivalente a reutilizar el mapa regional. |
| Comandos de combate | `031_Scene/004_Scene_ChooseCommands.rb`, `pbCommandMenu`, `pbCommandMenuEx`, `pbFightMenu`, `pbPartyScreen`. | Trasladar selección de acción, movimientos y objetivo al panel inferior conservando las reglas originales del combate. |
| Compatibilidad del combate | Plugins `Deluxe Battle Kit` 1.2.7 y `[DBK] Enhanced Battle UI` 2.0.8; en especial `Deluxe Battle Kit/[000] Essentials Patches/[003] Command Menu Refactor.rb` y `Enhanced Battle UI/[002] Selection Menu.rb`. | Interceptar el comportamiento efectivo después de cargar plugins; parchear solo los métodos base ignoraría las sobreescrituras. |
| Menús y resumen | `Modular UI Scenes` 2.0.8, `[MUI] Enhanced Pokemon UI`, `[SV] Summary Screen`, `DP Pause Menu`. | Añadir adaptadores incrementales y documentar el orden de carga; mantener una salida funcional en una pantalla. |

La primera interfaz inferior debería ser de lectura. Las acciones táctiles requieren mensajes con identificador de escena/turno, descarte de órdenes obsoletas, y una cola hacia Ruby. No se debe acceder a objetos Ruby desde el hilo de interfaz Android ni convertir un toque directamente en una escritura arbitraria del estado.

## Dependencias y riesgos concretos para Android

1. **Runtime y extensiones mkxp-z.** El juego usa `System`, `Graphics`, `HTTPLite` y otras extensiones de mkxp-z; no basta con un intérprete Ruby genérico ni con el binario RGSS de Windows. `002_MKXP_Compatibility.rb` también utiliza ajustes de ventana, escala y pantalla completa que deben adaptarse al ciclo de vida Android.
2. **Bibliotecas Windows.** La raíz contiene `Game.exe`, `RGSS104E.dll`, `x64-msvcrt-ruby310.dll`, DLL de GCC y Discord. No forman parte de un runtime Android ARM64. `Plugins/Discord RPC API/script.rb` llama mediante `MiniFFI` a `DiscordAPI_XP`. Por decisión del proyecto se retirará la integración Discord del port, incluida la carga de librería y sus callbacks; no se adaptará a Android.
3. **Actualizador de escritorio.** `pu_config` activa comprobación forzada de versión y apunta a `./poke_updater/poke_updater.exe`. `PokemonEssentialsGameUpdater/GameVersion.rb` consulta red, puede invocar `IO.popen` y cerrar el juego. Añil será una base fija: el port retirará este flujo completo y solo actualizará la app y nuestras mejoras mediante su canal propio. La copia de origen se conserva intacta.
4. **Ruby y librería estándar.** `DP Scripting Utilities/search_and_sort.rb` añade la carpeta `Ruby Library 3.3.0` al path. Esa distribución contiene componentes para Windows; no copiarla íntegra al APK. Confirmar qué módulos puros necesita el juego y qué extensiones deben compilarse para Android.
5. **Red opcional.** Cable Club requiere `socket` e `io/wait`, abre `TCPSocket`; otros scripts utilizan `HTTPLite`, descargas y enlaces externos mediante `System.launch`. Aislar estas funciones del primer arranque y validar permisos y comportamiento sin conexión antes de habilitarlas.
6. **Rutas, mayúsculas y codificación.** Hay rutas con espacios, corchetes, apóstrofos y caracteres acentuados. Deben verificarse búsqueda de archivos, normalización, fuentes, caché de rutas y diferencias de mayúsculas en Android. `mkxp.json` contiene comentarios y no puede tratarse como JSON estricto sin un lector adecuado.
7. **Archivos de configuración ajenos al runtime.** `settings.json` contiene ajustes que hacen referencia a Android/JoiPlay, tamaño forzado 640 × 480 y Ruby 1.8. Esto no demuestra compatibilidad del juego ni debe usarse como configuración autoritativa del port; la configuración propia del juego indica 512 × 384 y Essentials 21.1.

## Guardados

`007_Save data/002_SaveData.rb` utiliza `System.data_directory` y el formato Ruby Marshal `.rxdata`. El plugin `Multi Save` 1.4 conserva compatibilidad con `Game.rxdata`, emplea tres autosaves (`Auto 1` a `Auto 3`), ranuras manuales `Partida N` y copias `BackupNNN`.

El port debe apuntar `System.data_directory` a una ubicación escribible y privada de la aplicación antes de cargar las clases que fijan constantes de ruta. Importación y exportación deben copiar archivos, conservar los originales y probar el ciclo guardar/cerrar/reabrir. No se inspeccionaron partidas personales ni se comprobó aún compatibilidad binaria entre runtimes Ruby; esa comprobación exige partidas de prueba y pruebas de regresión.

## Validaciones pendientes que deciden la viabilidad

- Compilar un runtime ARM64 y demostrar arranque, título, carga/nueva partida, exploración y combate antes de desarrollar la interfaz completa.
- Verificar versiones y extensiones Ruby, audio, fuentes, carga de mapas, sprites animados y rendimiento en la Thor real.
- Capturar el modelo real de displays, orientación y entrada del dispositivo; no asumir que dos paneles implican un único framebuffer o que Android entrega sus toques al mismo contexto.
- Probar tres recorridos: dos pantallas, una sola pantalla y retirada/recreación de la superficie secundaria durante una partida.
- Medir memoria y tiempos de carga con los recursos reales; el inventario de archivos no demuestra rendimiento.
- Establecer hashes de entrada y transformaciones reproducibles antes de generar la copia de trabajo Android. Mantener intacta la distribución original.
