# SPDX-License-Identifier: GPL-3.0-only
#requires -Version 7.0
[CmdletBinding(DefaultParameterSetName = 'Diagnostic')]
param(
    [ValidateRange(1, 24)][int]$Jobs = 12,
    [ValidatePattern('^[A-Za-z][A-Za-z0-9_-]{0,40}$')][string]$DistroName = 'IndigoBuild',
    [switch]$SkipBootstrap,
    [Parameter(ParameterSetName = 'Release', Mandatory)][switch]$Release,
    [Parameter(ParameterSetName = 'Baseline', Mandatory)][switch]$ReleaseBaseline
)

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
& (Join-Path $PSScriptRoot 'setup-local-environment.ps1') -DistroName $DistroName -SkipBootstrap:$SkipBootstrap
if ($projectRoot -notmatch '^([A-Za-z]):\\') { throw 'Se requiere una ruta Windows local con letra de unidad.' }
$linuxProjectRoot = '/mnt/' + $Matches[1].ToLowerInvariant() + '/' + $projectRoot.Substring(3).Replace('\', '/')
$variant = if ($Release) { 'release' } elseif ($ReleaseBaseline) { 'baseline' } else { 'debug' }
& wsl.exe --distribution $DistroName --user root --exec /bin/bash ($linuxProjectRoot + '/tools/linux/build-runtime.sh') $linuxProjectRoot $Jobs $variant
if ($LASTEXITCODE -ne 0) { throw 'Fallo la compilacion ARM64 local. Consulta .local/build-logs/.' }
Write-Output 'Build finalizado. El informe y la APK están en .local/artifacts/.'
