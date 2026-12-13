param(
    [string]$ImageTag = "phase10",
    [switch]$SkipBuild,
    [switch]$SkipMinikubeStart,
    [int]$MemoryMB = 5120,
    [int]$Cpus = 3
)

$ErrorActionPreference = "Stop"
$Root = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$Namespace = "helpdesk-ai"

function Invoke-Checked {
    param(
        [Parameter(Mandatory = $true)][string]$FilePath,
        [Parameter(ValueFromRemainingArguments = $true)][string[]]$Arguments
    )
    & $FilePath @Arguments
    if ($LASTEXITCODE -ne 0) {
        throw "Command failed ($LastExitCode): $FilePath $($Arguments -join ' ')"
    }
}

foreach ($tool in @("minikube", "kubectl", "docker")) {
    if (-not (Get-Command $tool -ErrorAction SilentlyContinue)) {
        throw "Missing required tool: $tool"
    }
}

if (-not $SkipMinikubeStart) {
    Invoke-Checked minikube start --driver=docker --memory=$MemoryMB --cpus=$Cpus
}

Invoke-Checked minikube addons enable ingress
Invoke-Checked minikube addons enable metrics-server

if (-not $SkipBuild) {
    Invoke-Checked docker build -t "helpdesk/helpdesk-core:$ImageTag" "$Root\services\helpdesk-core"
    Invoke-Checked docker build -t "helpdesk/notification-service:$ImageTag" "$Root\services\notification-service"
    Invoke-Checked docker build -t "helpdesk/api-gateway:$ImageTag" "$Root\services\api-gateway"
    Invoke-Checked docker build -t "helpdesk/ai-platform:$ImageTag" "$Root\services\ai-platform"
    Invoke-Checked docker build --build-arg "NEXT_PUBLIC_API_URL=http://helpdesk.local" -t "helpdesk/frontend:$ImageTag" "$Root\frontend\nextjs-app"

    foreach ($image in @(
        "helpdesk/helpdesk-core:$ImageTag",
        "helpdesk/notification-service:$ImageTag",
        "helpdesk/api-gateway:$ImageTag",
        "helpdesk/ai-platform:$ImageTag",
        "helpdesk/frontend:$ImageTag"
    )) {
        Invoke-Checked minikube image load $image
    }
}

Invoke-Checked kubectl apply -f "$Root\infrastructure\kubernetes\namespace.yaml"

$postgresPassword = if ($env:POSTGRES_PASSWORD) { $env:POSTGRES_PASSWORD } else { "local_dev_postgres_password" }
$corePassword = if ($env:HELPDESK_CORE_DB_PASSWORD) { $env:HELPDESK_CORE_DB_PASSWORD } else { "local_dev_core_password" }
$notificationPassword = if ($env:NOTIFICATION_DB_PASSWORD) { $env:NOTIFICATION_DB_PASSWORD } else { "local_dev_notification_password" }
$aiPassword = if ($env:AI_PLATFORM_DB_PASSWORD) { $env:AI_PLATFORM_DB_PASSWORD } else { "local_dev_ai_password" }
$redisPassword = if ($env:REDIS_PASSWORD) { $env:REDIS_PASSWORD } else { "local_dev_redis_password" }
$rabbitPassword = if ($env:RABBITMQ_PASSWORD) { $env:RABBITMQ_PASSWORD } else { "local_dev_rabbitmq_password" }
$jwtSecret = if ($env:JWT_SECRET) { $env:JWT_SECRET } else { "local-dev-only-jwt-secret-change-me-32chars" }
$internalToken = if ($env:INTERNAL_SERVICE_TOKEN) { $env:INTERNAL_SERVICE_TOKEN } else { "local-dev-only-internal-service-token" }

$secretYaml = & kubectl create secret generic helpdesk-secrets `
    --namespace $Namespace `
    "--from-literal=POSTGRES_PASSWORD=$postgresPassword" `
    "--from-literal=HELPDESK_CORE_DB_PASSWORD=$corePassword" `
    "--from-literal=NOTIFICATION_DB_PASSWORD=$notificationPassword" `
    "--from-literal=AI_PLATFORM_DB_PASSWORD=$aiPassword" `
    "--from-literal=REDIS_PASSWORD=$redisPassword" `
    "--from-literal=RABBITMQ_PASSWORD=$rabbitPassword" `
    "--from-literal=JWT_SECRET=$jwtSecret" `
    "--from-literal=INTERNAL_SERVICE_TOKEN=$internalToken" `
    --dry-run=client -o yaml
if ($LASTEXITCODE -ne 0) { throw "Failed to render helpdesk-secrets" }
$secretYaml | & kubectl apply -f -
if ($LASTEXITCODE -ne 0) { throw "Failed to apply helpdesk-secrets" }

$initScript = Join-Path ([System.IO.Path]::GetTempPath()) "helpdesk-postgres-init-$([guid]::NewGuid()).sh"
[System.IO.File]::WriteAllText($initScript, ((Get-Content -Raw "$Root\infrastructure\postgres\init-schemas.sh") -replace "`r`n", "`n"))
try {
    $initYaml = & kubectl create configmap postgres-init `
        --namespace $Namespace `
        "--from-file=01-init-schemas.sh=$initScript" `
        --dry-run=client -o yaml
} finally {
    Remove-Item -LiteralPath $initScript -Force -ErrorAction SilentlyContinue
}
if ($LASTEXITCODE -ne 0) { throw "Failed to render postgres-init" }
$initYaml | & kubectl apply -f -
if ($LASTEXITCODE -ne 0) { throw "Failed to apply postgres-init" }

Invoke-Checked kubectl apply -k "$Root\infrastructure\kubernetes"

Invoke-Checked kubectl rollout status statefulset/postgres -n $Namespace --timeout=300s
Invoke-Checked kubectl rollout status deployment/redis -n $Namespace --timeout=180s
Invoke-Checked kubectl rollout status deployment/rabbitmq -n $Namespace --timeout=240s
Invoke-Checked kubectl rollout status deployment/mailpit -n $Namespace --timeout=180s
Invoke-Checked kubectl rollout status deployment/helpdesk-core -n $Namespace --timeout=300s
Invoke-Checked kubectl rollout status deployment/notification-service -n $Namespace --timeout=240s
Invoke-Checked kubectl rollout status deployment/api-gateway -n $Namespace --timeout=240s
Invoke-Checked kubectl rollout status deployment/ai-platform -n $Namespace --timeout=240s
Invoke-Checked kubectl rollout status deployment/frontend -n $Namespace --timeout=240s
Invoke-Checked kubectl rollout status deployment/ingress-nginx-controller -n ingress-nginx --timeout=240s

Write-Output ""
Write-Output "Kubernetes deployment ready in namespace $Namespace."
Write-Output "Ingress host: http://helpdesk.local"
Write-Output "Minikube IP: $((minikube ip).Trim())"
Write-Output "Run: pwsh ./tests/kubernetes/smoke.ps1"
