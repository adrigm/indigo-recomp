# SPDX-License-Identifier: GPL-3.0-only
#requires -Version 5.1
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$Apk,
    [Parameter(Mandatory)][string]$BuildReport,
    [Parameter(Mandatory)][ValidatePattern('^[a-f0-9]{40}$')][string]$SourceCommit,
    [Parameter(Mandatory)][ValidatePattern('^v[0-9A-Za-z][0-9A-Za-z._-]{0,62}$')][string]$ReleaseTag,
    [Parameter(Mandatory)][ValidateSet('stable', 'prerelease')][string]$Channel,
    [ValidatePattern('^[A-Za-z][A-Za-z0-9_-]{0,40}$')][string]$DistroName = 'IndigoBuild'
)

$ErrorActionPreference = 'Stop'

# Windows PowerShell turns a native tool's stderr into errors that 'Stop' would raise;
# each call is judged by its exit code instead.
function Invoke-Native([scriptblock]$Command) {
    $ErrorActionPreference = 'Continue'
    & $Command
}

function Convert-ToWslPath([string]$Path) {
    $resolved = (Resolve-Path -LiteralPath $Path).Path
    $linuxPath = Invoke-Native { & wsl.exe --distribution $DistroName --user root --exec wslpath -a -u $resolved }
    if ($LASTEXITCODE -ne 0 -or -not $linuxPath) {
        throw 'No se pudo resolver una ruta para el empaquetado.'
    }
    return $linuxPath.Trim()
}

$projectRoot = Convert-ToWslPath (Split-Path -Parent $PSScriptRoot)
$signedApk = Convert-ToWslPath $Apk
$report = Convert-ToWslPath $BuildReport
$arguments = @(
    "$projectRoot/tools/linux/package-release.py",
    '--project-root', $projectRoot,
    '--apk', $signedApk,
    '--build-report', $report,
    '--source-commit', $SourceCommit.ToLowerInvariant(),
    '--release-tag', $ReleaseTag,
    '--channel', $Channel.ToLowerInvariant()
)
Invoke-Native { & wsl.exe --distribution $DistroName --user root --exec python3 @arguments }
if ($LASTEXITCODE -ne 0) {
    throw 'La preparación de la release falló. No se publicó ningún archivo.'
}
