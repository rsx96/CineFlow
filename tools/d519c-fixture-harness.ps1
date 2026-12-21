# D5.0.19-C3A — Windows host-side fixture harness with explicit single-fixture selection.
#
# This script never invokes Gradle instrumentation, package removal, or data clearing.
# Every mutation is individually marked "MUTATION" and requires -Confirm. A mutating or verifying
# action also requires exactly one selected fixture type (Movie or TV); no implicit default exists.
# It targets exactly one device serial and one package, and refuses unexpected state.

[CmdletBinding()]
param(
    [ValidateSet('Preflight', 'Seed', 'Verify', 'Cleanup', 'Restore')]
    [string]$Action = 'Preflight',
    [ValidateSet('Movie', 'TV')]
    [string]$FixtureSelection = '',
    [string]$Serial = '22d55c9a16037ece',
    [string]$Adb = 'C:\Users\PC\AppData\Local\Android\Sdk\platform-tools\adb.exe',
    [string]$ArtifactsDir = 'app\build\d519c-fixtures',
    [switch]$Confirm
)

$ErrorActionPreference = 'Stop'
$Package = 'com.cineflow.app'
$ItemsKey = 'com.cineflow.app.downloads.items.v1'
$MarkerKey = 'com.cineflow.app.downloads.legacy_recovery.v1'
$MarkerValue = 'done'
$PrefsRel = 'shared_prefs/com.cineflow.app.downloads.xml'
$DownloadsRel = 'files/downloads'

# Explicit per-fixture identity and production-serialized artifacts. No combined list is used by
# insertion, file writing, or cleanup.
$FixtureSpecs = @{
    Movie = @{
        Id          = 'movie-990000001'
        File        = 'movie-990000001.mp4'
        JsonArtifact = 'fixture-movie.json'
        XmlArtifact  = 'fixture-movie.xml.txt'
    }
    TV = @{
        Id          = 'tv-990000002-s99-e99'
        File        = 'tv-990000002-s99-e99.mp4'
        JsonArtifact = 'fixture-tv.json'
        XmlArtifact  = 'fixture-tv.xml.txt'
    }
}
$script:SelectedFixture = $null
$script:UnselectedKey = $null

function Fail([string]$message) { throw "ABORT: $message" }

function Assert-Adb {
    if (-not (Test-Path -LiteralPath $Adb -PathType Leaf)) { Fail "adb not found at '$Adb'" }
}

function Assert-Selection {
    if ([string]::IsNullOrWhiteSpace($FixtureSelection)) {
        Fail 'exactly one fixture selection (Movie or TV) is required'
    }
    if (-not $FixtureSpecs.ContainsKey($FixtureSelection)) {
        Fail "invalid fixture selection '$FixtureSelection'"
    }
    if ($FixtureSpecs.Count -ne 2) { Fail 'fixture spec map is incomplete' }
    $script:SelectedFixture = $FixtureSpecs[$FixtureSelection]
    $script:UnselectedKey = if ($FixtureSelection -eq 'Movie') { 'TV' } else { 'Movie' }
}

function Assert-SelectedFixture {
    if ($null -eq $script:SelectedFixture) { Fail 'no fixture selected before mutation' }
    if ([string]::IsNullOrWhiteSpace($script:SelectedFixture.Id) -or
        [string]::IsNullOrWhiteSpace($script:SelectedFixture.File) -or
        [string]::IsNullOrWhiteSpace($script:SelectedFixture.XmlArtifact)) {
        Fail 'selected fixture spec is incomplete'
    }
}

function Get-AdbOutput([string[]]$arguments) {
    $output = & $Adb @arguments 2>&1
    $code = $LASTEXITCODE
    if ($code -ne 0) { Fail "adb command failed (exit $code): $($arguments -join ' ')" }
    return ($output | Out-String).Trim()
}

function Assert-OnlyAuthorizedDevice {
    $lines = Get-AdbOutput @('devices')
    $serials = @()
    foreach ($line in ($lines -split "`r?`n")) {
        if ($line -match '^(\S+)\s+(device|unauthorized|offline)\s*$') { $serials += $Matches[1] }
    }
    if ($serials.Count -ne 1 -or $serials[0] -ne $Serial) {
        Fail "expected exactly one device '$Serial', found: $($serials -join ', ')"
    }
}

function Assert-TargetPackage {
    $packages = Get-AdbOutput @('-s', $Serial, 'shell', "pm list packages $Package")
    if ($packages -ne "package:$Package") { Fail "unexpected package state: '$packages'" }
    $id = Get-AdbOutput @('-s', $Serial, 'shell', "run-as $Package id")
    if ($id -notmatch 'uid=') { Fail "run-as access unavailable: '$id'" }
}

function Read-DeviceBytesToFile([string]$remoteCommand, [string]$localPath) {
    # Byte-exact read via adb exec-out and .NET raw stdout stream (no text re-encoding).
    $psi = New-Object System.Diagnostics.ProcessStartInfo
    $psi.FileName = $Adb
    $psi.Arguments = "-s $Serial exec-out `"$remoteCommand`""
    $psi.UseShellExecute = $false
    $psi.RedirectStandardOutput = $true
    $psi.RedirectStandardError = $true
    $process = [System.Diagnostics.Process]::Start($psi)
    $stream = [System.IO.File]::Create($localPath)
    try { $process.StandardOutput.BaseStream.CopyTo($stream) } finally { $stream.Dispose() }
    $stderr = $process.StandardError.ReadToEnd()
    $process.WaitForExit()
    if ($process.ExitCode -ne 0) { Fail "exec-out failed (exit $($process.ExitCode)): $stderr" }
}

function Write-BytesToDevice([string]$remoteCommand, [byte[]]$bytes) {
    $psi = New-Object System.Diagnostics.ProcessStartInfo
    $psi.FileName = $Adb
    $psi.Arguments = "-s $Serial shell `"$remoteCommand`""
    $psi.UseShellExecute = $false
    $psi.RedirectStandardInput = $true
    $psi.RedirectStandardOutput = $true
    $psi.RedirectStandardError = $true
    $process = [System.Diagnostics.Process]::Start($psi)
    $stdin = $process.StandardInput.BaseStream
    $stdin.Write($bytes, 0, $bytes.Length)
    $stdin.Close()
    $stdout = $process.StandardOutput.ReadToEnd()
    $stderr = $process.StandardError.ReadToEnd()
    $process.WaitForExit()
    if ($process.ExitCode -ne 0) { Fail "stdin write failed (exit $($process.ExitCode)): $stderr $stdout" }
}

function Write-TextToDevice([string]$remoteCommand, [string]$text) {
    Write-BytesToDevice $remoteCommand ([System.Text.Encoding]::UTF8.GetBytes($text))
}

function Get-FileHashHex([string]$path) {
    if (-not (Test-Path -LiteralPath $path -PathType Leaf)) { Fail "missing artifact '$path'" }
    return (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash
}

function Get-WorkDir {
    $dir = Join-Path $ArtifactsDir 'host'
    if (-not (Test-Path -LiteralPath $dir -PathType Container)) {
        New-Item -ItemType Directory -Path $dir -Force | Out-Null
    }
    return $dir
}

function Get-ArtifactText([string]$name) {
    $path = Join-Path $ArtifactsDir $name
    if (-not (Test-Path -LiteralPath $path -PathType Leaf)) {
        Fail "missing production-serialized artifact '$path' (run D519cFixtureSerializationTest first)"
    }
    return [System.IO.File]::ReadAllText($path, [System.Text.Encoding]::UTF8)
}

function Get-ItemsValue([string]$xml) {
    $match = [regex]::Match($xml, '<string name="' + [regex]::Escape($ItemsKey) + '">(.*?)</string>', 'Singleline')
    if (-not $match.Success) { Fail 'catalog items key not found in XML' }
    return $match.Groups[1].Value
}

function Insert-FixtureItems([string]$escapedBaselineItems) {
    Assert-SelectedFixture
    $escaped = (Get-ArtifactText $script:SelectedFixture.XmlArtifact).Trim()
    if (-not ($escapedBaselineItems.StartsWith('[') -and $escapedBaselineItems.EndsWith(']'))) {
        Fail 'unexpected baseline items value (not a JSON array)'
    }
    $inner = $escapedBaselineItems.Substring(1, $escapedBaselineItems.Length - 2)
    $newInner = if ([string]::IsNullOrWhiteSpace($inner)) { $escaped } else { "$inner,$escaped" }
    return '[' + $newInner + ']'
}

function Assert-NoFixtureIds([string]$escapedItems, [string]$fileList) {
    foreach ($spec in $FixtureSpecs.Values) {
        if ($escapedItems.Contains($spec.Id)) { Fail "fixture id already present in catalog: $($spec.Id)" }
        if ($fileList.Contains($spec.File)) { Fail "fixture file already present: $($spec.File)" }
    }
}

function Assert-MutationConfirmation {
    if (-not $Confirm) { Fail "mutating action '$Action' requires -Confirm" }
}

# Pure classifier for pidof results. Kept side-effect free so host-side static tests can invoke it
# directly from this script; it does not call adb and does not touch device state.
function Assert-PidofStoppedState([int]$exitCode, [string]$output) {
    $value = if ($null -eq $output) { '' } else { $output.Trim() }
    switch ($exitCode) {
        0 {
            if ([string]::IsNullOrWhiteSpace($value)) {
                Fail 'ambiguous pidof result: exit 0 with empty output'
            }
            if ($value -notmatch '^\d+(\s+\d+)*$') {
                Fail "ambiguous pidof result: exit 0 with malformed output '$value'"
            }
            Fail "app still running (pid $value); stop it first"
        }
        1 {
            if (-not [string]::IsNullOrWhiteSpace($value)) {
                Fail "ambiguous pidof result: exit 1 with output '$value'"
            }
            return
        }
        default {
            Fail "pidof command failed (exit $exitCode): $value"
        }
    }
}

function Assert-AppStopped {
    # pidof returns exit 1 when no process matches; that is a valid "stopped" state, not an ADB
    # command failure. Capture exit code and output directly instead of using Get-AdbOutput here.
    $raw = & $Adb -s $Serial shell "pidof $Package" 2>&1
    $code = $LASTEXITCODE
    Assert-PidofStoppedState $code (($raw | Out-String).Trim())
}

function Stop-App {
    # MUTATION 1: force-stop only the target package; no data clear.
    $null = Get-AdbOutput @('-s', $Serial, 'shell', "am force-stop $Package")
}

function Ensure-DownloadDirectory {
    # MUTATION 2: create the app's own downloads directory if absent.
    $null = Get-AdbOutput @('-s', $Serial, 'shell', "run-as $Package mkdir -p $DownloadsRel")
}

function Write-FixtureFile([string]$name) {
    # MUTATION 3: write exactly one named 64-byte fixture file via base64.
    Assert-SelectedFixture
    if ($name -ne $script:SelectedFixture.File) { Fail 'refusing to write an unselected fixture file' }
    $bytes = [byte[]](0..63 | ForEach-Object { [byte](($_ % 26) + 65) })
    $encoded = [Convert]::ToBase64String($bytes)
    Write-BytesToDevice "run-as $Package sh -c 'base64 -d > $DownloadsRel/$name'" ([System.Text.Encoding]::ASCII.GetBytes($encoded))
}

function Snapshot-Baseline {
    $work = Get-WorkDir
    Read-DeviceBytesToFile "run-as $Package cat $PrefsRel" (Join-Path $work 'baseline-downloads.xml')
    $listing = Get-AdbOutput @('-s', $Serial, 'shell', "run-as $Package ls -l $DownloadsRel")
    [System.IO.File]::WriteAllText((Join-Path $work 'baseline-files.txt'), $listing, [System.Text.Encoding]::UTF8)
    $hash = Get-FileHashHex (Join-Path $work 'baseline-downloads.xml')
    [System.IO.File]::WriteAllText((Join-Path $work 'baseline.sha256'), $hash, [System.Text.Encoding]::UTF8)
    $xml = [System.IO.File]::ReadAllText((Join-Path $work 'baseline-downloads.xml'), [System.Text.Encoding]::UTF8)
    Assert-NoFixtureIds (Get-ItemsValue $xml) $listing
    if (-not $xml.Contains("name=`"$MarkerKey`"") -or -not $xml.Contains($MarkerValue)) {
        Fail 'recovery marker missing from baseline catalog'
    }
    Write-Host "BASELINE_HASH=$hash"
}

function Assert-BaselineUnchanged {
    $work = Get-WorkDir
    $expected = [System.IO.File]::ReadAllText((Join-Path $work 'baseline.sha256'), [System.Text.Encoding]::UTF8).Trim()
    $actual = Get-FileHashHex (Join-Path $work 'baseline-downloads.xml')
    if ($expected -ne $actual) { Fail 'stored baseline hash does not match baseline snapshot' }
    Read-DeviceBytesToFile "run-as $Package cat $PrefsRel" (Join-Path $work 'current-downloads.xml')
    $current = Get-FileHashHex (Join-Path $work 'current-downloads.xml')
    if ($current -ne $expected) { Fail "device catalog changed since baseline (current=$current)" }
}

function Read-BackAndVerify {
    Assert-SelectedFixture
    $work = Get-WorkDir
    Read-DeviceBytesToFile "run-as $Package cat $PrefsRel" (Join-Path $work 'readback-downloads.xml')
    $xml = [System.IO.File]::ReadAllText((Join-Path $work 'readback-downloads.xml'), [System.Text.Encoding]::UTF8)
    $items = Get-ItemsValue $xml
    if (-not $items.Contains($script:SelectedFixture.Id)) {
        Fail "selected fixture id missing after read-back: $($script:SelectedFixture.Id)"
    }
    $unselected = $FixtureSpecs[$script:UnselectedKey]
    if ($items.Contains($unselected.Id)) {
        Fail "unselected fixture id must be absent: $($unselected.Id)"
    }
    $listing = Get-AdbOutput @('-s', $Serial, 'shell', "run-as $Package ls -l $DownloadsRel")
    if (-not $listing.Contains($script:SelectedFixture.File)) {
        Fail "selected fixture file missing after read-back: $($script:SelectedFixture.File)"
    }
    if ($listing.Contains($unselected.File)) {
        Fail "unselected fixture file must be absent: $($unselected.File)"
    }
    Write-Host "READBACK_HASH=$((Get-FileHashHex (Join-Path $work 'readback-downloads.xml')))"
    Write-Host "SELECTED=$FixtureSelection ID=$($script:SelectedFixture.Id)"
}

function Restore-BaselineCatalog {
    # MUTATION 4: restore the exact byte-for-byte baseline catalog snapshot.
    $work = Get-WorkDir
    $bytes = [System.IO.File]::ReadAllBytes((Join-Path $work 'baseline-downloads.xml'))
    $encoded = [Convert]::ToBase64String($bytes)
    Write-BytesToDevice "run-as $Package sh -c 'base64 -d > $PrefsRel'" ([System.Text.Encoding]::ASCII.GetBytes($encoded))
}

function Assert-BaselineRestoredByteExact {
    $work = Get-WorkDir
    Read-DeviceBytesToFile "run-as $Package cat $PrefsRel" (Join-Path $work 'after-restore-downloads.xml')
    $expected = [System.IO.File]::ReadAllText((Join-Path $work 'baseline.sha256'), [System.Text.Encoding]::UTF8).Trim()
    $actual = Get-FileHashHex (Join-Path $work 'after-restore-downloads.xml')
    if ($actual -ne $expected) { Fail "restore verification failed (expected=$expected actual=$actual)" }
    Write-Host "RESTORE_VERIFIED=$actual"
}

Assert-Adb
Assert-OnlyAuthorizedDevice
Assert-TargetPackage
if ($Action -in @('Seed', 'Verify', 'Cleanup')) { Assert-Selection }

switch ($Action) {
    'Preflight' {
        Snapshot-Baseline
        Write-Host 'PREFLIGHT_OK (no mutations performed)'
    }
    'Seed' {
        Assert-MutationConfirmation
        Assert-SelectedFixture
        Assert-BaselineUnchanged
        # MUTATION 1: stop only the authorized app before reading the stopped state.
        Stop-App
        Assert-AppStopped
        Ensure-DownloadDirectory
        $baselineXml = [System.IO.File]::ReadAllText((Join-Path (Get-WorkDir) 'baseline-downloads.xml'), [System.Text.Encoding]::UTF8)
        $newItems = Insert-FixtureItems (Get-ItemsValue $baselineXml)
        $newXml = $baselineXml.Replace((Get-ItemsValue $baselineXml), $newItems)
        $newXmlPath = Join-Path (Get-WorkDir) "device-downloads-with-$($FixtureSelection.ToLowerInvariant()).xml"
        [System.IO.File]::WriteAllText($newXmlPath, $newXml, [System.Text.Encoding]::UTF8)
        Write-TextToDevice "run-as $Package sh -c 'base64 -d > $PrefsRel'" ([Convert]::ToBase64String([System.Text.Encoding]::UTF8.GetBytes($newXml)))
        Write-FixtureFile $script:SelectedFixture.File
        Read-BackAndVerify
    }
    'Verify' {
        Read-BackAndVerify
    }
    'Cleanup' {
        Assert-MutationConfirmation
        Assert-SelectedFixture
        Stop-App
        Assert-AppStopped
        # MUTATION 5: delete only the exact selected fixture file name (no wildcards).
        $null = Get-AdbOutput @('-s', $Serial, 'shell', "run-as $Package rm -f $DownloadsRel/$($script:SelectedFixture.File)")
        Restore-BaselineCatalog
        Assert-BaselineRestoredByteExact
    }
    'Restore' {
        Assert-MutationConfirmation
        Stop-App
        Assert-AppStopped
        Restore-BaselineCatalog
        Assert-BaselineRestoredByteExact
    }
}
