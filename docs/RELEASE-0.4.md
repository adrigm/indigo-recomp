# Release 0.4

Registro de pruebas de las betas de la 0.4. Las pruebas en la Thor se hicieron desde el Mac del proyecto con una **compilación de diagnóstico** (`io.github.adrigm.indigo.diagnostic`, firmada con una clave local de prueba y con las bibliotecas nativas de la 0.2.0-beta.2, porque ningún cambio toca código nativo). La release se compila, firma y empaqueta en el Mac con el certificado de la 0.3, así que la 0.3 se actualiza a esta desde la app. Ninguna prueba usó GitHub Actions ni la nube. Las capturas y los informes se quedan fuera del repositorio porque muestran el juego.

## 0.4.0-beta.1

Indigo acepta la traducción de fans al inglés, **Pokémon Indigo 4.0.2 EN-6**, y la app pasa a hablar español e inglés.

| Cambio | PR |
| --- | --- |
| El asistente reconoce las dos ediciones por los hashes de sus scripts (lock de bundles con esquema 2), copia los textos en inglés del juego y guarda las partidas de cada edición aparte (`indigo-anil` e `indigo-anil-en`) | [#27](https://github.com/adrigm/indigo-recomp/pull/27) |
| La app, el asistente, Ajustes, las copias de partidas, las actualizaciones, el panel de abajo y el menú lateral, en español e inglés; siguen el idioma que el jugador elige en el juego, o el de Ajustes › Idioma · Language | [#27](https://github.com/adrigm/indigo-recomp/pull/27) |
| Con la app en inglés, el panel usa las imágenes de interfaz en inglés que trae la edición inglesa (HP, Lv., tipos) | [#27](https://github.com/adrigm/indigo-recomp/pull/27) |

| Área | Qué se probó | Resultado |
| --- | --- | --- |
| Pruebas automáticas | Ruby: `test-menus.rb` (90), `test-pause-menu.rb` (80), `test-exploration-bridge.rb` (26), `test-battle-panel.rb` (73), `test-widescreen.rb` (41). JVM: `SaveRecoveryTest` (87), `AnilBundlesTest` (21), `AnilPreparationTest` (93), `GameFilesTest` (26), `LangTest` (22) | Pasan en el Mac |
| Bundles reales | `AnilBundlesTest --real` con los scripts de las dos ediciones | La salida de Java coincide con la del transformador de Ruby en las dos |
| Edición inglesa | Importar el ZIP real con «Volver a importar el juego»; registro de la copia; partidas de la española intactas; partida nueva hasta el mapa; una partida española copiada carga en la inglesa | Correcto en la Thor |
| Idioma | Todo en inglés: panel, imágenes, menú lateral, Ajustes y combate salvaje. Cambio en caliente del idioma del juego. Idioma fijado en Ajustes con el juego en el otro | Correcto en la Thor tras dos rondas de arreglos (cierre al arrancar con la app en inglés, imágenes, menú lateral, botones de diálogo) |
| Edición española | Copia española reimportada al final, «Partida 1» carga igual y todo sale en español | Sin cambios; la partida conserva su hash |
| Release firmada | Build de release en el Mac, firma con el certificado de la 0.3, empaquetado y actualización de la 0.3 en la Thor | En las notas de la release v0.4.0-beta.1, con sus hashes |
