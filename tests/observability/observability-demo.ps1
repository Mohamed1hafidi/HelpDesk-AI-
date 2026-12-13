# Phase 9 / observability demo (PowerShell)
#
# Requires the core images to be built first:
#   docker compose --profile core --profile observability build
#
# Boots the core stack + Prometheus/Loki/Tempo/OTel Collector/Grafana/Alloy,
# generates traffic through the gateway, then asserts metrics, logs and traces.

param(
    [switch]$Down,
    [string]$EnvFile = ".env"
)

$ErrorActionPreference = "Stop"
$repoRoot = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
Push-Location $repoRoot
try {
    function Invoke-Compose([string[]]$arguments) {
        $previous = $ErrorActionPreference
        $ErrorActionPreference = "Continue"
        try {
            & docker @compose @arguments 2>&1 | ForEach-Object { Write-Host $_ }
            $code = $LASTEXITCODE
        } finally {
            $ErrorActionPreference = $previous
        }
        if ($code -ne 0) { throw "docker compose $($arguments -join ' ') failed (exit $code)" }
    }

    function Wait-Http([string]$Url, [int]$Seconds = 180) {
        for ($i = 0; $i -lt $Seconds; $i++) {
            try {
                Invoke-WebRequest -UseBasicParsing -Uri $Url -TimeoutSec 3 *> $null
                return
            } catch {
                Start-Sleep -Seconds 1
            }
        }
        throw "endpoint did not become ready: $Url"
    }

    $compose = @("compose", "--profile", "core", "--profile", "observability")
    if (Test-Path $EnvFile) { $compose += @("--env-file", $EnvFile) }

    $grafanaUser = $env:GRAFANA_ADMIN_USER; if (-not $grafanaUser) { $grafanaUser = "admin" }
    $grafanaPassword = $env:GRAFANA_ADMIN_PASSWORD
    if (-not $grafanaPassword) {
        $grafanaPassword = "local_dev_only_grafana_password"
        if (Test-Path $EnvFile) {
            $line = Get-Content $EnvFile | Where-Object { $_ -match "^\s*GRAFANA_ADMIN_PASSWORD\s*=" } | Select-Object -First 1
            if ($line) { $grafanaPassword = ($line -split "=", 2)[1].Trim() }
        }
    }

    Write-Host "== 1. Starting core + observability ==" -ForegroundColor Cyan
    $services = @(
        "postgres", "redis", "rabbitmq", "mailpit",
        "helpdesk-core", "notification-service", "api-gateway",
        "prometheus", "loki", "tempo", "otel-collector", "grafana", "alloy"
    )
    Invoke-Compose (@("up", "-d") + $services)

    Write-Host "== 2. Waiting for components ==" -ForegroundColor Cyan
    Wait-Http "http://localhost:8082/actuator/health/readiness"
    Wait-Http "http://localhost:8081/actuator/health/readiness"
    Wait-Http "http://localhost:9090/-/ready"
    Wait-Http "http://localhost:3100/ready"
    Wait-Http "http://localhost:3200/ready"
    Wait-Http "http://localhost:3001/api/health"
    Write-Host "   core, gateway, Prometheus, Loki, Tempo and Grafana are ready"

    Write-Host "== 3. Generating traffic through the gateway ==" -ForegroundColor Cyan
    $email = "observability.demo@helpdesk.local"
    $password = "Observability123!"
    $body = @{ email = $email; password = $password; fullName = "Observability Demo" } | ConvertTo-Json
    try {
        $auth = Invoke-RestMethod -Method Post -Uri "http://localhost:8081/api/auth/register" `
            -ContentType "application/json" -Body $body
    } catch {
        $loginBody = @{ email = $email; password = $password } | ConvertTo-Json
        $auth = Invoke-RestMethod -Method Post -Uri "http://localhost:8081/api/auth/login" `
            -ContentType "application/json" -Body $loginBody
    }
    $headers = @{ Authorization = "Bearer $($auth.accessToken)" }
    $categories = Invoke-RestMethod -Uri "http://localhost:8081/api/categories" -Headers $headers
    Write-Host "   authenticated $email, fetched $($categories.Count) categories"

    Write-Host "== 4. Prometheus targets ==" -ForegroundColor Cyan
    $deadline = (Get-Date).AddSeconds(60)
    $targets = $null
    do {
        Start-Sleep -Seconds 2
        $targets = Invoke-RestMethod "http://localhost:9090/api/v1/targets?state=active"
        $upJobs = @($targets.data.activeTargets | Where-Object { $_.health -eq "up" } |
            ForEach-Object { $_.labels.job } | Sort-Object -Unique)
    } while (-not ($upJobs -contains "helpdesk-core" -and $upJobs -contains "api-gateway") -and (Get-Date) -lt $deadline)

    foreach ($job in @("helpdesk-core", "api-gateway", "notification-service")) {
        $target = $targets.data.activeTargets | Where-Object { $_.labels.job -eq $job } | Select-Object -First 1
        if (-not $target) { throw "Prometheus target missing: $job" }
        Write-Host ("   {0,-22} {1} ({2})" -f $job, $target.health, $target.scrapeUrl)
        if ($target.health -ne "up") { throw "Prometheus target is not up: $job" }
    }

    $upQuery = [uri]::EscapeDataString('sum(up{job=~"helpdesk-core|api-gateway|notification-service"})')
    $up = Invoke-RestMethod "http://localhost:9090/api/v1/query?query=$upQuery"
    Write-Host "   services scraped UP = $($up.data.result[0].value[1])"

    Write-Host "== 5. Tempo traces ==" -ForegroundColor Cyan
    $traces = $null
    $deadline = (Get-Date).AddSeconds(60)
    do {
        Start-Sleep -Seconds 2
        $traces = Invoke-RestMethod "http://localhost:3200/api/search?limit=200"
    } while (@($traces.traces).Count -eq 0 -and (Get-Date) -lt $deadline)
    $traceCount = @($traces.traces).Count
    if ($traceCount -eq 0) { throw "no traces found in Tempo" }
    $services = @($traces.traces | ForEach-Object { $_.rootServiceName } | Sort-Object -Unique)
    Write-Host "   traces=$traceCount services=$($services -join ',')"

    $propagated = $null
    $gatewayQuery = [uri]::EscapeDataString('{ resource.service.name = "api-gateway" }')
    $deadline = (Get-Date).AddSeconds(60)
    do {
        $gatewayTraces = Invoke-RestMethod "http://localhost:3200/api/search?q=$gatewayQuery&limit=50"
        foreach ($candidate in @($gatewayTraces.traces | Where-Object { $_.rootTraceName -match '^http (get|post)$' })) {
            $detail = Invoke-RestMethod "http://localhost:3200/api/traces/$($candidate.traceID)"
            $spanServices = @($detail.batches | ForEach-Object {
                $attribute = $_.resource.attributes | Where-Object { $_.key -eq "service.name" } | Select-Object -First 1
                if ($attribute) { $attribute.value.stringValue }
            } | Where-Object { $_ } | Sort-Object -Unique)
            if ($spanServices -contains "api-gateway" -and $spanServices -contains "helpdesk-core") {
                $propagated = [pscustomobject]@{ TraceId = $candidate.traceID; Services = $spanServices }
                break
            }
        }
        if (-not $propagated) { Start-Sleep -Seconds 3 }
    } while (-not $propagated -and (Get-Date) -lt $deadline)
    if (-not $propagated) { throw "no gateway -> core trace found (W3C propagation broken?)" }
    Write-Host "   propagated trace $($propagated.TraceId) services=$($propagated.Services -join ',')"

    Write-Host "== 6. Loki logs ==" -ForegroundColor Cyan
    $lokiQuery = [uri]::EscapeDataString('{job="docker"}')
    $logs = Invoke-RestMethod "http://localhost:3100/loki/api/v1/query_range?query=$lokiQuery&limit=5&since=15m"
    $streams = @($logs.data.result).Count
    if ($streams -eq 0) { throw "no log streams found in Loki" }
    $entries = @($logs.data.result | ForEach-Object { $_.values }).Count
    Write-Host "   log streams=$streams sample entries=$entries"

    Write-Host "== 7. Grafana datasources ==" -ForegroundColor Cyan
    $pair = "$grafanaUser`:$grafanaPassword"
    $basic = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($pair))
    $grafanaHeaders = @{ Authorization = "Basic $basic" }
    foreach ($uid in @("prometheus", "loki")) {
        $health = Invoke-RestMethod -Uri "http://localhost:3001/api/datasources/uid/$uid/health" -Headers $grafanaHeaders
        Write-Host ("   {0,-12} {1}" -f $uid, $health.status)
        if ($health.status -ne "OK") { throw "Grafana datasource unhealthy: $uid" }
    }
    $tempoDatasource = Invoke-RestMethod -Uri "http://localhost:3001/api/datasources/uid/tempo" -Headers $grafanaHeaders
    if ($tempoDatasource.type -ne "tempo") { throw "Grafana Tempo datasource missing" }
    Write-Host "   tempo        configured (health endpoint not implemented by Tempo plugin)"

    $dashboard = Invoke-RestMethod -Uri "http://localhost:3001/api/dashboards/uid/helpdesk-overview" -Headers $grafanaHeaders
    if (-not $dashboard.dashboard.title) { throw "Grafana dashboard helpdesk-overview not provisioned" }
    Write-Host "   dashboard    $($dashboard.dashboard.title)"

    Write-Host "RESULT: metrics, logs, traces and Grafana datasources verified." -ForegroundColor Green
    Write-Host "  Grafana     : http://localhost:3001 (dashboard: HelpDesk AI / Observability Overview)"
    Write-Host "  Prometheus  : http://localhost:9090"
    Write-Host "  Tempo       : http://localhost:3200"
    Write-Host "  Loki        : http://localhost:3100"

    if ($Down) {
        Write-Host "== 8. Stopping stack (volumes preserved) ==" -ForegroundColor Cyan
        Invoke-Compose @("stop")
    }
}
finally {
    Pop-Location
}
