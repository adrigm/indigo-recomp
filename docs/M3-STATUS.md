# M3 — Dos pantallas en la AYN Thor

La APK ARM64 sitúa el juego de la copia importada en una pantalla y un panel táctil de diagnóstico propio en la otra. El panel registra pulsaciones y muestra los roles activos. El equipo real del juego se integra en M4.

## Uso

- En el menú del lanzador, abre **Pantallas**. **Automático** abre el juego en la pantalla principal y el panel en otra pantalla disponible.
- Para intercambiar los roles, elige la combinación con la pantalla que quieras usar para el juego. El cambio se aplica al siguiente arranque del motor.
- En **Una pantalla**, abre **Panel de diagnóstico** desde el menú del juego. **Volver al juego** cierra el panel integrado. El mismo acceso queda disponible si Android retira la pantalla del panel.

## Ventanas y entrada

La app consulta `DisplayManager` al arrancar y observa los cambios de pantalla mientras el juego está visible. Guarda los roles por nombre cuando cada pantalla se puede identificar de forma inequívoca. Android asigna los identificadores lógicos de cada sesión.

El panel intenta abrirse con `Presentation` en displays elegibles. Su ventana admite tacto y deja el foco de teclado y mando al juego. Si Android rechaza esa ventana o el display no admite presentaciones, el panel usa una Activity separada en `:game`. Cuando recibe eventos de un mando físico, los pasa una sola vez al SDL que ya está en ejecución. Al perder el foco libera la entrada que había reenviado. [Política de Activities en varios displays](https://source.android.com/docs/core/display/multi_display/activity-launch) · [Referencia de Presentation](https://developer.android.com/reference/android/app/Presentation).

La Activity y la ventana integrada usan la misma vista y el mismo contador durante la sesión. El juego conserva el ciclo de vida de SDL. El panel se cierra cuando el juego pasa a segundo plano y se vuelve a crear al regresar si la asignación sigue disponible.

## Validación local

| Comprobación | Resultado en la Thor |
| --- | --- |
| Juego arriba y panel abajo | Añil visible en la pantalla principal y panel interactivo con `Presentation` en la inferior |
| Intercambio de pantallas | Añil visible abajo y `CompanionActivity` arriba tras elegir los roles y abrir el juego |
| Tacto | Un toque de ADB incrementó el contador en uno en cada configuración. El juego siguió activo |
| Mando físico y tacto | El usuario confirmó que el contador sube y que la cruceta y B siguen actuando sobre el juego de arriba tras tocar abajo |
| Suspensión y retorno | Las dos configuraciones recuperaron el juego y el panel en el mismo proceso `:game` después de tres segundos de suspensión |
| Apagado solo de la pantalla inferior | El usuario apagó y volvió a encender la pantalla inferior con el botón AYN. El panel volvió y la partida siguió abierta |
| Recreación del panel | La Activity del panel se cerró y se volvió a abrir desde el menú del juego. Conservó el contador con el motor activo |
| Una pantalla | El lanzador abrió solo el juego. El panel integrado registró un toque y devolvió el control al juego al cerrarlo |

Con el juego y el panel abiertos, `tools/test-dual-screen.ps1` registra las Activities, el emplazamiento de las ventanas y el proceso del juego. Si indicas las coordenadas del botón de diagnóstico, el script comprueba que un toque de ADB incrementa el contador en uno. El parámetro `-SuspendResume` comprueba la pausa y el retorno en el mismo proceso. Los informes quedan en `.local/android-tests/`.

```powershell
pwsh -File tools/test-dual-screen.ps1 -ExpectedPanelMode presentation
pwsh -File tools/test-dual-screen.ps1 -ExpectedPanelMode presentation -TapX 610 -TapY 746 -SuspendResume
```

Las coordenadas del ejemplo corresponden al panel en la pantalla inferior de la Thor con la configuración de prueba. Verifica la posición del botón en tu dispositivo.

La APK se compiló en este PC para ARM64 y se instaló sobre M2. La partida de prueba conservó su hash. SHA-256 de la compilación `e89738a934da6b91ddc7ffefd48caf5655f9b49ab8d14b26861fa192382c696f`.
