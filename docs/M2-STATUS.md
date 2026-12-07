# M2 — Añil en una pantalla de la Thor

El 7 de diciembre de 2026 se ejecutó en la AYN Thor la copia privada de Añil importada con el selector de Android. Se verificaron la partida nueva, la exploración de Pueblo Paleta, el primer combate contra Azul, el guardado y la recarga. También se cargó una copia de una partida de Windows.

## Runtime utilizado

| Dato | Resultado |
| --- | --- |
| Runtime base | Commit `88d16d3fbce67e74a0d219e2ab9e81588184b1a2` con los parches propios registrados por el build |
| Aplicación | `io.github.adrigm.indigo.diagnostic`, `versionCode` 1 |
| Variante | Diagnóstico Android ARM64, compilado localmente en WSL2 |
| APK | `indigo-diagnostic-0.1.0-dev-arm64-v8a-debug.apk` |
| Tamaño | 16 540 368 bytes |
| SHA-256 | `685a2e48601fd480e6bf6f73c0d798635c1a0bd91fd68a289dbb580bd7b0ed84` |

La APK contiene el runtime y el diagnóstico propio. El usuario aporta su distribución y la preparación genera una copia privada nueva. La compilación y las pruebas se hicieron en este PC y en la Thor.

## Preparación e integraciones de escritorio

[prepare-anil.ps1](../tools/prepare-anil.ps1) copia los recursos admitidos de `Audio`, `Graphics`, `Fonts` y `Data`, más el soundfont suministrado. Conserva los nombres y las mayúsculas; no reconstruye mapas, gráficos, audio ni reglas del juego. Excluye ejecutables, DLL, el actualizador, partidas y sus copias, fuentes de scripts sueltas y la biblioteca Ruby de Windows.

[prepare_bundles.rb](../tools/anil/prepare_bundles.rb) exige los hashes de entrada de [bundle-lock.json](../tools/anil/bundle-lock.json). Sobre la copia de trabajo retira los plugins del actualizador y Discord y sus llamadas de arranque. El resultado conserva 450 entradas base y 50 plugins con 318 scripts; mantiene el orden y el contenido de AAI. La distribución original no se modifica y los bundles resultantes permanecen en `.local/`.

El perfil propio [mkxp.json](../adapters/anil/mkxp.json) configura RGSS1, 512 × 384, proporción fija, caché de rutas, soundfont y preload Android. Se añaden los wrappers portables `socket.rb` e `ipaddr.rb` de la Ruby compilada para Android, junto al [adaptador propio](../adapters/anil/android.rb).

La copia final inventaría **22 036 archivos y 669 450 876 bytes**, más manifiesto y archivo de checksums. Los hashes permiten detectar cambios o una importación incompleta. Una copia `ResourcesOnly` no contiene bundles ni configuración de arranque y el instalador no la admite como juego lanzable.

## Pruebas confirmadas en Thor

| Área | Comprobación realizada | Alcance |
| --- | --- | --- |
| Importación normal | ZIP privado seleccionado e importado mediante SAF desde el launcher existente | La carpeta aparece y se puede seleccionar; sin incluir el juego en la APK |
| Importación ADB de desarrollo | Tar seekable, extracción y postflight completo aprobados en `files/games/indigo-m2-verified` | Destino nuevo verificado, sin sustituir el juego anterior |
| Arranque | Título, partida nueva e introducción | Comprobación de esta distribución y recorrido inicial |
| Exploración | Movimiento por las primeras zonas de Paleta y sus eventos | No cubre todos los mapas ni plugins |
| Audio | El usuario confirmó que se escuchaba durante la sesión | No valida todos los recursos, formatos o rutas de salida |
| Guardado Android | Tras guardar después del combate, la recarga confirmó el laboratorio y el Pokémon inicial | Comprobación de esa partida de prueba |
| Copia de Windows | Copia empaquetada y verificada, cargada en Thor con confirmación del usuario | No acredita compatibilidad con cualquier partida ni el recorrido inverso |
| Combate | Primer combate contra Azul completado; nivel 6 alcanzado | No cubre dobles, estados, todos los movimientos ni batallas posteriores |
| Actualización de prueba | `adb install -r` actualizó la APK con el arreglo de contraste | El juego importado siguió disponible y la copia de Windows conservó su hash |

La navegación automatizada mediante ADB es entrada sintética. En pruebas separadas, el usuario confirmó que **A físico** cargó la copia de Windows y **B físico** abrió el menú en exploración. La cruceta física tuvo una comprobación en M1. Esto no sustituye la cobertura completa del mando y sus estados de foco.

## Tiempo, ventana y contraste

El runtime seleccionado devuelve `System.uptime` en microsegundos. El preload convierte el valor a los segundos fraccionarios que espera Essentials, antes de que el juego capture el método. La partida nueva de prueba mostró dos minutos al guardar en la habitación, tras un recorrido de unos minutos.

El adaptador evita que los ajustes de escala de escritorio reduzcan la superficie Android y mantiene su presentación inmersiva. Al cerrar el teclado tras escribir el nombre, SDL devuelve el foco a su superficie y Android dibujaba un resaltado que aclaraba toda la imagen. Se desactivó ese resaltado solo en la vista SDL. Al repetir la introducción desde un proceso nuevo en la Thor, el teclado aceptó el nombre y los márgenes siguieron negros después del cierre. [Implementación de foco en Android](https://github.com/aosp-mirror/platform_frameworks_base/blob/android13-release/core/java/android/view/View.java#L24267).

## Partidas y herramientas de copia

El preload crea y redirige `System.data_directory` a `files/saves/indigo-anil` antes de cargar las clases que fijan rutas de guardado. Las partidas quedan separadas del directorio importado del juego. El selector Archivos de Android puede acceder a los archivos ofrecidos por el proveedor de documentos de la aplicación; **Export game** del launcher no incluye automáticamente ese directorio de partidas.

[anil-saves.ps1](../tools/anil-saves.ps1) inspecciona nombres, cabecera Marshal 4.8 y hashes, y permite empaquetar, verificar y extraer copias a destinos nuevos sin evaluar Ruby. `Pack`, `Verify` y `Extract` se probaron con una copia real de Windows; el usuario confirmó después su carga en Thor. Son comprobaciones distintas: verificar el ZIP o su cabecera no demuestra por sí solo que el juego pueda cargarlo. No se ha comprobado el recorrido inverso Android → Windows.

## Repetir la preparación e importación

Desde la raíz del repositorio, con PowerShell 7 y un nombre de salida nuevo:

```powershell
$copyName = 'anil-m2-' + [DateTime]::UtcNow.ToString('yyyyMMddTHHmmssZ')
pwsh -File tools/prepare-anil.ps1 -GamePath './Pokemon Anil v4.14' -OutputName $copyName -CreateZip
```

La carpeta y el ZIP quedan en `.local/`. Para el flujo SAF, copia el ZIP al dispositivo y elige **Importar juego desde ZIP** en el lanzador. Mantén ese ZIP privado.

Como alternativa de desarrollo, [install-anil.ps1](../tools/install-anil.ps1) comprueba manifiesto, hashes y espacio libre para un tar temporal y su extracción. Sube el archivo a una ruta reservada y lo extrae con `run-as`. Promueve la carpeta después de verificarla y comprueba el destino con una segunda llamada ADB. Una prueba adicional confirmó que el instalador rechaza un destino existente.

```powershell
pwsh -File tools/install-anil.ps1 -PreparedPath (Join-Path '.local' $copyName) -ValidateOnly
pwsh -File tools/install-anil.ps1 -PreparedPath (Join-Path '.local' $copyName) -GameDirectoryName $copyName
```

Para transportar una copia de partidas, usa rutas de destino nuevas.

```powershell
pwsh -File tools/anil-saves.ps1 -Mode Inspect -SourcePath '.local/anil-save-copy'
pwsh -File tools/anil-saves.ps1 -Mode Pack -SourcePath '.local/anil-save-copy' -DestinationPath '.local/anil-save-backup.zip'
pwsh -File tools/anil-saves.ps1 -Mode Verify -SourcePath '.local/anil-save-backup.zip'
pwsh -File tools/anil-saves.ps1 -Mode Extract -SourcePath '.local/anil-save-backup.zip' -DestinationPath '.local/anil-save-restored'
```

Estos comandos no importan automáticamente una partida a Android. Las pruebas deben usar copias, conservando siempre el original.

## Evidencia y trabajo pendiente

Los informes de build, preparación e importación, capturas y logcat filtrados están en `.local/`, fuera de Git. Este registro omite números de serie, identificadores de procesos, rutas personales y contenido de las partidas. Los informes automáticos de compilación o importación no acreditan jugabilidad; las comprobaciones del recorrido se registran por separado.

Queda pendiente probar sesiones largas, más zonas y combates, autosaves y la reapertura en Windows de partidas escritas por Android. El runtime de diagnóstico carece de FluidSynth, por lo que queda pendiente la reproducción MIDI. El panel de doble pantalla y su foco pertenecen a M3.
