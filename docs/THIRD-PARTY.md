# Licencias y fuentes de la APK

Indigo Android se distribuye bajo GPL-3.0. El archivo `indigo-*-sources.tar.gz` de la misma release contiene el código del port en `indigo-recomp/`, el runtime modificado y sus dependencias en `mkxp-z-android-reworked/`, y las fuentes y avisos adicionales en `third-party/`. `build-provenance.json` identifica los commits y las huellas de los archivos usados en la compilación. Los derechos de cada componente se rigen por los avisos conservados en su fuente.

| Componente | Avisos dentro del archivo de fuentes |
| --- | --- |
| Port Android de BookerRues9, mkxp-z de Ella Starchild y mkxp de Jonas Kulla | `mkxp-z-android-reworked/LICENSE`, `app/jni/mkxp-z/COPYING` y los encabezados de los archivos. El port de Android usa GPL-3.0 y mkxp declara GPL-2.0 o posterior. |
| SDL2, SDL2_image, SDL2_ttf, SDL2_sound y PhysicsFS | `LICENSE.txt` de cada proyecto dentro de `app/jni/`. SDL2_image incorpora decodificadores con avisos en `src/`. |
| libogg, libvorbis y libtheora | Archivos `COPYING` de Xiph.org dentro de `app/jni/`. |
| FreeType, HarfBuzz y dlg | `SDL2_ttf/external/freetype/docs/FTL.TXT`, `external/harfbuzz/COPYING` y `external/freetype/subprojects/dlg/LICENSE`. Este software se basa en parte en el trabajo de The FreeType Team. |
| OpenAL Soft | `app/jni/openal/COPYING`, `LICENSE-pffft` y encabezados. Se enlaza como biblioteca compartida. |
| Pixman, uchardet y OpenSSL | `pixman/COPYING`, `uchardet/COPYING`, `openssl/LICENSE.txt` y avisos por archivo, dentro de `app/jni/`. |
| Ruby y libiconv | `app/jni/ruby/COPYING`, `app/jni/ruby/BSDL` y `third-party/libiconv-1.18/{COPYING,COPYING.LIB}`. La APK incluye además `socket.rb` e `ipaddr.rb` de la biblioteca estándar de Ruby en `assets/indigo-setup/`, que el asistente copia al juego preparado. |
| SDP de Intuit | MIT. Fuente fijada y comparada con los recursos de `com.intuit.sdp:sdp-android:1.1.0` en `third-party/`, con el aviso en `third-party/notices/intuit-sdp.txt`. |
| NetSurf libnsgif, LUrlParser y TheoraPlay | Encabezados y avisos en `app/jni/mkxp-z/src/display/libnsgif/`, `app/jni/mkxp-z/src/net/LUrlParser.cpp` y `app/jni/mkxp-z/src/theoraplay/LICENSE.txt`. |
| Liberation Sans 2.00.1 y SDL GameControllerDB | Fuentes de entrada del motor en `app/jni/mkxp-z/assets/`. Liberation Sans se conserva bajo SIL OFL 1.1, © Google Corporation y Red Hat, Inc. Los textos están en `third-party/notices/`. La carpeta de fuentes del motor conserva también WenQuanYi Micro Hei, una fuente alternativa que la build ARM64 distribuida no compila. |
| Android NDK | Avisos de las herramientas y bibliotecas en `third-party/notices/android-ndk-NOTICE*.txt`. |

Salvo donde se indique otra ruta, `app/jni/` es relativa a `mkxp-z-android-reworked/`. Las revisiones de SDL, Ruby y demás bibliotecas se consultan en `indigo-recomp/native-dependencies.lock.json`. Para reconstruir el port, toma el commit indicado en el informe y sigue sus [instrucciones de compilación](LOCAL-BUILDS.md). Puedes compilar una variante local, modificar las bibliotecas y firmar tu APK con una clave propia para instalarla con Android.

El juego, sus recursos, las partidas y las claves de firma del port quedan fuera de la distribución. Cada persona importa su propia copia preparada. Lee las [instrucciones de importación](M2-STATUS.md).
