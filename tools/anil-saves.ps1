# SPDX-License-Identifier: GPL-3.0-only
<#
.SYNOPSIS
Inspecciona y transporta copias locales de partidas de Anil sin evaluar Ruby.
.DESCRIPTION
No usa ADB ni abre partidas del usuario salvo SourcePath explicito. Inspect
comprueba nombres, cabecera Marshal 4.8 y hashes; no acredita que el juego cargue
la partida. Pack/Verify/Extract usan un ZIP propio, sin recursos del juego.
Android Archivos y FilesProvider pueden copiar los slots a/desde la carpeta
privada files/saves/indigo-anil. Launcher "Export game" no incluye esa carpeta.
Pack y Extract exigen destinos nuevos; no sustituyen partidas existentes.
.EXAMPLE
pwsh -File tools/anil-saves.ps1 -Mode Inspect -SourcePath 'C:/mis-copias/Anil'
.EXAMPLE
pwsh -File tools/anil-saves.ps1 -Mode Pack -SourcePath 'C:/mis-copias/Anil' -DestinationPath '.local/anil-backup.zip'
.EXAMPLE
pwsh -File tools/anil-saves.ps1 -Mode Verify -SourcePath '.local/anil-backup.zip'
.EXAMPLE
pwsh -File tools/anil-saves.ps1 -Mode Extract -SourcePath '.local/anil-backup.zip' -DestinationPath '.local/restored-anil-copy'
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory)]
    [ValidateSet('Inspect', 'Pack', 'Verify', 'Extract')]
    [string]$Mode,
    [Parameter(Mandatory)]
    [string]$SourcePath,
    [string]$DestinationPath,
    [ValidateRange(1, 2147483647)]
    [long]$MaxFileBytes = 134217728,
    [ValidateRange(1, 2147483647)]
    [long]$MaxTotalBytes = 536870912
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$schema = 'indigo.anil-saves.v1'
$manifestName = 'indigo-save-backup.json'
$targetDirectory = 'files/saves/indigo-anil'
$slotPattern = '^(?:Game|Partida [0-9]+|Auto [1-3]|Backup[0-9]+)\.rxdata(?:\.bak)?$'

function Test-SlotName([string]$Name) {
    return [regex]::IsMatch($Name, $script:slotPattern, [System.Text.RegularExpressions.RegexOptions]::CultureInvariant)
}

function Get-StreamInfo([System.IO.Stream]$Stream, [long]$Length, [string]$Name) {
    if ($Length -lt 3 -or $Length -gt $script:MaxFileBytes) {
        throw "Tamano fuera de limites: $Name"
    }
    if ($Stream.ReadByte() -ne 4 -or $Stream.ReadByte() -ne 8) {
        throw "La cabecera no es Ruby Marshal 4.8: $Name"
    }
    $Stream.Position = 0
    $sha = [System.Security.Cryptography.SHA256]::Create()
    try { $hash = [Convert]::ToHexString($sha.ComputeHash($Stream)).ToLowerInvariant() }
    finally { $sha.Dispose() }
    return [pscustomobject]@{
        name = $Name
        sizeBytes = $Length
        sha256 = $hash
        marshalHeader = '4.8'
    }
}

function Get-FileInfo([System.IO.FileInfo]$File) {
    $File.Refresh()
    if (($File.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -ne 0) {
        throw "No se siguen enlaces de partidas: $($File.Name)"
    }
    $stream = [System.IO.File]::OpenRead($File.FullName)
    try { return Get-StreamInfo $stream $File.Length $File.Name }
    finally { $stream.Dispose() }
}

function Read-LocalSlots([string]$Path) {
    $source = Get-Item -LiteralPath $Path
    if (($source.Attributes -band [System.IO.FileAttributes]::ReparsePoint) -ne 0) {
        throw 'SourcePath debe ser una copia ordinaria, no un enlace.'
    }
    if ($source.PSIsContainer) {
        $files = @(Get-ChildItem -LiteralPath $source.FullName -File | Where-Object { Test-SlotName $_.Name } | Sort-Object Name)
    } elseif (Test-SlotName $source.Name) {
        $files = @($source)
    } else { throw 'El archivo no tiene un nombre de slot de Anil reconocido.' }
    if ($files.Count -eq 0) { throw 'No hay slots reconocidos en la copia indicada.' }
    $total = [long]0
    $records = foreach ($file in $files) {
        $total += $file.Length
        if ($total -gt $script:MaxTotalBytes) { throw 'Las partidas superan el limite total.' }
        Get-FileInfo $file
    }
    return [pscustomobject]@{ files = $files; records = @($records); totalBytes = $total }
}

function New-Destination([string]$Path) {
    if ([string]::IsNullOrWhiteSpace($Path)) { throw 'Se requiere DestinationPath.' }
    $full = [System.IO.Path]::GetFullPath($Path)
    if (Test-Path -LiteralPath $full) { throw 'El destino ya existe; se conserva sin cambios.' }
    $parent = Split-Path -Parent $full
    if (-not (Test-Path -LiteralPath $parent -PathType Container)) {
        throw 'La carpeta padre del destino debe existir.'
    }
    return $full
}

function Add-ZipFile([System.IO.Compression.ZipArchive]$Zip, [System.IO.FileInfo]$File, [object]$Expected) {
    $entry = $Zip.CreateEntry('saves/' + $File.Name, [System.IO.Compression.CompressionLevel]::Optimal)
    $input = [System.IO.File]::OpenRead($File.FullName)
    $output = $entry.Open()
    try { $input.CopyTo($output) }
    finally { $output.Dispose(); $input.Dispose() }
    # A running game could have changed the source during packaging.
    $after = Get-FileInfo $File
    if ($after.sha256 -ne $Expected.sha256 -or $after.sizeBytes -ne $Expected.sizeBytes) {
        throw "La copia cambio durante el empaquetado: $($File.Name). Cierra el juego y usa una copia estable."
    }
}

function Read-Archive([System.IO.Compression.ZipArchive]$Zip) {
    $manifestEntries = @($Zip.Entries | Where-Object { $_.FullName -ceq $script:manifestName })
    if ($manifestEntries.Count -ne 1 -or $manifestEntries[0].Length -gt 1048576) {
        throw 'Manifest de copia ausente, duplicado o demasiado grande.'
    }
    $reader = [System.IO.StreamReader]::new($manifestEntries[0].Open(), [System.Text.Encoding]::UTF8)
    try { $manifest = $reader.ReadToEnd() | ConvertFrom-Json }
    finally { $reader.Dispose() }
    if ($manifest.schema -cne $script:schema -or $manifest.targetDirectory -cne $script:targetDirectory) {
        throw 'Formato o destino del manifest no admitido.'
    }
    $records = @($manifest.files)
    if ($records.Count -lt 1 -or $records.Count -gt 10000) { throw 'Numero de slots fuera de limites.' }
    $seen = [System.Collections.Generic.HashSet[string]]::new([StringComparer]::OrdinalIgnoreCase)
    $entries = @{}
    foreach ($entry in $Zip.Entries) {
        if (-not $seen.Add($entry.FullName)) { throw 'El ZIP contiene nombres duplicados.' }
        $entries[$entry.FullName] = $entry
    }
    if ($entries.Count -ne $records.Count + 1) { throw 'El ZIP contiene archivos ajenos al manifest.' }
    $names = [System.Collections.Generic.HashSet[string]]::new([StringComparer]::OrdinalIgnoreCase)
    $total = [long]0
    foreach ($record in $records) {
        if (-not (Test-SlotName $record.name) -or -not $names.Add($record.name)) {
            throw 'Slot no admitido o duplicado en el manifest.'
        }
        if ($record.sha256 -cnotmatch '^[a-f0-9]{64}$' -or $record.marshalHeader -cne '4.8') {
            throw 'Checksum o cabecera declarada no validos.'
        }
        $key = 'saves/' + $record.name
        if (-not $entries.ContainsKey($key)) { throw 'Falta un slot declarado en el ZIP.' }
        $entry = $entries[$key]
        if ($entry.FullName -cne $key -or $entry.Length -ne [long]$record.sizeBytes) {
            throw 'Nombre o tamano no coinciden con el manifest.'
        }
        $total += $entry.Length
        if ($total -gt $script:MaxTotalBytes) { throw 'El ZIP supera el limite total de partidas.' }
        # ZipArchive streams are not seekable: inspect in a bounded memory buffer.
        if ($entry.Length -gt $script:MaxFileBytes -or $entry.Length -lt 3) { throw 'Slot fuera del limite de tamano.' }
        $input = $entry.Open()
        $buffer = [System.IO.MemoryStream]::new()
        try {
            $block = [byte[]]::new(65536)
            $readTotal = [long]0
            while (($read = $input.Read($block, 0, $block.Length)) -gt 0) {
                $readTotal += $read
                if ($readTotal -gt $entry.Length -or $readTotal -gt $script:MaxFileBytes) {
                    throw 'El contenido descomprimido supera su tamano declarado.'
                }
                $buffer.Write($block, 0, $read)
            }
            if ($readTotal -ne $entry.Length) { throw 'El contenido descomprimido esta truncado.' }
            $buffer.Position = 0
            $actual = Get-StreamInfo $buffer $entry.Length $record.name
            if ($actual.sha256 -cne $record.sha256) { throw 'Checksum de partida incorrecto.' }
        } finally { $input.Dispose(); $buffer.Dispose() }
    }
    return [pscustomobject]@{ manifest = $manifest; totalBytes = $total; entries = $entries }
}

if ($Mode -in @('Inspect', 'Pack')) {
    $slots = Read-LocalSlots $SourcePath
    $manifest = [ordered]@{
        schema = $schema
        createdUtc = [DateTime]::UtcNow.ToString('yyyy-MM-ddTHH:mm:ssZ')
        targetDirectory = $targetDirectory
        validation = 'names-marshal-header-and-checksums-only-game-load-not-tested'
        files = @($slots.records)
    }
    if ($Mode -eq 'Pack') {
        $destination = New-Destination $DestinationPath
        $archiveStream = [System.IO.File]::Open($destination, [System.IO.FileMode]::CreateNew, [System.IO.FileAccess]::ReadWrite, [System.IO.FileShare]::None)
        $zip = [System.IO.Compression.ZipArchive]::new($archiveStream, [System.IO.Compression.ZipArchiveMode]::Create, $false)
        try {
            for ($index = 0; $index -lt $slots.files.Count; $index++) {
                Add-ZipFile $zip $slots.files[$index] $slots.records[$index]
            }
            $entry = $zip.CreateEntry($manifestName)
            $writer = [System.IO.StreamWriter]::new($entry.Open(), [System.Text.UTF8Encoding]::new($false))
            try { $writer.Write(($manifest | ConvertTo-Json -Depth 6)) }
            finally { $writer.Dispose() }
        } finally { $zip.Dispose(); $archiveStream.Dispose() }
        # Verify the completed archive, including the bytes actually packaged.
        $verifyZip = [System.IO.Compression.ZipFile]::OpenRead($destination)
        try { $null = Read-Archive $verifyZip }
        finally { $verifyZip.Dispose() }
        $manifest['archiveName'] = [System.IO.Path]::GetFileName($destination)
        $manifest['archiveSha256'] = (Get-FileHash -LiteralPath $destination -Algorithm SHA256).Hash.ToLowerInvariant()
    }
    $manifest | ConvertTo-Json -Depth 6
} else {
    $zip = [System.IO.Compression.ZipFile]::OpenRead((Get-Item -LiteralPath $SourcePath).FullName)
    try {
        $verified = Read-Archive $zip
        if ($Mode -eq 'Extract') {
            $destination = New-Destination $DestinationPath
            $null = New-Item -ItemType Directory -Path $destination
            foreach ($record in @($verified.manifest.files)) {
                $entry = $verified.entries['saves/' + $record.name]
                $input = $entry.Open()
                $file = Join-Path $destination $record.name
                $output = [System.IO.File]::Open($file, [System.IO.FileMode]::CreateNew, [System.IO.FileAccess]::Write, [System.IO.FileShare]::None)
                try { $input.CopyTo($output) }
                finally { $input.Dispose(); $output.Dispose() }
                if ((Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash.ToLowerInvariant() -cne $record.sha256) {
                    throw 'La copia extraida no coincide; conservar para inspeccion y no importar.'
                }
            }
        }
        [pscustomobject]@{
            schema = $schema
            status = if ($Mode -eq 'Extract') { 'extracted-to-new-copy' } else { 'archive-verified' }
            targetDirectory = $targetDirectory
            slotCount = @($verified.manifest.files).Count
            totalBytes = $verified.totalBytes
            gameLoadTested = $false
            files = @($verified.manifest.files)
        } | ConvertTo-Json -Depth 6
    } finally { $zip.Dispose() }
}
