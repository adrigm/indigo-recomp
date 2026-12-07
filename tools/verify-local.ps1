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
"Validación local $Abi completada. Las pruebas de dispositivo se registran por separado."
