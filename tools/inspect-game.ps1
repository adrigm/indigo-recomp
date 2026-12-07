# SPDX-License-Identifier: GPL-3.0-only
# Inventario de solo lectura: no ejecuta ni imprime scripts del juego.
[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [string]$GamePath
)

$ErrorActionPreference = 'Stop'
$gameRoot = (Resolve-Path -LiteralPath $GamePath).Path
if (-not (Test-Path -LiteralPath $gameRoot -PathType Container)) {
    throw 'GamePath debe ser una carpeta.'
}

$files = @(Get-ChildItem -LiteralPath $gameRoot -File -Recurse)
$areas = foreach ($name in @('Audio', 'Graphics', 'Data', 'Plugins', 'PBS', 'Fonts')) {
    $folder = Join-Path $gameRoot $name
    $areaFiles = if (Test-Path -LiteralPath $folder -PathType Container) {
        @(Get-ChildItem -LiteralPath $folder -File -Recurse)
    } else { @() }
    [ordered]@{
        name = $name
        fileCount = $areaFiles.Count
        bytes = [long](($areaFiles | Measure-Object -Property Length -Sum).Sum)
    }
}

$markers = foreach ($relativePath in @('Game.ini', 'mkxp.json', 'Data/Scripts.rxdata', 'Data/PluginScripts.rxdata')) {
    $filePath = Join-Path $gameRoot $relativePath
    if (Test-Path -LiteralPath $filePath -PathType Leaf) {
        [ordered]@{
            path = $relativePath
            bytes = (Get-Item -LiteralPath $filePath).Length
            sha256 = (Get-FileHash -LiteralPath $filePath -Algorithm SHA256).Hash.ToLowerInvariant()
        }
    }
}

[ordered]@{
    schemaVersion = 1
    fileCount = $files.Count
    bytes = [long](($files | Measure-Object -Property Length -Sum).Sum)
    readableRubyFiles = @($files | Where-Object Extension -eq '.rb').Count
    windowsBinaries = @($files | Where-Object { $_.Extension -in @('.exe', '.dll') }).Count
    areas = @($areas)
    markers = @($markers)
} | ConvertTo-Json -Depth 5
