param(
    [string]$AdbPath = "adb",
    [ValidateRange(1, 240)]
    [int]$DurationMinutes = 10,
    [ValidateRange(5, 60)]
    [int]$SampleIntervalSeconds = 15,
    [string]$PhaseLabel = "monitoring",
    [string]$OutputDirectory = ""
)

$ErrorActionPreference = "Stop"
$packageName = "com.example.dms"
if ([string]::IsNullOrWhiteSpace($OutputDirectory)) {
    $OutputDirectory = Join-Path $PSScriptRoot "..\build\performance"
}
$runId = Get-Date -Format "yyyyMMddTHHmmss"
$runDirectory = Join-Path $OutputDirectory "${runId}_${PhaseLabel}"
New-Item -ItemType Directory -Path $runDirectory -Force | Out-Null
$runStopwatch = [System.Diagnostics.Stopwatch]::StartNew()

function Invoke-Adb {
    $arguments = @($args)
    $result = & $AdbPath @arguments 2>&1
    if ($LASTEXITCODE -ne 0) {
        throw "adb failed: $($arguments -join ' ')`n$result"
    }
    return $result
}

function Read-Property([string]$Name) {
    return (Invoke-Adb shell getprop $Name | Select-Object -First 1).Trim()
}

function Match-Number([string[]]$Text, [string]$Pattern) {
    $joined = $Text -join "`n"
    $match = [regex]::Match($joined, $Pattern, [System.Text.RegularExpressions.RegexOptions]::Multiline)
    if ($match.Success) { return [double]$match.Groups[1].Value }
    return $null
}

$connected = Invoke-Adb devices
if (($connected | Select-String -Pattern "\tdevice$").Count -ne 1) {
    throw "Exactly one authorized Android device must be connected."
}

Invoke-Adb logcat -c | Out-Null
Invoke-Adb shell am start -n "${packageName}/.MainActivity" | Out-Null

$metadata = [ordered]@{
    run_id = $runId
    phase = $PhaseLabel
    device_manufacturer = Read-Property "ro.product.manufacturer"
    device_model = Read-Property "ro.product.model"
    android_release = Read-Property "ro.build.version.release"
    android_sdk = Read-Property "ro.build.version.sdk"
    duration_minutes = $DurationMinutes
    sample_interval_seconds = $SampleIntervalSeconds
    started_utc = (Get-Date).ToUniversalTime().ToString("o")
}
$metadata.GetEnumerator() | ForEach-Object { "$($_.Key)=$($_.Value)" } |
    Set-Content -LiteralPath (Join-Path $runDirectory "metadata.txt") -Encoding UTF8

$deadline = (Get-Date).AddMinutes($DurationMinutes)
$samples = [System.Collections.Generic.List[object]]::new()
while ((Get-Date) -lt $deadline) {
    $pidText = (Invoke-Adb shell pidof $packageName | Select-Object -First 1).Trim()
    $memInfo = Invoke-Adb shell dumpsys meminfo $packageName
    $topInfo = Invoke-Adb shell top -b -n 1 -p $pidText
    $batteryInfo = Invoke-Adb shell dumpsys battery
    $activityInfo = Invoke-Adb shell dumpsys activity activities

    $cpuLine = $topInfo | Where-Object { $_ -match "^\s*$pidText\s" } | Select-Object -First 1
    $cpuColumns = if ($null -eq $cpuLine) { @() } else { @($cpuLine.Trim() -split "\s+") }
    $cpuPercent = if ($cpuColumns.Count -gt 8) { [double]$cpuColumns[8] } else { $null }
    $totalPssKb = Match-Number $memInfo "^\s*TOTAL PSS:\s*([0-9]+)"
    if ($null -eq $totalPssKb) {
        $totalPssKb = Match-Number $memInfo "^\s*TOTAL\s+([0-9]+)"
    }
    $batteryTemperatureTenths = Match-Number $batteryInfo "^\s*temperature:\s*([0-9]+)"

    $samples.Add([pscustomobject]@{
        timestamp_utc = (Get-Date).ToUniversalTime().ToString("o")
        elapsed_seconds = [math]::Round($runStopwatch.Elapsed.TotalSeconds, 1)
        pid = $pidText
        dms_foreground = [bool](($activityInfo -join "`n") -match "topResumedActivity=.*$([regex]::Escape($packageName))")
        process_cpu_percent = $cpuPercent
        total_pss_mb = if ($null -eq $totalPssKb) { $null } else { [math]::Round($totalPssKb / 1024.0, 2) }
        battery_percent = Match-Number $batteryInfo "^\s*level:\s*([0-9]+)"
        battery_temperature_c = if ($null -eq $batteryTemperatureTenths) { $null } else { [math]::Round($batteryTemperatureTenths / 10.0, 1) }
        battery_status_code = Match-Number $batteryInfo "^\s*status:\s*([0-9]+)"
        plugged_code = Match-Number $batteryInfo "^\s*plugged:\s*([0-9]+)"
    })
    Start-Sleep -Seconds $SampleIntervalSeconds
}

$samples | Export-Csv -LiteralPath (Join-Path $runDirectory "external_samples.csv") -NoTypeInformation -Encoding UTF8
Invoke-Adb logcat -d -v epoch -s "DmsPerformance:I" "*:S" |
    Set-Content -LiteralPath (Join-Path $runDirectory "app_performance.log") -Encoding UTF8
Invoke-Adb shell dumpsys battery |
    Set-Content -LiteralPath (Join-Path $runDirectory "battery_final.txt") -Encoding UTF8
Invoke-Adb shell dumpsys thermalservice |
    Set-Content -LiteralPath (Join-Path $runDirectory "thermal_final.txt") -Encoding UTF8

Write-Output "Performance probe completed: $runDirectory"
