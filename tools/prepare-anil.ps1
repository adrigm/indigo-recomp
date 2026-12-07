# SPDX-License-Identifier: GPL-3.0-only
#requires -Version 7.0
<#
.SYNOPSIS
Prepara una copia privada de la distribucion aportada, sin alterar el original.
.DESCRIPTION
Copia solo recursos admitidos, transforma los bundles con la herramienta propia
y aplica el perfil Android. No ejecuta scripts del juego ni utiliza ADB.
.EXAMPLE
pwsh -File tools/prepare-anil.ps1 -GamePath './Pokemon Anil v4.14' -OutputName anil-m2
.EXAMPLE
pwsh -File tools/prepare-anil.ps1 -GamePath './Pokemon Anil v4.14' -ResourcesOnly
Prepara recursos sin bundles ni configuracion de arranque; no es lanzable.
#>
[CmdletBinding(SupportsShouldProcess = $true)]
param(
    [Parameter(Mandatory)][string]$GamePath,
    [ValidatePattern('^[A-Za-z0-9][A-Za-z0-9._-]{0,80}$')]
    [string]$OutputName = ('anil-m2-' + [DateTime]::UtcNow.ToString('yyyyMMddTHHmmssZ')),
    [ValidatePattern('^[A-Za-z][A-Za-z0-9_-]{0,40}$')][string]$DistroName = 'IndigoBuild',
    [ValidateRange(32, 4096)][int]$ReserveMiB = 256,
    [switch]$ResourcesOnly,
    [switch]$CreateZip
)

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$sourceRoot = (Resolve-Path -LiteralPath $GamePath).Path.TrimEnd('\', '/')
if (-not (Test-Path -LiteralPath $sourceRoot -PathType Container)) { throw 'GamePath debe ser una carpeta existente.' }
$localRoot = [IO.Path]::GetFullPath((Join-Path $projectRoot '.local'))
$destination = [IO.Path]::GetFullPath((Join-Path $localRoot $OutputName))
if (-not $destination.StartsWith($localRoot + [IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase) -or
    $destination.StartsWith($sourceRoot + [IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase) -or
    $sourceRoot.StartsWith($destination + [IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase) -or
    $destination.Equals($sourceRoot, [StringComparison]::OrdinalIgnoreCase)) {
    throw 'La copia debe ser una carpeta nueva de .local, separada del origen.'
}
if (Test-Path -LiteralPath $destination) { throw 'El destino ya existe; se conserva sin sobrescribir.' }
$zipPath = Join-Path $localRoot ($OutputName + '.zip')
if ($CreateZip -and (Test-Path -LiteralPath $zipPath)) { throw 'El ZIP de destino ya existe; se conserva.' }
if ($CreateZip -and $ResourcesOnly) { throw 'No se crea un ZIP importable de una copia ResourcesOnly.' }
foreach ($directory in @($sourceRoot, $localRoot)) {
    if ((Test-Path -LiteralPath $directory) -and
        ((Get-Item -LiteralPath $directory -Force).Attributes -band [IO.FileAttributes]::ReparsePoint)) {
        throw 'Origen y carpeta .local deben ser directorios reales, sin enlaces.'
    }
}

$dataNames = @(
    'Actors.rxdata','Animations.rxdata','Armors.rxdata','Classes.rxdata','CommonEvents.rxdata',
    'Enemies.rxdata','Items.rxdata','MapInfos.rxdata','PkmnAnimations.rxdata','Skills.rxdata',
    'States.rxdata','System.rxdata','Tilesets.rxdata','Troops.rxdata','Weapons.rxdata',
    'abilities.dat','berry_plants.dat','dungeon_parameters.dat','dungeon_tilesets.dat','encounters.dat',
    'items.dat','map_connections.dat','map_metadata.dat','messages_core.dat','messages_game.dat',
    'metadata.dat','move2anim.dat','moves.dat','phone.dat','player_metadata.dat','regional_dexes.dat',
    'ribbons.dat','species_metrics.dat','species.dat','town_map.dat','trainer_lists.dat',
    'trainer_types.dat','trainers.dat','types.dat'
)
$resourceExtensions = @{
    Audio = @('.ogg','.wav','.mp3','.mid','.midi','.flac','.opus')
    Graphics = @('.png','.jpg','.jpeg','.bmp','.gif')
    Fonts = @('.ttf','.otf')
}
$copyFiles = [Collections.Generic.List[object]]::new()
$excluded = [Collections.Generic.List[string]]::new()
foreach ($resourceName in @('Audio','Graphics','Fonts','Data')) {
    $resourceRoot = Join-Path $sourceRoot $resourceName
    if (-not (Test-Path -LiteralPath $resourceRoot -PathType Container)) { throw "Falta la carpeta de recursos $resourceName." }
    if ((Get-Item -LiteralPath $resourceRoot -Force).Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'No se admiten enlaces en los recursos.' }
    $entries = if ($resourceName -eq 'Data') { @(Get-ChildItem -LiteralPath $resourceRoot -File -Force) } else { @(Get-ChildItem -LiteralPath $resourceRoot -Recurse -Force) }
    foreach ($entry in $entries) {
        if ($entry.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'No se admiten enlaces en los recursos.' }
        if ($entry.PSIsContainer) { continue }
        $relative = [IO.Path]::GetRelativePath($sourceRoot, $entry.FullName).Replace('\', '/')
        $allowed = if ($resourceName -eq 'Data') {
            $entry.Name -in $dataNames -or $entry.Name -cmatch '^Map[0-9]{3}\.rxdata$'
        } else { $entry.Extension.ToLowerInvariant() -in $resourceExtensions[$resourceName] }
        if ($allowed) { $copyFiles.Add([pscustomobject]@{Source=$entry.FullName;Path=$relative;SizeBytes=[long]$entry.Length}) }
        else { $excluded.Add($relative) }
    }
}
$soundfont = Join-Path $sourceRoot 'soundfont.sf2'
if (Test-Path -LiteralPath $soundfont -PathType Leaf) {
    $item = Get-Item -LiteralPath $soundfont -Force
    if ($item.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'El soundfont no puede ser un enlace.' }
    $copyFiles.Add([pscustomobject]@{Source=$item.FullName;Path='soundfont.sf2';SizeBytes=[long]$item.Length})
}
$adapterRoot = Join-Path $projectRoot 'adapters/anil'
$rubyLibraryRoot = "\\wsl.localhost\$DistroName\opt\indigo\runtime\app\jni\build-arm64-v8a\lib\ruby\3.1.0"
$transformer = Join-Path $projectRoot 'tools/anil/prepare_bundles.rb'
if (-not $ResourcesOnly) {
    foreach ($relative in @('mkxp.json','android.rb')) {
        if (-not (Test-Path -LiteralPath (Join-Path $adapterRoot $relative) -PathType Leaf)) { throw 'Falta el perfil Android propio.' }
    }
    foreach ($name in @('socket.rb','ipaddr.rb')) {
        $libraryFile = Join-Path $rubyLibraryRoot $name
        if (-not (Test-Path -LiteralPath $libraryFile -PathType Leaf)) { throw 'Falta la libreria Ruby portable de la compilacion Android.' }
        $copyFiles.Add([pscustomobject]@{Source=$libraryFile;Path="indigo-ruby/$name";SizeBytes=[long](Get-Item -LiteralPath $libraryFile).Length})
    }
    if (-not (Test-Path -LiteralPath $transformer -PathType Leaf)) { throw 'Falta tools/anil/prepare_bundles.rb.' }
}
$payloadEstimate = [long](($copyFiles | Measure-Object SizeBytes -Sum).Sum) + 8MB
$requiredFree = $payloadEstimate + [long]$ReserveMiB * 1MB
if ($CreateZip) { $requiredFree += [long]($payloadEstimate * 1.1) + 32MB }
$freeBytes = [IO.DriveInfo]::new([IO.Path]::GetPathRoot($destination)).AvailableFreeSpace
if ($freeBytes -lt $requiredFree) { throw 'No hay espacio local suficiente para la copia nueva y su reserva.' }
if (-not $PSCmdlet.ShouldProcess($OutputName, 'Crear copia privada nueva con recursos y adaptaciones Android')) { return }

New-Item -ItemType Directory -Path $localRoot -Force | Out-Null
$working = Join-Path $localRoot ('.preparing-' + $OutputName + '-' + [Guid]::NewGuid().ToString('N').Substring(0, 8))
[IO.Directory]::CreateDirectory($working) | Out-Null
$createdParents = [Collections.Generic.HashSet[string]]::new([StringComparer]::OrdinalIgnoreCase)
try {
    foreach ($file in $copyFiles) {
        $target = Join-Path $working $file.Path
        $parent = Split-Path -Parent $target
        if ($createdParents.Add($parent)) { [IO.Directory]::CreateDirectory($parent) | Out-Null }
        [IO.File]::Copy($file.Source, $target, $false)
        if ((Get-Item -LiteralPath $target).Length -ne $file.SizeBytes) { throw 'Una copia de recurso tiene un tamano inesperado.' }
    }
    if (-not $ResourcesOnly) {
        Copy-Item -LiteralPath (Join-Path $adapterRoot 'mkxp.json') -Destination (Join-Path $working 'mkxp.json')
        Copy-Item -LiteralPath (Join-Path $adapterRoot 'android.rb') -Destination (Join-Path $working 'indigo-android.rb')
        [IO.File]::WriteAllText((Join-Path $working 'Game.ini'), "[Game]`nScripts=Data/Scripts.rxdata`nTitle=Pokemon Anil - Indigo M2`nRTP1=`nRTP2=`nRTP3=`n", [Text.UTF8Encoding]::new($false))
        function ConvertTo-AnilWslPath([string]$WindowsPath) {
            if ($WindowsPath -notmatch '^([A-Za-z]):\\') { throw 'El transformador requiere rutas Windows locales con letra de unidad.' }
            '/mnt/' + $Matches[1].ToLowerInvariant() + '/' + $WindowsPath.Substring(3).Replace('\', '/')
        }
        $transformOutput = @(& wsl.exe --distribution $DistroName --user root --exec /opt/indigo/host-ruby/bin/ruby (ConvertTo-AnilWslPath $transformer) --source (ConvertTo-AnilWslPath $sourceRoot) --destination (ConvertTo-AnilWslPath $working) 2>&1 | ForEach-Object { "$_" })
        $transformExit = $LASTEXITCODE
        # Keep raw tool output beside the staging directory, never in the game.
        $transformLog = $working + '.transform.log'
        $transformOutput | Set-Content -LiteralPath $transformLog -Encoding utf8
        if ($transformExit -ne 0) { throw 'Fallo la transformacion; el log privado conserva el error.' }
        foreach ($relative in @('Data/Scripts.rxdata','Data/PluginScripts.rxdata','indigo-bundle-report.json')) {
            if (-not (Test-Path -LiteralPath (Join-Path $working $relative) -PathType Leaf)) { throw 'El transformador no produjo todos los archivos esperados.' }
        }
    }
    $fileRecords = [Collections.Generic.List[object]]::new()
    $stagedBytes = [long]0
    $allFiles = @(Get-ChildItem -LiteralPath $working -Recurse -File -Force | Sort-Object FullName)
    foreach ($file in $allFiles) {
        $relative = [IO.Path]::GetRelativePath($working, $file.FullName).Replace('\', '/')
        if ($relative -match '[\x00-\x1f]' -or $relative.StartsWith('-') -or $relative.Contains('../')) { throw 'Nombre de archivo no admitido para la importacion.' }
        $fileRecords.Add([ordered]@{path=$relative;sizeBytes=[long]$file.Length;sha256=(Get-FileHash -LiteralPath $file.FullName -Algorithm SHA256).Hash.ToLowerInvariant()})
        $stagedBytes += [long]$file.Length
    }
    if ($stagedBytes -le 0) { throw 'La copia preparada no contiene bytes de recursos verificables.' }
    $manifest = [ordered]@{
        schema='indigo.anil.prepared.v1';createdUtc=[DateTime]::UtcNow.ToString('o');launchable=(-not [bool]$ResourcesOnly)
        profile='anil-fixed-android-m2';fileCount=$fileRecords.Count;totalBytes=$stagedBytes
        excludedCategories=@('Windows executables and DLLs','original updater and Discord','personal saves and backups','original source trees and desktop Ruby library')
        excludedResourceFiles=$excluded.ToArray();casePolicy='Preserve source filenames and case; resolve compatibility errors explicitly.';files=$fileRecords.ToArray()
    }
    $manifestPath = Join-Path $working 'indigo-prepared.json'
    [IO.File]::WriteAllText($manifestPath, ($manifest | ConvertTo-Json -Depth 7) + "`n", [Text.UTF8Encoding]::new($false))
    $checksumLines = @($fileRecords | ForEach-Object { "$($_.sha256)  $($_.path)" })
    $checksumLines += (Get-FileHash -LiteralPath $manifestPath -Algorithm SHA256).Hash.ToLowerInvariant() + '  indigo-prepared.json'
    [IO.File]::WriteAllText((Join-Path $working 'indigo-files.sha256'), ($checksumLines -join "`n") + "`n", [Text.UTF8Encoding]::new($false))
    # Both absolute paths are checked children of .local; never move the source.
    if (-not $working.StartsWith($localRoot + [IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase) -or (Test-Path -LiteralPath $destination)) { throw 'Destino de promocion no valido o ya existente.' }
    [IO.Directory]::Move($working, $destination)
    if ($CreateZip) {
        [IO.Compression.ZipFile]::CreateFromDirectory($destination, $zipPath, [IO.Compression.CompressionLevel]::Fastest, $false, [Text.Encoding]::UTF8)
        Write-Output "ZIP privado listo: .local/$OutputName.zip"
    }
    Write-Output "Copia privada preparada: .local/$OutputName ($($manifest.fileCount) archivos, $($manifest.totalBytes) bytes)."
    Write-Output "Lanzable: $($manifest.launchable). No se ha accedido al dispositivo ni alterado el juego original."
} catch {
    Write-Warning "Se conserva cualquier copia parcial en .local; no se ha borrado ni modificado el origen."
    throw
}
