# Release 0.3

Registro de pruebas de las betas de la 0.3. Las pruebas en la Thor de esta beta se hicieron desde el Mac del proyecto con una **compilación de diagnóstico** (`io.github.adrigm.indigo.diagnostic`, firmada con una clave local de prueba y con las bibliotecas nativas de la 0.2.0-beta.2, porque ningún cambio toca código nativo). La release también se compiló, firmó y empaquetó en el Mac, con el certificado nuevo de la 0.3 ([firma en el Mac](LOCAL-BUILDS.md#firma-en-el-mac)): las betas 0.2 se retiran y no se actualizan a esta. Ninguna prueba usó GitHub Actions ni la nube. Las capturas se quedan fuera del repositorio porque muestran el juego.

## 0.3.0-beta.1

La pantalla de abajo pasa a organizarse como PokeDaisy, el mapa de arriba usa todo el ancho y llegan mejoras de calidad de vida.

| Cambio | PR |
| --- | --- |
| Barra de estado dorada arriba y pestañas abajo (Inicio, Equipo, Dex, Mapa, Mochila, Más y Ajustes); Inicio con el equipo en tarjetas, el mapa, el entrenador y atajos; el menú de pausa en Más; Ajustes dentro del panel | [#24](https://github.com/adrigm/indigo-recomp/pull/24) |
| Combate con el estilo de PokeDaisy: vista INFO durante el texto y con Y, eficacia de los movimientos, Poké Balls del equipo, cambio de Pokémon en tarjetas | [#24](https://github.com/adrigm/indigo-recomp/pull/24) |
| R1 pasa el mando al panel y lo devuelve; L1 sigue siendo el turbo de Añil; L2/R2 hacen correr mientras se mantienen | [#24](https://github.com/adrigm/indigo-recomp/pull/24) |
| Mapa panorámico arriba (16:9 con más casillas, sin estirar), con su ajuste | [#24](https://github.com/adrigm/indigo-recomp/pull/24) |
| Daño estimado y KO en los movimientos, «MEJOR» al cambiar de Pokémon y botón para lanzar cualquier Poké Ball de la Bolsa en combates salvajes | [#25](https://github.com/adrigm/indigo-recomp/pull/25) |
| Pokémon salvajes de la zona en Mapa e Inicio, página Área y filtros en la Dex | [#25](https://github.com/adrigm/indigo-recomp/pull/25) |
| El botón ☰ ya no tapa el juego arriba mientras el panel está abajo | [#25](https://github.com/adrigm/indigo-recomp/pull/25) |

| Área | Qué se probó | Resultado |
| --- | --- | --- |
| Pruebas automáticas | `test-battle-panel.rb` (68), `test-menus.rb` (90), `test-pause-menu.rb` (66), `test-exploration-bridge.rb` (26), `test-widescreen.rb` (41) | Pasan en el Mac; se repiten con `verify-local.ps1` en el PC |
| Panel, gatillos y combate | Pestañas, Inicio, R1/L1/L2/R2, combates salvajes con INFO y cambio de Pokémon, toques y Ajustes | Correcto en la Thor; detalle en [F7-POKEDAISY.md](F7-POKEDAISY.md) |
| Mapa panorámico | Exteriores, interiores, textos, tiendas, combates, imágenes de evento, evolución, objeto clave y el ajuste en marcha | Correcto en la Thor; detalle en [F7-POKEDAISY.md](F7-POKEDAISY.md#mapa-panorámico) |
| Calidad de vida | Daño estimado, «MEJOR», lanzar y elegir Poké Ball, Pokémon de la zona con y sin el Mapa, Área y filtros de la Dex, botón ☰ | Correcto en la Thor; detalle en [F7-POKEDAISY.md](F7-POKEDAISY.md#calidad-de-vida) |
| Partidas | Todas las pruebas sobre una copia de la partida, sin guardar | Sin cambios en las partidas |
| Release firmada | Build de release en el Mac con las bibliotecas nativas de la 0.2.0-beta.2 (mismos locks, mismas huellas), firma con el certificado nuevo, empaquetado e instalación limpia en la Thor con la partida restaurada | En las notas de la release v0.3.0-beta.1, con sus hashes |
| Actualización desde la app | No aplica: el cambio de certificado obliga a instalar la 0.3 desde cero | Las siguientes versiones se actualizarán desde la 0.3 |
