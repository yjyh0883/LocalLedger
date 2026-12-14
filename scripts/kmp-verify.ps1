param(
    [ValidateSet('fast', 'ui', 'android', 'full')]
    [string]$Mode = 'fast',
    [string]$TestFilter = '',
    [int]$MaxErrorLines = 50
)

$ErrorActionPreference = 'Stop'

$repoRoot = Split-Path -Parent $PSScriptRoot
$logDir = Join-Path $repoRoot 'build\logs'
if (-not (Test-Path $logDir)) {
    New-Item -ItemType Directory -Path $logDir -Force | Out-Null
}

$logRelPath = "build/logs/last-verify-$Mode.log"
$logFile = Join-Path $logDir "last-verify-$Mode.log"

$tasks = switch ($Mode) {
    'fast'    { @(':shared:jvmTest') }
    'ui'      { @(':shared:compileKotlinJvm', ':shared:compileDebugKotlinAndroid') }
    'android' { @(':androidApp:compileDebugKotlin', ':androidApp:assembleDebug') }
    'full'    { @(':shared:jvmTest', ':shared:compileDebugKotlinAndroid', ':androidApp:assembleDebug') }
}

$gradleArgs = @()
$gradleArgs += $tasks
if ($Mode -eq 'fast' -and -not [string]::IsNullOrWhiteSpace($TestFilter)) {
    $gradleArgs += '--tests'
    $gradleArgs += $TestFilter
}
$gradleArgs += '--console=plain'
$gradleArgs += '--warning-mode=none'

$quotedArgs = $gradleArgs | ForEach-Object {
    if ($_ -match '[\s"]') {
        '"' + ($_ -replace '"', '\"') + '"'
    } else {
        $_
    }
}
$argStr = $quotedArgs -join ' '

$stopwatch = [System.Diagnostics.Stopwatch]::StartNew()
Push-Location $repoRoot
try {
    cmd.exe /d /c ".\gradlew.bat $argStr > `"$logFile`" 2>&1"
    $exitCode = $LASTEXITCODE
} finally {
    Pop-Location
}
$stopwatch.Stop()
$durationSec = [math]::Round($stopwatch.Elapsed.TotalSeconds, 1)

$lines = @()
if (Test-Path $logFile) {
    $lines = Get-Content -Path $logFile -Encoding UTF8 -ErrorAction SilentlyContinue
}
$taskCount = ($lines | Where-Object { $_ -match '^> Task :' }).Count

if ($exitCode -eq 0) {
    Write-Output "[kmp-verify] PASS | mode=$Mode | duration=${durationSec}s | tasks=$taskCount"
    Write-Output "[kmp-verify] Log: $logRelPath"
    exit 0
}

Write-Output "[kmp-verify] FAIL | mode=$Mode | exit=$exitCode | duration=${durationSec}s | tasks=$taskCount"

$errorRegex = '^(e: |w: .*error|> Task .* FAILED|FAILURE:|\* What went wrong:|Execution failed for task)|FAILED$|AssertionError|Exception:|Caused by:|Unresolved reference|Type mismatch|^e: file:///'
$matched = New-Object System.Collections.Generic.List[string]
$seen = New-Object System.Collections.Generic.HashSet[string]

foreach ($line in $lines) {
    $trimmed = $line.TrimEnd()
    if ([string]::IsNullOrWhiteSpace($trimmed)) { continue }
    if ($trimmed -match $errorRegex) {
        if ($seen.Add($trimmed)) {
            $matched.Add($trimmed)
            if ($matched.Count -ge $MaxErrorLines) { break }
        }
    }
}

if ($matched.Count -gt 0) {
    Write-Output "--- Error Summary (max $MaxErrorLines lines) ---"
    foreach ($m in $matched) {
        Write-Output $m
    }
} else {
    Write-Output "--- Tail Log (last 30 non-empty lines) ---"
    $tailLines = $lines | Where-Object { -not [string]::IsNullOrWhiteSpace($_) } | Select-Object -Last 30
    foreach ($t in $tailLines) {
        Write-Output $t
    }
}

Write-Output "Full log: $logRelPath"
exit $exitCode
