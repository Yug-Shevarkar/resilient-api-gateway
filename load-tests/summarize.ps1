param(
    [string]$ResultsDir = "load-tests\results",
    [string]$Out = "docs\benchmarks.md"
)

function Read-Result($name) {
    $path = Join-Path $ResultsDir $name
    if (Test-Path $path) { return Get-Content $path -Raw }
    return $null
}

function Get-Trend($text, $metric) {
    if (-not $text) { return $null }
    $pattern = [regex]::Escape($metric) + '[\s\.]*:\s*avg=(\S+)\s+med=(\S+)\s+p\(90\)=(\S+)\s+p\(95\)=(\S+)\s+p\(99\)=(\S+)\s+max=(\S+)'
    $m = [regex]::Match($text, $pattern)
    if (-not $m.Success) { return $null }
    return [pscustomobject]@{ Avg = $m.Groups[1].Value; Med = $m.Groups[2].Value; P90 = $m.Groups[3].Value; P95 = $m.Groups[4].Value; P99 = $m.Groups[5].Value; Max = $m.Groups[6].Value }
}

function Get-Counter($text, $metric) {
    if (-not $text) { return $null }
    $m = [regex]::Match($text, [regex]::Escape($metric) + '[\s\.]*:\s*(\d+)')
    if ($m.Success) { return [int]$m.Groups[1].Value }
    return $null
}

$cpu = Get-CimInstance Win32_Processor | Select-Object -First 1
$ram = [math]::Round((Get-CimInstance Win32_ComputerSystem).TotalPhysicalMemory / 1GB, 1)
try { $k6v = (k6 version) -join " " } catch { $k6v = "unknown" }

$md = @()
$md += "# Benchmarks"
$md += ""
$md += "Generated on $(Get-Date -Format yyyy-MM-dd) from the k6 output files in load-tests/results."
$md += ""
$md += "## Setup"
$md += ""
$md += "- Machine: $($cpu.Name.Trim()), $($cpu.NumberOfCores) cores / $($cpu.NumberOfLogicalProcessors) threads, $ram GB RAM (Windows laptop)"
$md += "- Tool: $k6v"
$md += "- Gateway: single instance run from the jar (-Xms512m -Xmx512m), access log disabled"
$md += "- Gateway, k6, PostgreSQL, Redis, Prometheus/Grafana and the dummy upstream (service-a) all ran on the same machine"
$md += "- Steady load: 50 virtual users for 30 s after a 15 s warm-up run"
$md += "- Upstream: service-a /hello (trivial JSON), clients with a very high rate limit unless stated"
$md += ""
$md += "Because everything shares one machine, these numbers show relative behaviour and gateway overhead, not production capacity."
$md += ""
$md += "## Throughput and latency"
$md += ""
$md += "| Scenario | Requests/s | Avg | Median | p95 | p99 | Max | Failed |"
$md += "|---|---|---|---|---|---|---|---|"

$rows = @(
    @("Direct to service-a (baseline)", "01-direct.txt"),
    @("Through gateway, no auth", "02-gateway-noauth.txt"),
    @("Through gateway, API-key auth", "03-gateway-apikey.txt"),
    @("Through gateway, Redis cache (hits)", "04-gateway-cached.txt"),
    @("Through gateway, Redis stopped (fail-open)", "07-redis-down.txt")
)
foreach ($r in $rows) {
    $text = Read-Result $r[1]
    $lat = Get-Trend $text "http_req_duration"
    $reqs = $null; $fail = $null
    if ($text) {
        $reqs = [regex]::Match($text, 'http_reqs[\s\.]*:\s*(\d+)\s+([\d\.]+)/s')
        $fail = [regex]::Match($text, 'http_req_failed[\s\.]*:\s*([\d\.]+)%')
    }
    if ($lat -and $reqs -and $reqs.Success) {
        $failed = "n/a"
        if ($fail -and $fail.Success) { $failed = "$($fail.Groups[1].Value)%" }
        $md += "| $($r[0]) | $($reqs.Groups[2].Value) | $($lat.Avg) | $($lat.Med) | $($lat.P95) | $($lat.P99) | $($lat.Max) | $failed |"
    } else {
        $md += "| $($r[0]) | not run or not parsed | | | | | | |"
    }
}

$md += ""
$md += "## Rate limiter accuracy"
$md += ""
$rl = Read-Result "05-ratelimit.txt"
$allowed = Get-Counter $rl "rl_allowed"
$limited = Get-Counter $rl "rl_limited"
if ($allowed -ne $null -and $limited -ne $null) {
    $expected = 50 + 50 * 20
    $pct = [math]::Round(100.0 * $allowed / $expected, 1)
    $md += "A client limited to 50 requests/s (burst 50) was hit with 200 requests/s for 20 s."
    $md += ""
    $md += "- Allowed: $allowed, rejected with 429: $limited"
    $md += "- Theoretical maximum: burst 50 + 50/s x 20 s = $expected"
    $md += "- Allowed was $pct% of that maximum"
} else {
    $md += "Not run or not parsed."
}

$md += ""
$md += "## Failure demo (upstream stopped and restarted)"
$md += ""
$fd = Read-Result "06-failure-demo.txt"
$ok = Get-Counter $fd "resp_ok"
$fb = Get-Counter $fd "resp_fallback"
$ot = Get-Counter $fd "resp_other"
$lok = Get-Trend $fd "latency_ok"
$lfb = Get-Trend $fd "latency_fallback"
if ($ok -ne $null) {
    $md += "Constant 40 requests/s for 150 s; service-a was stopped for about 50 s in the middle."
    $md += ""
    $md += "- 200 responses: $ok"
    $md += "- 503 fallback responses: $fb"
    $md += "- other responses: $ot"
    if ($lok) { $md += "- latency of 200 responses: median $($lok.Med), p95 $($lok.P95), max $($lok.Max)" }
    if ($lfb) { $md += "- latency of fallback responses: median $($lfb.Med), p95 $($lfb.P95), max $($lfb.Max)" }
} else {
    $md += "Not run or not parsed."
}
$md += ""
$md += "Raw k6 output is in load-tests/results."

[System.IO.File]::WriteAllText("$PWD\$Out", (($md -join "`n") + "`n"), (New-Object System.Text.UTF8Encoding($false)))
Write-Host "Wrote $Out"