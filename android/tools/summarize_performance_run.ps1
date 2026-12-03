param(
    [Parameter(Mandatory = $true)]
    [string]$RunDirectory
)

$ErrorActionPreference = "Stop"
$logPath = Join-Path $RunDirectory "app_performance.log"
$externalPath = Join-Path $RunDirectory "external_samples.csv"
if (-not (Test-Path -LiteralPath $logPath)) {
    throw "Missing app performance log: $logPath"
}

function Convert-ToNullableDouble([string]$Value) {
    if ([string]::IsNullOrWhiteSpace($Value) -or $Value -eq "null") { return $null }
    $parsed = 0.0
    if ([double]::TryParse(
        $Value,
        [System.Globalization.NumberStyles]::Float,
        [System.Globalization.CultureInfo]::InvariantCulture,
        [ref]$parsed
    )) { return $parsed }
    return $null
}

function Get-Percentile([object[]]$Values, [double]$Percentile) {
    $valid = @($Values | Where-Object { $null -ne $_ } | ForEach-Object { [double]$_ } | Sort-Object)
    if ($valid.Count -eq 0) { return $null }
    $index = [math]::Ceiling(($Percentile / 100.0) * $valid.Count) - 1
    $index = [math]::Max(0, [math]::Min($index, $valid.Count - 1))
    return [double]$valid[$index]
}

function Get-Median([object[]]$Values) {
    $valid = @($Values | Where-Object { $null -ne $_ } | ForEach-Object { [double]$_ } | Sort-Object)
    if ($valid.Count -eq 0) { return $null }
    $middle = [math]::Floor($valid.Count / 2)
    if ($valid.Count % 2 -eq 1) { return [double]$valid[$middle] }
    return ([double]$valid[$middle - 1] + [double]$valid[$middle]) / 2.0
}

function Format-Value($Value) {
    if ($null -eq $Value) { return "n/a" }
    return ([double]$Value).ToString("0.00", [System.Globalization.CultureInfo]::InvariantCulture)
}

$records = [System.Collections.Generic.List[object]]::new()
foreach ($line in Get-Content -LiteralPath $logPath) {
    $payloadMatch = [regex]::Match($line, "DmsPerformance:\s*(.+)$")
    if (-not $payloadMatch.Success) { continue }
    $values = @{}
    foreach ($token in $payloadMatch.Groups[1].Value -split "\s+") {
        $pair = $token -split "=", 2
        if ($pair.Count -eq 2) { $values[$pair[0]] = $pair[1] }
    }
    $records.Add([pscustomobject]@{
        capture_fps = Convert-ToNullableDouble $values["capture_fps"]
        analyzed_fps = Convert-ToNullableDouble $values["analyzed_fps"]
        inference_ms = Convert-ToNullableDouble $values["inference_ms"]
        processing_ms = Convert-ToNullableDouble $values["processing_ms"]
        decision_ms = Convert-ToNullableDouble $values["decision_ms"]
        pss_mb = Convert-ToNullableDouble $values["pss_mb"]
        native_heap_mb = Convert-ToNullableDouble $values["native_heap_mb"]
        cpu_pct = Convert-ToNullableDouble $values["cpu_pct"]
        battery_pct = Convert-ToNullableDouble $values["battery_pct"]
        skipped_estimate = Convert-ToNullableDouble $values["skipped_estimate"]
        frames_analyzed = Convert-ToNullableDouble $values["frames_analyzed"]
        thermal = $values["thermal"]
        charging = $values["charging"]
    })
}
if ($records.Count -eq 0) {
    throw "No DmsPerformance records were found in $logPath"
}

$thirdSize = [math]::Max(1, [math]::Floor($records.Count / 3))
$segments = [ordered]@{
    beginning = @($records | Select-Object -First $thirdSize)
    middle = @($records | Select-Object -Skip $thirdSize -First $thirdSize)
    end = @($records | Select-Object -Last $thirdSize)
    whole_run = @($records)
}
$metricNames = @(
    "capture_fps",
    "analyzed_fps",
    "inference_ms",
    "processing_ms",
    "decision_ms",
    "pss_mb",
    "native_heap_mb",
    "cpu_pct"
)
$summaryRows = [System.Collections.Generic.List[object]]::new()
foreach ($segment in $segments.GetEnumerator()) {
    foreach ($metric in $metricNames) {
        $metricValues = @($segment.Value | ForEach-Object { $_.$metric })
        $summaryRows.Add([pscustomobject]@{
            segment = $segment.Key
            metric = $metric
            samples = @($metricValues | Where-Object { $null -ne $_ }).Count
            median = Get-Median $metricValues
            p95 = Get-Percentile $metricValues 95
        })
    }
}
$summaryRows | Export-Csv -LiteralPath (Join-Path $RunDirectory "metric_summary.csv") -NoTypeInformation -Encoding UTF8

$external = if (Test-Path -LiteralPath $externalPath) { @(Import-Csv -LiteralPath $externalPath) } else { @() }
$initialExternal = $external | Select-Object -First 1
$finalExternal = $external | Select-Object -Last 1
$wholeRows = @($summaryRows | Where-Object { $_.segment -eq "whole_run" })
$thermalCounts = $records | Group-Object thermal | Sort-Object Name

$markdown = [System.Collections.Generic.List[string]]::new()
$markdown.Add("# Performance run summary")
$markdown.Add("")
$markdown.Add("DmsPerformance samples: $($records.Count)")
if ($external.Count -gt 0) {
    $markdown.Add("External samples: $($external.Count)")
    $markdown.Add("Battery: $($initialExternal.battery_percent)% to $($finalExternal.battery_percent)%")
    $markdown.Add("Battery temperature: $($initialExternal.battery_temperature_c) C to $($finalExternal.battery_temperature_c) C")
}
$markdown.Add("")
$markdown.Add("## Whole-run sampled metrics")
$markdown.Add("")
$markdown.Add("| Metric | Median | Sampled p95 | Samples |")
$markdown.Add("|---|---:|---:|---:|")
foreach ($row in $wholeRows) {
    $markdown.Add("| $($row.metric) | $(Format-Value $row.median) | $(Format-Value $row.p95) | $($row.samples) |")
}
$markdown.Add("")
$markdown.Add("## Thermal observations")
$markdown.Add("")
foreach ($thermal in $thermalCounts) {
    $markdown.Add("- $($thermal.Name): $($thermal.Count) samples")
}
$markdown.Add("")
$markdown.Add("The p95 values are percentiles of the five-second in-app diagnostic samples, not every processed frame.")
$markdown | Set-Content -LiteralPath (Join-Path $RunDirectory "run_summary.md") -Encoding UTF8

Write-Output "Performance summary created: $(Join-Path $RunDirectory 'run_summary.md')"
