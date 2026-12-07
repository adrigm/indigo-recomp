# SPDX-License-Identifier: GPL-3.0-only
#requires -Version 7.0
<#
.SYNOPSIS
Recoge evidencia privada de displays, Activities y diagnosticos IndigoDisplays.
.DESCRIPTION
No instala ni inicia aplicaciones ni cambia los roles de pantalla. Descubre los
IDs mediante Android; el tap opcional usa el display anunciado por panel-state.
Exige un panel-touch nuevo y un incremento exacto de uno. SuspendResume apaga y
despierta la pantalla sin intentar desbloquearla. No se limpia logcat.
.EXAMPLE
pwsh -File tools/test-dual-screen.ps1
.EXAMPLE
pwsh -File tools/test-dual-screen.ps1 -TapX 120 -TapY 160 -SuspendResume
Las coordenadas deben corresponder a una zona de prueba observada del panel.
#>
[CmdletBinding(SupportsShouldProcess = $true)]
param(
    [ValidatePattern('^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+$')]
    [string]$ApplicationId = 'io.github.adrigm.indigo.diagnostic',
    [ValidatePattern('^[A-Za-z_][A-Za-z0-9_.$]*(\.[A-Za-z_][A-Za-z0-9_.$]*)+$')]
    [string]$GameActivity = 'com.hatkid.mkxpz.MainActivity',
    [ValidatePattern('^[A-Za-z_][A-Za-z0-9_.$]*(\.[A-Za-z_][A-Za-z0-9_.$]*)+$')]
    [string]$PanelActivity = 'io.github.adrigm.indigo.display.CompanionActivity',
    [ValidatePattern('^[A-Za-z_][A-Za-z0-9_.$]*(\.[A-Za-z_][A-Za-z0-9_.$]*)+$')]
    [string]$LauncherActivity = 'com.hatkid.mkxpz.launcher.LauncherActivity',
    [ValidateSet('auto','activity','presentation','embedded','closed')]
    [string]$ExpectedPanelMode = 'auto',
    [Nullable[int]]$TapX,
    [Nullable[int]]$TapY,
    [switch]$SuspendResume,
    [ValidateRange(1,15)][int]$SuspendSeconds = 3,
    [ValidateRange(1,30)][int]$PollTimeoutSeconds = 10,
    [string]$AdbPath
)

$ErrorActionPreference = 'Stop'
if (($null -eq $TapX) -ne ($null -eq $TapY)) { throw 'TapX y TapY deben indicarse juntos.' }
$tapRequested = $null -ne $TapX
if ($tapRequested -and ($TapX -lt 0 -or $TapY -lt 0)) { throw 'Las coordenadas no pueden ser negativas.' }
if ($tapRequested -and $ExpectedPanelMode -eq 'closed') { throw 'No se puede tocar un panel esperado cerrado.' }
$projectRoot = Split-Path -Parent $PSScriptRoot
$runName = 'dual-screen-' + [DateTime]::UtcNow.ToString('yyyyMMddTHHmmssZ') + '-' + [Guid]::NewGuid().ToString('N').Substring(0,8)
$relativeRun = '.local/android-tests/' + $runName
$runDirectory = Join-Path $projectRoot $relativeRun
if (-not $AdbPath) {
    $sdkRoots = @($env:ANDROID_SDK_ROOT,$env:ANDROID_HOME)
    if ($env:LOCALAPPDATA) { $sdkRoots += Join-Path $env:LOCALAPPDATA 'Android/Sdk' }
    foreach ($sdkRoot in $sdkRoots) {
        if ($sdkRoot -and (Test-Path -LiteralPath (Join-Path $sdkRoot 'platform-tools/adb.exe') -PathType Leaf)) {
            $AdbPath = Join-Path $sdkRoot 'platform-tools/adb.exe'; break
        }
    }
    if (-not $AdbPath) { $AdbPath = (Get-Command adb -ErrorAction SilentlyContinue).Source }
}
if (-not $AdbPath) { throw 'No se encuentra ADB; indica AdbPath.' }
$AdbPath = (Resolve-Path -LiteralPath $AdbPath).Path
[IO.Directory]::CreateDirectory($runDirectory) | Out-Null
$checks = [Collections.Generic.List[object]]::new()

function Invoke-DualAdb([string[]]$Arguments, [string]$LogName, [switch]$AllowFailure) {
    $lines = @(& $AdbPath @Arguments 2>&1 | ForEach-Object { "$_" })
    $exitCode = $LASTEXITCODE
    if ($LogName) { $lines | Set-Content -LiteralPath (Join-Path $runDirectory $LogName) -Encoding utf8 }
    if ($exitCode -ne 0 -and -not $AllowFailure) { throw "ADB rechazo un paso; consulta $relativeRun/$LogName." }
    [pscustomobject]@{ExitCode=$exitCode;Text=($lines -join "`n");Lines=$lines}
}
function Add-DualCheck([string]$Name, [string]$Status, [object]$Detail) {
    $checks.Add([ordered]@{name=$Name;status=$Status;detail=$Detail})
}
function ConvertFrom-DualDisplays([string]$Text) {
    foreach ($line in ($Text -split "`n")) {
        if ($line -match '^\s*Display id (?<id>\d+):.*?DisplayInfo\{"(?<name>[^"]+)"') {
            $displayId = [int]$Matches['id']; $displayName = $Matches['name']
            $width = $null; $height = $null
            if ($line -match '\breal (?<w>\d+) x (?<h>\d+)') { $width=[int]$Matches['w']; $height=[int]$Matches['h'] }
            [pscustomobject]@{id=$displayId;name=$displayName;width=$width;height=$height;presentation=($line -match 'FLAG_PRESENTATION')}
        }
    }
}
function ConvertFrom-DualLog([string]$Text) {
    foreach ($line in ($Text -split "`n")) {
        if ($line -notmatch '^\s*(?<time>\d+(?:\.\d+)?)\s+\d+\s+\d+\s+[VDIWEF]\s+IndigoDisplays\s*:\s*(?<message>.+)$') { continue }
        $timestamp = [double]::Parse($Matches['time'],[Globalization.CultureInfo]::InvariantCulture)
        $message = $Matches['message']
        if ($message -match '^panel-state mode=(?<mode>activity|presentation|embedded) display=(?<display>\d+)\s*$') {
            [pscustomobject]@{kind='panel-state';time=$timestamp;display=[int]$Matches['display'];mode=$Matches['mode']}
        } elseif ($message -match '^panel-state mode=available-in-game(?: display=(?<display>-?\d+))?\s*$') {
            $availableDisplay = if ($Matches['display']) { [int]$Matches['display'] } else { $null }
            [pscustomobject]@{kind='panel-state';time=$timestamp;display=$availableDisplay;mode='available-in-game'}
        } elseif ($message -match '^panel-touch display=(?<display>\d+) count=(?<count>\d+)\s*$') {
            [pscustomobject]@{kind='panel-touch';time=$timestamp;display=[int]$Matches['display'];count=[long]$Matches['count']}
        } elseif ($message -match '^game-state resumed=(?<resumed>true|false) display=(?<display>\d+)\s*$') {
            [pscustomobject]@{kind='game-state';time=$timestamp;display=[int]$Matches['display'];resumed=($Matches['resumed'] -ceq 'true')}
        }
    }
}
function ConvertFrom-DualActivities([string]$Text, [string]$Package) {
    $displayId = $null
    $seen = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    $componentPattern = [regex]::Escape($Package) + '/(?<class>[A-Za-z0-9_.$]+)'
    foreach ($line in ($Text -split "`n")) {
        if ($line -match '^\s*Display #(?<display>\d+)\b') { $displayId=[int]$Matches['display'] }
        # Hist entries are concrete Activities; resumed/focused references may
        # repeat them outside their display block and are not counted again.
        if ($line -notmatch '^\s*\* Hist\s+#\d+:\s+ActivityRecord\{(?<record>[A-Za-z0-9]+)\s') { continue }
        $record = $Matches['record']
        if ($line -notmatch $componentPattern) { continue }
        $className = $Matches['class']
        if ($className.StartsWith('.')) { $className=$Package+$className }
        if ($seen.Add($record)) { [pscustomobject]@{activity=$className;display=$displayId} }
    }
}
function Get-DualProcess([string]$Phase) {
    $result = Invoke-DualAdb -Arguments @('shell','pidof',"${ApplicationId}:game") -LogName "$Phase-process.txt" -AllowFailure
    $ids = @($result.Text.Trim() -split '\s+' | Where-Object { $_ -match '^\d+$' } | ForEach-Object { [int]$_ } | Select-Object -Unique)
    [pscustomobject]@{ids=$ids;count=$ids.Count;exitCode=$result.ExitCode}
}
function Get-DualEvents([int]$AndroidProcessId, [string]$LogName) {
    $result = Invoke-DualAdb -Arguments @('logcat','-d','-v','epoch',"--pid=$AndroidProcessId",'-s','IndigoDisplays:V','*:S') -LogName $LogName
    @(ConvertFrom-DualLog $result.Text)
}
function Get-DualSnapshot([string]$Phase, [int]$AndroidProcessId) {
    $displayResult = Invoke-DualAdb -Arguments @('shell','cmd','display','get-displays') -LogName "$Phase-displays.txt"
    $activityResult = Invoke-DualAdb -Arguments @('shell','dumpsys','activity','activities',$ApplicationId)
    # Save only our component references and display headers, not unrelated apps.
    $filteredActivityLines = @($activityResult.Lines | Where-Object { $_ -match '^\s*Display #\d+\b' -or $_.Contains($ApplicationId + '/') })
    $filteredActivityLines | Set-Content -LiteralPath (Join-Path $runDirectory "$Phase-activities.txt") -Encoding utf8
    [pscustomobject]@{
        displays=@(ConvertFrom-DualDisplays $displayResult.Text)
        activities=@(ConvertFrom-DualActivities $activityResult.Text $ApplicationId)
        process=(Get-DualProcess $Phase)
        events=@(Get-DualEvents $AndroidProcessId "$Phase-IndigoDisplays.log")
    }
}
function Get-DualLast([object[]]$Events, [string]$Kind) {
    @($Events | Where-Object kind -CEQ $Kind | Sort-Object time | Select-Object -Last 1)[0]
}

$before = $null; $after = $null; $operationError = $null
$touchEvidence = $null; $suspendEvidence = $null
try {
    $connection = Invoke-DualAdb -Arguments @('get-state') -LogName 'connection.txt'
    if ($connection.Text.Trim() -cne 'device') { throw 'Se necesita exactamente un dispositivo autorizado.' }
    $initialProcess = Get-DualProcess 'initial'
    if ($initialProcess.count -ne 1 -or $initialProcess.exitCode -ne 0) { throw 'Se requiere exactamente un proceso :game activo.' }
    $androidProcessId = $initialProcess.ids[0]
    $before = Get-DualSnapshot 'before' $androidProcessId
    if ($before.process.count -ne 1 -or $before.process.ids[0] -ne $androidProcessId) { throw 'El proceso :game cambio durante la captura inicial.' }
    Add-DualCheck 'single-game-process-before' 'passed' @{count=$before.process.count}
    $gameState = Get-DualLast $before.events 'game-state'
    $panelState = Get-DualLast $before.events 'panel-state'
    if (-not $gameState) { throw 'No hay game-state de IndigoDisplays para el proceso actual.' }
    Add-DualCheck 'game-reported-resumed-before' $(if($gameState.resumed){'passed'}else{'failed'}) @{state=$gameState}
    $gamePlacements = @($before.activities | Where-Object activity -CEQ $GameActivity)
    $gamePlacementOk = $gamePlacements.Count -eq 1 -and $null -ne $gamePlacements[0].display -and $gamePlacements[0].display -eq $gameState.display
    Add-DualCheck 'game-activity-placement' $(if($gamePlacementOk){'passed'}else{'failed'}) @{logDisplay=$gameState.display;placements=$gamePlacements}
    $observedPanelMode = if ($panelState) { if ($panelState.mode -ceq 'available-in-game') {'closed'} else {$panelState.mode} } else {'unknown'}
    $mode = if ($ExpectedPanelMode -eq 'auto') { $observedPanelMode } else { $ExpectedPanelMode }
    if ($ExpectedPanelMode -ne 'auto') {
        Add-DualCheck 'expected-panel-mode' $(if($observedPanelMode -ceq $ExpectedPanelMode){'passed'}else{'failed'}) @{expected=$ExpectedPanelMode;observed=$panelState.mode;effective=$observedPanelMode}
    }
    if ($tapRequested -and $mode -eq 'closed') { throw 'El panel esta disponible desde el juego pero cerrado; no se inyecta el tap.' }
    $panelPlacements = @($before.activities | Where-Object activity -CEQ $PanelActivity)
    if ($mode -eq 'activity') {
        $panelPlacementOk = $panelState -and $panelPlacements.Count -eq 1 -and $null -ne $panelPlacements[0].display -and $panelPlacements[0].display -eq $panelState.display
        Add-DualCheck 'panel-activity-placement' $(if($panelPlacementOk){'passed'}else{'failed'}) @{logDisplay=$panelState.display;placements=$panelPlacements}
    } elseif ($mode -eq 'closed') {
        Add-DualCheck 'companion-activity-absent' $(if($panelPlacements.Count -eq 0){'passed'}else{'failed'}) @{placements=$panelPlacements;scope='Does not independently prove absence of a Presentation window.'}
    } else {
        Add-DualCheck 'panel-activity-placement' 'skipped' @{mode=$mode;reason='Presentation or embedded panel does not require CompanionActivity.'}
    }
    if ($panelState -and $mode -ne 'closed') {
        $rolePlacementOk = if ($mode -eq 'embedded') { $panelState.display -eq $gameState.display } else { $panelState.display -ne $gameState.display }
        $knownDisplays = @($before.displays | ForEach-Object id)
        $rolePlacementOk = $rolePlacementOk -and $panelState.display -in $knownDisplays -and $gameState.display -in $knownDisplays
        Add-DualCheck 'display-roles' $(if($rolePlacementOk){'passed'}else{'failed'}) @{mode=$mode;game=$gameState.display;panel=$panelState.display}
    } elseif ($mode -ne 'closed') { Add-DualCheck 'display-roles' 'failed' 'No hay panel-state observable.' }
    if (($tapRequested -or $SuspendResume) -and @($checks | Where-Object { $_['status'] -ceq 'failed' }).Count) {
        throw 'Las comprobaciones iniciales no pasaron; no se inyecta entrada ni se suspende el dispositivo.'
    }
    if ($tapRequested) {
        if (-not $panelState) { throw 'No hay display de panel observado; no se inyecta el tap.' }
        if ($mode -eq 'activity' -and -not $panelPlacementOk) { throw 'No se confirmo la Activity del panel; no se inyecta el tap.' }
        $panelDisplay = @($before.displays | Where-Object id -EQ $panelState.display)
        if ($panelDisplay.Count -ne 1 -or $null -eq $panelDisplay[0].width -or $TapX -ge $panelDisplay[0].width -or $TapY -ge $panelDisplay[0].height) { throw 'Las coordenadas no caben en el display descubierto.' }
        $priorTouch = @($before.events | Where-Object { $_.kind -ceq 'panel-touch' -and $_.display -eq $panelState.display } | Sort-Object time | Select-Object -Last 1)[0]
        $priorCount = if ($priorTouch) { [long]$priorTouch.count } else { [long]0 }
        $cutoff = [double](@($before.events | Measure-Object time -Maximum)[0].Maximum)
        if ($PSCmdlet.ShouldProcess("panel display=$($panelState.display)","Tap sintetico en $TapX,$TapY")) {
            $null = Invoke-DualAdb -Arguments @('shell','input','-d',"$($panelState.display)",'tap',"$TapX","$TapY") -LogName 'tap-command.txt'
            $timer = [Diagnostics.Stopwatch]::StartNew(); $newTouch = $null; $touchEvents = @()
            do {
                Start-Sleep -Milliseconds 250
                $touchEvents = @(Get-DualEvents $androidProcessId 'after-tap-IndigoDisplays.log')
                $newTouch = @($touchEvents | Where-Object { $_.kind -ceq 'panel-touch' -and $_.display -eq $panelState.display -and $_.time -gt $cutoff } | Sort-Object time | Select-Object -Last 1)[0]
            } while (-not $newTouch -and $timer.Elapsed.TotalSeconds -lt $PollTimeoutSeconds)
            $delta = if ($newTouch) { [long]$newTouch.count - $priorCount } else { $null }
            $touchEvidence = @{display=$panelState.display;x=$TapX;y=$TapY;beforeCount=$priorCount;afterCount=$newTouch.count;delta=$delta;newTimestamp=$newTouch.time;source='adb-synthetic'}
            Add-DualCheck 'panel-touch-exactly-once' $(if($newTouch -and $delta -eq 1){'passed'}else{'failed'}) $touchEvidence
            $gameAfterTouch = Get-DualLast $touchEvents 'game-state'
            $stopsDuringTouch = @($touchEvents | Where-Object { $_.kind -ceq 'game-state' -and -not $_.resumed -and $_.time -gt $cutoff })
            $gameStayedResumed = $gameAfterTouch -and $gameAfterTouch.resumed -and $stopsDuringTouch.Count -eq 0
            Add-DualCheck 'game-not-stopped-by-panel-touch' $(if($gameStayedResumed){'passed'}else{'failed'}) @{state=$gameAfterTouch;observedStops=$stopsDuringTouch.Count;scope='Lifecycle signal, not a Ruby frame heartbeat.'}
        } else { Add-DualCheck 'panel-touch-exactly-once' 'skipped' 'WhatIf or declined ShouldProcess.' }
    }
    if ($SuspendResume) {
        $suspendBaseline = @(Get-DualEvents $androidProcessId 'before-suspend-IndigoDisplays.log')
        $suspendCutoff = [double](@($suspendBaseline | Measure-Object time -Maximum)[0].Maximum)
        if ($PSCmdlet.ShouldProcess($ApplicationId,'Apagar pantalla, esperar y despertar sin desbloquear')) {
            $null = Invoke-DualAdb -Arguments @('shell','input','keyevent','KEYCODE_SLEEP') -LogName 'sleep-command.txt'
            Start-Sleep -Seconds $SuspendSeconds
            $null = Invoke-DualAdb -Arguments @('shell','input','keyevent','KEYCODE_WAKEUP') -LogName 'wake-command.txt'
            $timer = [Diagnostics.Stopwatch]::StartNew(); $pauseState = $null; $resumeState = $null
            do {
                Start-Sleep -Milliseconds 250
                $resumeEvents = @(Get-DualEvents $androidProcessId 'after-resume-IndigoDisplays.log')
                $pauseState = @($resumeEvents | Where-Object { $_.kind -ceq 'game-state' -and -not $_.resumed -and $_.time -gt $suspendCutoff } | Sort-Object time | Select-Object -Last 1)[0]
                $resumeState = @($resumeEvents | Where-Object { $_.kind -ceq 'game-state' -and $_.resumed -and $pauseState -and $_.time -gt $pauseState.time } | Sort-Object time | Select-Object -Last 1)[0]
            } while (-not $resumeState -and $timer.Elapsed.TotalSeconds -lt $PollTimeoutSeconds)
            $suspendEvidence = @{pause=$pauseState;resume=$resumeState;sleepSeconds=$SuspendSeconds;unlockAttempted=$false}
            Add-DualCheck 'suspend-resume-lifecycle' $(if($pauseState -and $resumeState){'passed'}else{'failed'}) $suspendEvidence
        } else { Add-DualCheck 'suspend-resume-lifecycle' 'skipped' 'WhatIf or declined ShouldProcess.' }
    }
    $after = Get-DualSnapshot 'after' $androidProcessId
    $sameSingleProcess = $after.process.count -eq 1 -and $after.process.ids[0] -eq $androidProcessId
    Add-DualCheck 'same-single-game-process-after' $(if($sameSingleProcess){'passed'}else{'failed'}) @{count=$after.process.count;sameAsBefore=$sameSingleProcess}
    $finalGameState = Get-DualLast $after.events 'game-state'
    $finalGamePlacements = @($after.activities | Where-Object activity -CEQ $GameActivity)
    $finalPlacementOk = $finalGameState -and $finalGamePlacements.Count -eq 1 -and $null -ne $finalGamePlacements[0].display -and $finalGamePlacements[0].display -eq $finalGameState.display
    Add-DualCheck 'game-placement-after' $(if($finalPlacementOk){'passed'}else{'failed'}) @{logState=$finalGameState;placements=$finalGamePlacements}
} catch {
    $operationError = $_
    Add-DualCheck 'test-execution' 'failed' $_.Exception.Message
}
$failed = @($checks | Where-Object { $_['status'] -ceq 'failed' }).Count -gt 0
$requestedIncomplete = ($tapRequested -and @($checks | Where-Object { $_['name'] -ceq 'panel-touch-exactly-once' -and $_['status'] -ceq 'passed' }).Count -ne 1) -or
    ($SuspendResume -and @($checks | Where-Object { $_['name'] -ceq 'suspend-resume-lifecycle' -and $_['status'] -ceq 'passed' }).Count -ne 1)
$report = [ordered]@{
    schema='indigo.dual-screen-test.v1';recordedUtc=[DateTime]::UtcNow.ToString('o');applicationId=$ApplicationId
    status=$(if($failed){'failed'}elseif($requestedIncomplete){'incomplete'}elseif($tapRequested -or $SuspendResume){'requested-checks-passed'}else{'inspection-only'})
    expectedPanelMode=$ExpectedPanelMode;requested=@{touch=$tapRequested;suspendResume=[bool]$SuspendResume}
    activitySelectors=@{game=$GameActivity;panel=$PanelActivity;launcher=$LauncherActivity}
    launcherPlacementBefore=@($before.activities | Where-Object activity -CEQ $LauncherActivity)
    launcherPlacementAfter=@($after.activities | Where-Object activity -CEQ $LauncherActivity)
    checks=$checks.ToArray();before=$before;after=$after;touch=$touchEvidence;suspend=$suspendEvidence
    limitations=@('ADB touches are synthetic, not physical input validation.','No Ruby frame heartbeat is available from IndigoDisplays.','Presentation visibility, panel closure and visual output may require UI observation.','No roles are changed automatically; rerun after manual swap to observe the new placement.','Lock-screen authentication is never bypassed.')
}
$report | ConvertTo-Json -Depth 10 | Set-Content -LiteralPath (Join-Path $runDirectory 'report.json') -Encoding utf8
Write-Output "Comprobacion de doble pantalla: $($report.status). Evidencia privada: $relativeRun/report.json"
if ($operationError) { throw $operationError }
if ($failed) { throw 'Una o mas comprobaciones no pasaron; consulta el informe privado.' }
