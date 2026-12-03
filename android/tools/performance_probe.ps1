param(
    [string]$AdbPath = "adb",
    [string]$DeviceSerial = "",
    [string]$PackageName = "com.example.dms",
    [string]$ActivityName = "com.example.dms.MainActivity",
    [ValidateRange(1, 240)]
    [int]$DurationMinutes = 10,
    [ValidateRange(5, 60)]
    [int]$SampleIntervalSeconds = 15,
    [string]$PhaseLabel = "monitoring",
    [string]$OutputDirectory = "",
    [switch]$RequireUnplugged,
    [ValidateSet("NONE", "LIGHT", "MODERATE", "SEVERE", "CRITICAL", "EMERGENCY", "SHUTDOWN")]
    [string]$MaximumInitialThermalStatus = "MODERATE",
    [ValidateSet("SEVERE", "CRITICAL", "EMERGENCY", "SHUTDOWN")]
    [string]$AbortAtThermalStatus = "CRITICAL",
    [ValidateRange(10, 300)]
    [int]$MonitoringReadyTimeoutSeconds = 120,
    [string]$TestNotes = ""
)

$ErrorActionPreference = "Stop"
$thermalLevels = [ordered]@{
    NONE = 0
    LIGHT = 1
    MODERATE = 2
    SEVERE = 3
    CRITICAL = 4
    EMERGENCY = 5
    SHUTDOWN = 6
}

if ([string]::IsNullOrWhiteSpace($OutputDirectory)) {
    $OutputDirectory = Join-Path $PSScriptRoot "..\build\performance"
}
$runId = Get-Date -Format "yyyyMMddTHHmmss"
$runDirectory = Join-Path $OutputDirectory "${runId}_${PhaseLabel}"

function Invoke-Adb {
    $adbArguments = [System.Collections.Generic.List[string]]::new()
    if (-not [string]::IsNullOrWhiteSpace($DeviceSerial)) {
        $adbArguments.Add("-s")
        $adbArguments.Add($DeviceSerial)
    }
    foreach ($argument in @($args)) {
        $adbArguments.Add([string]$argument)
    }
    $result = & $AdbPath @adbArguments 2>&1
    if ($LASTEXITCODE -ne 0) {
        throw "adb failed: $($adbArguments -join ' ')`n$result"
    }
    return @($result)
}

function Read-Property([string]$Name) {
    return (Invoke-Adb shell getprop $Name | Select-Object -First 1).Trim()
}

function Match-Number([string[]]$Text, [string]$Pattern) {
    $joined = $Text -join "`n"
    $match = [regex]::Match(
        $joined,
        $Pattern,
        [System.Text.RegularExpressions.RegexOptions]::Multiline
    )
    if ($match.Success) { return [double]$match.Groups[1].Value }
    return $null
}

function Match-Boolean([string[]]$Text, [string]$Pattern) {
    $joined = $Text -join "`n"
    $match = [regex]::Match(
        $joined,
        $Pattern,
        [System.Text.RegularExpressions.RegexOptions]::IgnoreCase -bor
            [System.Text.RegularExpressions.RegexOptions]::Multiline
    )
    if (-not $match.Success) { return $null }
    return $match.Groups[1].Value -ieq "true"
}

function Get-ThermalSnapshot {
    $thermalInfo = Invoke-Adb shell dumpsys thermalservice
    $statusCode = Match-Number $thermalInfo "^Thermal Status:\s*([0-9]+)"
    $statusName = "UNAVAILABLE"
    if ($null -ne $statusCode) {
        $match = $thermalLevels.GetEnumerator() |
            Where-Object { $_.Value -eq [int]$statusCode } |
            Select-Object -First 1
        if ($null -ne $match) { $statusName = $match.Key }
    }
    return [pscustomobject]@{
        code = if ($null -eq $statusCode) { $null } else { [int]$statusCode }
        name = $statusName
        raw = $thermalInfo
    }
}

function Get-BatterySnapshot {
    $batteryInfo = Invoke-Adb shell dumpsys battery
    $temperatureTenths = Match-Number $batteryInfo "^\s*temperature:\s*([0-9]+)"
    $acPowered = Match-Boolean $batteryInfo "^\s*AC powered:\s*(true|false)"
    $usbPowered = Match-Boolean $batteryInfo "^\s*USB powered:\s*(true|false)"
    $wirelessPowered = Match-Boolean $batteryInfo "^\s*Wireless powered:\s*(true|false)"
    $dockPowered = Match-Boolean $batteryInfo "^\s*Dock powered:\s*(true|false)"
    $powered = @($acPowered, $usbPowered, $wirelessPowered, $dockPowered) -contains $true
    return [pscustomobject]@{
        percent = Match-Number $batteryInfo "^\s*level:\s*([0-9]+)"
        temperature_c = if ($null -eq $temperatureTenths) {
            $null
        } else {
            [math]::Round($temperatureTenths / 10.0, 1)
        }
        status_code = Match-Number $batteryInfo "^\s*status:\s*([0-9]+)"
        ac_powered = $acPowered
        usb_powered = $usbPowered
        wireless_powered = $wirelessPowered
        dock_powered = $dockPowered
        powered = $powered
        raw = $batteryInfo
    }
}

function Get-ScreenSettings {
    $brightness = (Invoke-Adb shell settings get system screen_brightness | Select-Object -First 1).Trim()
    $brightnessMode = (Invoke-Adb shell settings get system screen_brightness_mode | Select-Object -First 1).Trim()
    return [pscustomobject]@{
        brightness = $brightness
        brightness_mode = $brightnessMode
    }
}

function Get-PackageVersion {
    $packageInfo = Invoke-Adb shell dumpsys package $PackageName
    $versionNameMatch = [regex]::Match($packageInfo -join "`n", "versionName=([^\s]+)")
    $versionCodeMatch = [regex]::Match($packageInfo -join "`n", "versionCode=([0-9]+)")
    return [pscustomobject]@{
        version_name = if ($versionNameMatch.Success) { $versionNameMatch.Groups[1].Value } else { "unknown" }
        version_code = if ($versionCodeMatch.Success) { $versionCodeMatch.Groups[1].Value } else { "unknown" }
    }
}

function Save-Metadata([System.Collections.IDictionary]$Metadata) {
    $Metadata.GetEnumerator() | ForEach-Object { "$($_.Key)=$($_.Value)" } |
        Set-Content -LiteralPath (Join-Path $runDirectory "metadata.txt") -Encoding UTF8
}

$connected = & $AdbPath devices 2>&1
if ($LASTEXITCODE -ne 0) {
    throw "Could not list Android devices.`n$connected"
}
$connectedDevices = @(
    $connected |
        Where-Object { $_ -match "\sdevice$" } |
        ForEach-Object { ($_ -split "\s+")[0] }
)
if ([string]::IsNullOrWhiteSpace($DeviceSerial)) {
    if ($connectedDevices.Count -ne 1) {
        throw "Exactly one authorized Android device must be connected, or provide -DeviceSerial."
    }
    $DeviceSerial = $connectedDevices[0]
} elseif ($connectedDevices -notcontains $DeviceSerial) {
    throw "The requested Android device '$DeviceSerial' is not connected and authorized."
}

$initialBattery = Get-BatterySnapshot
$initialThermal = Get-ThermalSnapshot
$screenSettings = Get-ScreenSettings
$packageVersion = Get-PackageVersion
$connectionType = if ($DeviceSerial -match ":") { "wireless_adb" } else { "usb_adb" }

if ($RequireUnplugged -and $initialBattery.powered) {
    throw "The benchmark requires an unplugged phone, but Android reports external power."
}
if ($initialThermal.name -eq "UNAVAILABLE") {
    throw "Android thermal status is unavailable; do not start a controlled cool-baseline run."
}
if ($initialThermal.code -gt $thermalLevels[$MaximumInitialThermalStatus]) {
    throw "Initial thermal status is $($initialThermal.name); required maximum is $MaximumInitialThermalStatus."
}

New-Item -ItemType Directory -Path $runDirectory -Force | Out-Null
Invoke-Adb logcat -c | Out-Null
Invoke-Adb shell am start -n "${PackageName}/${ActivityName}" | Out-Null

$readyDeadline = (Get-Date).AddSeconds($MonitoringReadyTimeoutSeconds)
$monitoringReady = $false
while ((Get-Date) -lt $readyDeadline -and -not $monitoringReady) {
    $performanceLog = Invoke-Adb logcat -d -s "DmsPerformance:I" "*:S"
    $monitoringReady = ($performanceLog -join "`n") -match "DmsPerformance:"
    if (-not $monitoringReady) { Start-Sleep -Seconds 2 }
}
if (-not $monitoringReady) {
    throw "No DmsPerformance sample appeared. Start monitoring in the app, then run the probe again."
}

$metadata = [ordered]@{
    run_id = $runId
    phase = $PhaseLabel
    device_manufacturer = Read-Property "ro.product.manufacturer"
    device_model = Read-Property "ro.product.model"
    android_release = Read-Property "ro.build.version.release"
    android_sdk = Read-Property "ro.build.version.sdk"
    package_name = $PackageName
    app_version_name = $packageVersion.version_name
    app_version_code = $packageVersion.version_code
    connection_type = $connectionType
    duration_minutes_requested = $DurationMinutes
    sample_interval_seconds = $SampleIntervalSeconds
    require_unplugged = [bool]$RequireUnplugged
    maximum_initial_thermal_status = $MaximumInitialThermalStatus
    abort_at_thermal_status = $AbortAtThermalStatus
    initial_thermal_status = $initialThermal.name
    initial_battery_percent = $initialBattery.percent
    initial_battery_temperature_c = $initialBattery.temperature_c
    initial_external_power = $initialBattery.powered
    screen_brightness = $screenSettings.brightness
    screen_brightness_mode = $screenSettings.brightness_mode
    test_notes = $TestNotes
    started_utc = (Get-Date).ToUniversalTime().ToString("o")
    stop_reason = "RUNNING"
    actual_duration_seconds = ""
}
Save-Metadata $metadata
$initialBattery.raw | Set-Content -LiteralPath (Join-Path $runDirectory "battery_initial.txt") -Encoding UTF8
$initialThermal.raw | Set-Content -LiteralPath (Join-Path $runDirectory "thermal_initial.txt") -Encoding UTF8

$runStopwatch = [System.Diagnostics.Stopwatch]::StartNew()
$deadline = (Get-Date).AddMinutes($DurationMinutes)
$samples = [System.Collections.Generic.List[object]]::new()
$stopReason = "COMPLETED"

try {
    while ((Get-Date) -lt $deadline) {
        $pidText = (Invoke-Adb shell pidof $PackageName | Select-Object -First 1).Trim()
        if ([string]::IsNullOrWhiteSpace($pidText)) {
            $stopReason = "APP_PROCESS_NOT_RUNNING"
            break
        }
        $memInfo = Invoke-Adb shell dumpsys meminfo $PackageName
        $topInfo = Invoke-Adb shell top -b -n 1 -p $pidText
        $activityInfo = Invoke-Adb shell dumpsys activity activities
        $battery = Get-BatterySnapshot
        $thermal = Get-ThermalSnapshot

        $cpuLine = $topInfo | Where-Object { $_ -match "^\s*$pidText\s" } | Select-Object -First 1
        $cpuColumns = if ($null -eq $cpuLine) { @() } else { @($cpuLine.Trim() -split "\s+") }
        $cpuPercent = if ($cpuColumns.Count -gt 8) { [double]$cpuColumns[8] } else { $null }
        $totalPssKb = Match-Number $memInfo "^\s*TOTAL PSS:\s*([0-9]+)"
        if ($null -eq $totalPssKb) {
            $totalPssKb = Match-Number $memInfo "^\s*TOTAL\s+([0-9]+)"
        }
        $foreground = [bool](
            ($activityInfo -join "`n") -match "topResumedActivity=.*$([regex]::Escape($PackageName))"
        )

        $samples.Add([pscustomobject]@{
            timestamp_utc = (Get-Date).ToUniversalTime().ToString("o")
            elapsed_seconds = [math]::Round($runStopwatch.Elapsed.TotalSeconds, 1)
            pid = $pidText
            dms_foreground = $foreground
            process_cpu_percent = $cpuPercent
            total_pss_mb = if ($null -eq $totalPssKb) { $null } else { [math]::Round($totalPssKb / 1024.0, 2) }
            battery_percent = $battery.percent
            battery_temperature_c = $battery.temperature_c
            battery_status_code = $battery.status_code
            external_power = $battery.powered
            thermal_status = $thermal.name
            thermal_status_code = $thermal.code
        })

        if (-not $foreground) {
            $stopReason = "DMS_NOT_FOREGROUND"
            break
        }
        if ($RequireUnplugged -and $battery.powered) {
            $stopReason = "EXTERNAL_POWER_DETECTED"
            break
        }
        if ($null -ne $thermal.code -and $thermal.code -ge $thermalLevels[$AbortAtThermalStatus]) {
            $stopReason = "THERMAL_$($thermal.name)"
            break
        }
        Start-Sleep -Seconds $SampleIntervalSeconds
    }
} catch {
    $stopReason = "PROBE_ERROR"
    $_ | Out-String | Set-Content -LiteralPath (Join-Path $runDirectory "probe_error.txt") -Encoding UTF8
} finally {
    $runStopwatch.Stop()
    $samples | Export-Csv -LiteralPath (Join-Path $runDirectory "external_samples.csv") -NoTypeInformation -Encoding UTF8
    try {
        Invoke-Adb logcat -d -v epoch -s "DmsPerformance:I" "*:S" |
            Set-Content -LiteralPath (Join-Path $runDirectory "app_performance.log") -Encoding UTF8
        (Get-BatterySnapshot).raw |
            Set-Content -LiteralPath (Join-Path $runDirectory "battery_final.txt") -Encoding UTF8
        (Get-ThermalSnapshot).raw |
            Set-Content -LiteralPath (Join-Path $runDirectory "thermal_final.txt") -Encoding UTF8
    } catch {
        $_ | Out-String | Set-Content -LiteralPath (Join-Path $runDirectory "final_collection_error.txt") -Encoding UTF8
    }
    $metadata.stop_reason = $stopReason
    $metadata.actual_duration_seconds = [math]::Round($runStopwatch.Elapsed.TotalSeconds, 1)
    Save-Metadata $metadata
}

$summaryScript = Join-Path $PSScriptRoot "summarize_performance_run.ps1"
if (Test-Path -LiteralPath $summaryScript) {
    & $summaryScript -RunDirectory $runDirectory
}

Write-Output "Performance probe completed: $runDirectory"
Write-Output "Stop reason: $stopReason"
if ($stopReason -ne "COMPLETED") {
    Write-Warning "The requested duration was not completed. Review metadata.txt and the saved diagnostics."
}
