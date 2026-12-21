# D5.0.19-C3A static host tests for the fixture harness. Read-only: no ADB, no device, no execution of the harness.
$ErrorActionPreference = 'Stop'
$harnessPath = Join-Path $PSScriptRoot 'd519c-fixture-harness.ps1'
$text = [System.IO.File]::ReadAllText($harnessPath, [System.Text.Encoding]::UTF8)

$tokens = $null
$parseErrors = $null
[System.Management.Automation.Language.Parser]::ParseFile($harnessPath, [ref]$tokens, [ref]$parseErrors) | Out-Null

$failures = @()
function Check([string]$name, [bool]$condition) {
    if ($condition) { Write-Host "PASS  $name" } else { Write-Host "FAIL  $name"; $script:failures += $name }
}

function Fail([string]$message) { throw $message }

function FunctionBody([string]$name) {
    $m = [regex]::Match($script:text, '(?ms)^function\s+' + [regex]::Escape($name) + '\s*(\([^)]*\))?\s*\{.*?^\}')
    if ($m.Success) { return $m.Value }
    return ''
}

function CaseBody([string]$name) {
    $m = [regex]::Match($script:text, "(?ms)^\s*'$name'\s*\{.*?(?=^\s*'[A-Za-z]+'\s*\{|^\})")
    if ($m.Success) { return $m.Value }
    return ''
}

Check 'harness parses' ($parseErrors.Count -eq 0)
Check 'selection parameter is ValidateSet Movie/TV' ($text -match "\[ValidateSet\('Movie',\s*'TV'\)\]")
Check 'selection parameter exists' ($text -match '\$FixtureSelection')
Check 'no implicit both-fixture default' ($text -match '\$FixtureSelection\s*=\s*''''')
Check 'fixture spec map defines Movie id' ($text -match "movie-990000001")
Check 'fixture spec map defines TV id' ($text -match "tv-990000002-s99-e99")
Check 'old dual fixture file array removed' (-not ($text -match '\$FixtureFiles\s*=\s*@\('))
Check 'old dual fixture id array removed' (-not ($text -match '\$FixtureIds\s*=\s*@\('))
Check 'no unconditional both-insert pattern' (-not ($text -match '\$movieEscaped,\$tvEscaped'))
Check 'Assert-Selection function exists' ($text -match 'function Assert-Selection')
$selectionIndex = $text.IndexOf('Assert-Selection')
$switchIndex = $text.IndexOf('switch ($Action)')
Check 'selection validated before action switch' ($selectionIndex -ge 0 -and $switchIndex -ge 0 -and $selectionIndex -lt $switchIndex)
$adbCheckIndex = $text.IndexOf('Assert-Adb')
$deviceCheckIndex = $text.IndexOf('Assert-OnlyAuthorizedDevice')
$packageCheckIndex = $text.IndexOf('Assert-TargetPackage')
Check 'identity checks before action switch' ($adbCheckIndex -ge 0 -and $deviceCheckIndex -ge 0 -and $packageCheckIndex -ge 0 -and $packageCheckIndex -lt $switchIndex)
$assertSelectionBody = FunctionBody 'Assert-Selection'
Check 'selection rejects missing input' ($assertSelectionBody -match 'IsNullOrWhiteSpace')
Check 'selection rejects invalid input' ($assertSelectionBody -match 'ContainsKey')

$insert = FunctionBody 'Insert-FixtureItems'
Check 'insertion uses selected xml artifact only' ($insert -match 'SelectedFixture\.XmlArtifact')
Check 'insertion has no fixture-movie artifact literal' (-not ($insert -match 'fixture-movie\.xml\.txt'))
Check 'insertion has no fixture-tv artifact literal' (-not ($insert -match 'fixture-tv\.xml\.txt'))
Check 'insertion has no unselected fixture reference' (-not ($insert -match 'Unselected'))

$seed = CaseBody 'Seed'
Check 'seed writes only selected file' ($seed -match 'Write-FixtureFile\s+\$script:SelectedFixture\.File')
Check 'seed has no fixture file loop' (-not ($seed -match 'foreach\s*\(\$name\s+in'))
Check 'seed gated by selection before switch' ($text -match 'if \(\$Action -in @\(''Seed'', ''Verify'', ''Cleanup''\)\)\s*\{\s*Assert-Selection')

$seedStopIndex = $seed.IndexOf('Stop-App')
$seedAssertStoppedIndex = $seed.IndexOf('Assert-AppStopped')
Check 'seed stops app before asserting stopped' ($seedStopIndex -ge 0 -and $seedAssertStoppedIndex -ge 0 -and $seedStopIndex -lt $seedAssertStoppedIndex)
Check 'seed confirm before stop' ($seed.IndexOf('Assert-MutationConfirmation') -lt $seedStopIndex)
Check 'seed selection validation before stop' ($seed.IndexOf('Assert-SelectedFixture') -lt $seedStopIndex)
Check 'seed baseline validation before stop' ($seed.IndexOf('Assert-BaselineUnchanged') -lt $seedStopIndex)

$cleanup = CaseBody 'Cleanup'
Check 'cleanup deletes only selected file' (($cleanup -match 'rm\s+-f\s+\$DownloadsRel/\$\(') -and ($cleanup -match 'SelectedFixture\.File'))
Check 'cleanup has no fixture file loop' (-not ($cleanup -match 'foreach\s*\(\$name\s+in'))
Check 'cleanup retains byte-exact restore' ($cleanup -match 'Assert-BaselineRestoredByteExact')
$cleanupStopIndex = $cleanup.IndexOf('Stop-App')
$cleanupAssertStoppedIndex = $cleanup.IndexOf('Assert-AppStopped')
Check 'cleanup stops app before asserting stopped' ($cleanupStopIndex -ge 0 -and $cleanupAssertStoppedIndex -ge 0 -and $cleanupStopIndex -lt $cleanupAssertStoppedIndex)

$restore = CaseBody 'Restore'
$restoreStopIndex = $restore.IndexOf('Stop-App')
$restoreAssertStoppedIndex = $restore.IndexOf('Assert-AppStopped')
Check 'restore stops app before asserting stopped' ($restoreStopIndex -ge 0 -and $restoreAssertStoppedIndex -ge 0 -and $restoreStopIndex -lt $restoreAssertStoppedIndex)

$stopAppBody = FunctionBody 'Stop-App'
$assertStoppedBody = FunctionBody 'Assert-AppStopped'
Check 'package constant is authorized only' ($text -match '\$Package\s*=\s*''com\.cineflow\.app''')
Check 'stop targets authorized package only' ($stopAppBody -match 'am force-stop \$Package')
Check 'stopped assertion targets authorized package only' ($assertStoppedBody -match 'pidof \$Package')
Check 'no other package in stop path' (-not (($stopAppBody + $assertStoppedBody) -match 'com\.[a-zA-Z0-9.]+'))
$assertStoppedCodeOnly = (($assertStoppedBody -split "`r?`n" | Where-Object { $_ -notmatch '^\s*#' }) -join "`n")
Check 'stopped assertion avoids generic ADB failure helper' (-not ($assertStoppedCodeOnly -match 'Get-AdbOutput'))
Check 'Get-AdbOutput nonzero handling unchanged' ($text -match 'if \(\$code -ne 0\) \{ Fail')

# Exercise the harness's own pure classifier with representative pidof results.
$classifierBody = FunctionBody 'Assert-PidofStoppedState'
Check 'pidof classifier exists in harness' ($classifierBody -ne '')
if ($classifierBody -ne '') {
    Invoke-Expression $classifierBody
    function Expect-Pidof([string]$name, [int]$code, [string]$output, [bool]$shouldFail) {
        $didFail = $false
        try { Assert-PidofStoppedState $code $output } catch { $didFail = $true }
        Check $name ($didFail -eq $shouldFail)
    }
    Expect-Pidof 'pidof exit1 empty accepted as stopped' 1 '' $false
    Expect-Pidof 'pidof exit0 valid pid rejected as running' 0 '1234' $true
    Expect-Pidof 'pidof exit1 with output rejected' 1 '1234' $true
    Expect-Pidof 'pidof unexpected exit2 rejected' 2 '' $true
    Expect-Pidof 'pidof exit0 empty output rejected' 0 '' $true
    Expect-Pidof 'pidof exit0 malformed output rejected' 0 'not-a-pid' $true
}

$verify = FunctionBody 'Read-BackAndVerify'
Check 'verify checks selected id' ($verify -match 'SelectedFixture\.Id')
Check 'verify checks selected file' ($verify -match 'SelectedFixture\.File')
Check 'verify asserts unselected fixture absent' ($verify -match 'Unselected')

Check 'explicit confirmation retained' ($text -match 'Assert-MutationConfirmation')
Check 'baseline hash retained' ($text -match 'baseline\.sha256')
Check 'collision guard retained' ($text -match 'Assert-NoFixtureIds')
Check 'recovery marker check retained' ($text -match 'MarkerKey')
$codeOnly = (($text -split "`r?`n" | Where-Object { $_ -notmatch '^\s*#' }) -join "`n")
Check 'no gradle/instrumentation' (-not ($codeOnly -match 'gradle|instrument'))
Check 'no install/uninstall/pm clear' (-not ($codeOnly -match 'install|uninstall|pm clear'))

if ($failures.Count -gt 0) {
    Write-Host "STATIC_TESTS_FAILED count=$($failures.Count)"
    exit 1
}
Write-Host 'STATIC_TESTS_PASSED'
