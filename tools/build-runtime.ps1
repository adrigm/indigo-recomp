# SPDX-License-Identifier: GPL-3.0-only
#requires -Version 7.0
[CmdletBinding()]
param(
    [ValidateRange(1, 24)][int]$Jobs = 12,
    [ValidatePattern('^[A-Za-z][A-Za-z0-9_-]{0,40}$')][string]$DistroName = 'IndigoBuild',
    [switch]$SkipBootstrap
)

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
& (Join-Path $PSScriptRoot 'setup-local-environment.ps1') -DistroName $DistroName -SkipBootstrap:$SkipBootstrap
if ($projectRoot -notmatch '^([A-Za-z]):\\') { throw 'Se requiere una ruta Windows local con letra de unidad.' }
$linuxProjectRoot = '/mnt/' + $Matches[1].ToLowerInvariant() + '/' + $projectRoot.Substring(3).Replace('\', '/')
& wsl.exe --distribution $DistroName --user root --exec /bin/bash ($linuxProjectRoot + '/tools/linux/build-runtime.sh') $linuxProjectRoot $Jobs
if ($LASTEXITCODE -ne 0) { throw 'Fallo la compilacion ARM64 local. Consulta .local/build-logs/.' }
Write-Output 'Build finalizado; consulta .local/artifacts/ y el informe generado. No implica compatibilidad de Anil.'
