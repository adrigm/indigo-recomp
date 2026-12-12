# SPDX-License-Identifier: GPL-3.0-only
#requires -Version 7.0
[CmdletBinding()]
param(
    [switch]$BuildAndroid,
    [ValidateSet('arm64-v8a')][string]$Abi = 'arm64-v8a',
    [switch]$Release,
    [switch]$SkipBootstrap,
    [ValidateRange(1, 24)][int]$Jobs = 12,
    [ValidatePattern('^[A-Za-z][A-Za-z0-9_-]{0,40}$')][string]$DistroName = 'IndigoBuild'
)

$ErrorActionPreference = 'Stop'
if ($Release -and !$BuildAndroid) { throw 'Usa -BuildAndroid junto con -Release.' }
$projectRoot = Split-Path -Parent $PSScriptRoot

git -C $projectRoot diff --check HEAD
if ($LASTEXITCODE -ne 0) { throw 'Git detectó problemas de formato.' }
foreach ($script in Get-ChildItem -LiteralPath $PSScriptRoot -Filter '*.ps1' -File) {
    $tokens = $null
    $errors = $null
    $null = [System.Management.Automation.Language.Parser]::ParseFile($script.FullName, [ref]$tokens, [ref]$errors)
    if ($errors.Count) { throw "Sintaxis PowerShell inválida en $($script.Name)." }
}

if ($BuildAndroid) {
    $build = @{ Jobs = $Jobs; DistroName = $DistroName; SkipBootstrap = $SkipBootstrap }
    if ($Release) { $build.Release = $true }
    & (Join-Path $PSScriptRoot 'build-runtime.ps1') @build
}
if ($projectRoot -notmatch '^([A-Za-z]):\\') { throw 'Se requiere una ruta Windows local con letra de unidad.' }
$linuxProject = '/mnt/' + $Matches[1].ToLowerInvariant() + '/' + $projectRoot.Substring(3).Replace('\', '/')
$wslArgs = @('--distribution', $DistroName, '--user', 'root', '--exec')
& wsl.exe @wslArgs python3 "$linuxProject/tools/runtime-build.py" --source-root $linuxProject check-lock
if ($LASTEXITCODE -ne 0) { throw 'La comprobación de locks falló.' }
& wsl.exe @wslArgs /opt/indigo/host-ruby/bin/ruby "$linuxProject/tools/test-exploration-bridge.rb"
if ($LASTEXITCODE -ne 0) { throw 'La comprobación del puente Ruby falló.' }
& wsl.exe @wslArgs /opt/indigo/host-ruby/bin/ruby "$linuxProject/tools/test-pause-menu.rb"
if ($LASTEXITCODE -ne 0) { throw 'La comprobación del menú de pausa falló.' }
& wsl.exe @wslArgs /opt/indigo/host-ruby/bin/ruby "$linuxProject/tools/test-menus.rb"
if ($LASTEXITCODE -ne 0) { throw 'La comprobación del resumen falló.' }
& wsl.exe @wslArgs /opt/indigo/host-ruby/bin/ruby "$linuxProject/tools/test-battle-panel.rb"
if ($LASTEXITCODE -ne 0) { throw 'La comprobación del panel de combate falló.' }
& wsl.exe @wslArgs /opt/indigo/host-ruby/bin/ruby "$linuxProject/tools/test-widescreen.rb"
if ($LASTEXITCODE -ne 0) { throw 'La comprobación del mapa panorámico falló.' }
$tmp = (& wsl.exe @wslArgs mktemp -d /tmp/indigo-save-tests.XXXXXXXX).Trim()
if ($LASTEXITCODE -ne 0 -or $tmp -cnotmatch '^/tmp/indigo-save-tests\.[A-Za-z0-9]{8}$') {
    throw 'No se pudo crear el directorio temporal de las pruebas de partidas.'
}
try {
    $src = "$linuxProject/android/app"
    $pkg = 'io/github/adrigm/indigo/recovery'
    # The texts of the preparation and the saves come in Spanish and English.
    $lang = "$linuxProject/android/companion/java/io/github/adrigm/indigo/display/Lang.java"
    $jdk = '/usr/lib/jvm/java-21-openjdk-amd64/bin'
    & wsl.exe @wslArgs "$jdk/javac" -d "$tmp/classes" $lang "$src/java/$pkg/SaveArchive.java" "$src/java/$pkg/SaveStore.java" "$src/test/$pkg/SaveRecoveryTest.java"
    if ($LASTEXITCODE -ne 0) { throw 'Falló la compilación de las pruebas de partidas.' }
    & wsl.exe @wslArgs "$jdk/java" -cp "$tmp/classes" 'io.github.adrigm.indigo.recovery.SaveRecoveryTest' "$tmp/data"
    if ($LASTEXITCODE -ne 0) { throw 'Fallaron las pruebas de partidas.' }
    $setup = 'io/github/adrigm/indigo/setup'
    & wsl.exe @wslArgs /opt/indigo/host-ruby/bin/ruby "$linuxProject/tools/anil/test_fixtures.rb" "$tmp/fixtures"
    if ($LASTEXITCODE -ne 0) { throw 'No se pudieron generar los datos sintéticos de preparación.' }
    & wsl.exe @wslArgs "$jdk/javac" -d "$tmp/setup" $lang "$src/java/$setup/RubyMarshal.java" "$src/java/$setup/AnilBundles.java" "$src/java/$setup/AnilPreparation.java" "$src/java/$setup/ZipNames.java" "$src/test/$setup/AnilBundlesTest.java" "$src/test/$setup/AnilPreparationTest.java"
    if ($LASTEXITCODE -ne 0) { throw 'Falló la compilación de las pruebas de preparación.' }
    foreach ($test in @('AnilBundlesTest', 'AnilPreparationTest')) {
        & wsl.exe @wslArgs "$jdk/java" -cp "$tmp/setup" "io.github.adrigm.indigo.setup.$test" "$tmp/fixtures"
        if ($LASTEXITCODE -ne 0) { throw "Falló $test." }
    }
    $display = 'io/github/adrigm/indigo/display'
    $companion = "$linuxProject/android/companion"
    & wsl.exe @wslArgs "$jdk/javac" -d "$tmp/display" "$companion/java/$display/GameFiles.java" "$companion/test/$display/GameFilesTest.java"
    if ($LASTEXITCODE -ne 0) { throw 'Falló la compilación de las pruebas de recursos del panel.' }
    & wsl.exe @wslArgs "$jdk/java" -cp "$tmp/display" 'io.github.adrigm.indigo.display.GameFilesTest'
    if ($LASTEXITCODE -ne 0) { throw 'Fallaron las pruebas de recursos del panel.' }
    & wsl.exe @wslArgs "$jdk/javac" -d "$tmp/lang" $lang "$companion/test/$display/LangTest.java"
    if ($LASTEXITCODE -ne 0) { throw 'Falló la compilación de las pruebas de idioma.' }
    & wsl.exe @wslArgs "$jdk/java" -cp "$tmp/lang" 'io.github.adrigm.indigo.display.LangTest'
    if ($LASTEXITCODE -ne 0) { throw 'Fallaron las pruebas de idioma.' }
} finally {
    & wsl.exe @wslArgs rm -rf -- $tmp
}
"Validación local $Abi completada. Las pruebas de dispositivo se registran por separado."
