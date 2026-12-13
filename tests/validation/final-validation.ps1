param(
    [switch]$SkipBackend,
    [switch]$SkipFrontend,
    [switch]$SkipNpmInstall,
    [switch]$SkipAi,
    [switch]$SkipConfig,
    [switch]$SkipKubernetes,
    [switch]$SkipSmoke,
    [string]$Maven = "",
    [string]$Python = ""
)

$ErrorActionPreference = "Stop"
$Root = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$Namespace = "helpdesk-ai"
$script:Passed = @()
$script:Failed = @()
$script:StartedAt = Get-Date

function Write-Section([string]$Title) {
    Write-Host ""
    Write-Host "== $Title ==" -ForegroundColor Cyan
}

function Invoke-Step {
    param(
        [Parameter(Mandatory = $true)][string]$Name,
        [Parameter(Mandatory = $true)][scriptblock]$Action
    )
    Write-Host "-> $Name" -ForegroundColor Yellow
    try {
        & $Action
        $script:Passed += $Name
        Write-Host "   PASS" -ForegroundColor Green
    } catch {
        $message = $_.Exception.Message
        $script:Failed += "$Name : $message"
        Write-Host "   FAIL : $message" -ForegroundColor Red
    }
}

function Invoke-External {
    param(
        [Parameter(Mandatory = $true)][string]$FilePath,
        [Parameter(Mandatory = $true)][string[]]$Arguments,
        [string]$WorkingDirectory = ""
    )
    $pushed = $false
    if ($WorkingDirectory) {
        Push-Location -LiteralPath $WorkingDirectory
        $pushed = $true
    }
    try {
        & $FilePath @Arguments
        if ($LASTEXITCODE -ne 0) {
            throw "command failed with exit code $LASTEXITCODE : $FilePath $($Arguments -join ' ')"
        }
    } finally {
        if ($pushed) {
            Pop-Location
        }
    }
}

function Resolve-Executable {
    param(
        [string]$Explicit,
        [string[]]$Candidates,
        [string]$Name
    )
    if ($Explicit) {
        if (Test-Path -LiteralPath $Explicit) {
            return (Resolve-Path -LiteralPath $Explicit).Path
        }
        $command = Get-Command $Explicit -ErrorAction SilentlyContinue
        if ($command) {
            return $command.Source
        }
        throw "executable not found: $Explicit"
    }
    foreach ($candidate in $Candidates) {
        if ($candidate -and (Test-Path -LiteralPath $candidate)) {
            return $candidate
        }
    }
    foreach ($candidateName in @("$Name.cmd", $Name)) {
        $command = Get-Command $candidateName -ErrorAction SilentlyContinue
        if ($command) {
            return $command.Source
        }
    }
    throw "required executable not found: $Name"
}

function Resolve-Maven {
    $candidates = @()
    if ($env:MAVEN_HOME) {
        $candidates += (Join-Path $env:MAVEN_HOME "bin\mvn.cmd")
    }
    $candidates += "C:\Users\simoh\.m2\wrapper\dists\apache-maven-3.10.0-bin\39q0qgmngdu329psje7bjgne79\apache-maven-3.10.0\bin\mvn.cmd"
    $wrapperRoot = Join-Path $env:USERPROFILE ".m2\wrapper\dists"
    if (Test-Path -LiteralPath $wrapperRoot) {
        $discovered = Get-ChildItem -Path $wrapperRoot -Filter "mvn.cmd" -Recurse -ErrorAction SilentlyContinue |
            Sort-Object FullName -Descending |
            ForEach-Object { $_.FullName }
        $candidates += $discovered
    }
    return Resolve-Executable -Explicit $Maven -Candidates $candidates -Name "mvn"
}

function Resolve-Python {
    $candidates = @(
        (Join-Path $Root "services\ai-platform\.venv\Scripts\python.exe"),
        (Join-Path $Root ".venv\Scripts\python.exe")
    )
    return Resolve-Executable -Explicit $Python -Candidates $candidates -Name "python"
}

function Assert-Kubectl {
    if (-not (Get-Command kubectl -ErrorAction SilentlyContinue)) {
        throw "kubectl is required for Kubernetes validation"
    }
}

Write-Host "HelpDesk AI - Phase 11 final validation"
Write-Host "Repository: $Root"

$javaHome = $env:JAVA_HOME
if (-not $javaHome) {
    $javaCandidates = @(
        "C:\Program Files\Eclipse Adoptium\jdk-25.0.5.8-hotspot",
        "C:\Program Files\Eclipse Adoptium\jdk-21.0.8.9-hotspot"
    )
    foreach ($candidate in $javaCandidates) {
        if (Test-Path -LiteralPath (Join-Path $candidate "bin\java.exe")) {
            $env:JAVA_HOME = $candidate
            $javaHome = $candidate
            break
        }
    }
}
if ($javaHome) {
    Write-Host "JAVA_HOME: $javaHome"
}

if (-not $SkipBackend) {
    Write-Section "Backend tests"
    $maven = Resolve-Maven
    $projects = @("helpdesk-core", "api-gateway", "notification-service")
    foreach ($project in $projects) {
        $projectPath = Join-Path $Root "services\$project"
        Invoke-Step "Maven tests: $project" {
            Invoke-External -FilePath $maven -Arguments @("-B", "test") -WorkingDirectory $projectPath
        }
    }
}

if (-not $SkipFrontend) {
    Write-Section "Frontend validation"
    $frontendPath = Join-Path $Root "frontend\nextjs-app"
    $npm = Resolve-Executable -Explicit "" -Candidates @() -Name "npm"
    if (-not $SkipNpmInstall) {
        Invoke-Step "npm ci" {
            Invoke-External -FilePath $npm -Arguments @("ci") -WorkingDirectory $frontendPath
        }
    }
    foreach ($script in @("check", "typecheck", "test", "build")) {
        $npmScript = $script
        Invoke-Step "npm run $npmScript" {
            Invoke-External -FilePath $npm -Arguments @("run", $npmScript) -WorkingDirectory $frontendPath
        }
    }
}

if (-not $SkipAi) {
    Write-Section "AI platform tests"
    $python = Resolve-Python
    $aiPath = Join-Path $Root "services\ai-platform"
    Invoke-Step "pytest: ai-platform" {
        Invoke-External -FilePath $python -Arguments @("-m", "pytest", "-q") -WorkingDirectory $aiPath
    }
}

if (-not $SkipConfig) {
    Write-Section "Configuration checks"
    Assert-Kubectl
    $k8sPath = Join-Path $Root "infrastructure\kubernetes"
    Invoke-Step "Kustomize render" {
        $rendered = & kubectl kustomize $k8sPath
        if ($LASTEXITCODE -ne 0) {
            throw "kubectl kustomize failed with exit code $LASTEXITCODE"
        }
        $objectCount = ($rendered | Select-String -Pattern "^kind:" | Measure-Object).Count
        if ($objectCount -lt 20) {
            throw "unexpected rendered object count: $objectCount"
        }
        Write-Host "   rendered objects: $objectCount"
    }

    if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
        $script:Failed += "Docker Compose config : docker is not available"
        Write-Host "-> Docker Compose config" -ForegroundColor Yellow
        Write-Host "   FAIL : docker is not available" -ForegroundColor Red
    } else {
        $envFile = Join-Path $Root ".env"
        if (-not (Test-Path -LiteralPath $envFile)) {
            $envFile = Join-Path $Root ".env.example"
        }
        $composeArgs = @(
            "compose", "--env-file", $envFile,
            "--profile", "infra",
            "--profile", "core",
            "--profile", "ai",
            "--profile", "db-dist",
            "--profile", "observability",
            "--profile", "ci",
            "config", "--quiet"
        )
        Invoke-Step "Docker Compose config" {
            Invoke-External -FilePath "docker" -Arguments $composeArgs -WorkingDirectory $Root
        }
    }
}

if (-not $SkipKubernetes) {
    Write-Section "Kubernetes validation"
    Assert-Kubectl
    Invoke-Step "Minikube context and workloads" {
        $context = (& kubectl config current-context).Trim()
        if ($context -notmatch "minikube") {
            throw "current kubectl context is '$context', expected a minikube context"
        }
        Write-Host "   context: $context"

        & kubectl wait --for=condition=ready pod --all -n $Namespace --timeout=120s
        if ($LASTEXITCODE -ne 0) {
            throw "not all pods are ready in namespace $Namespace"
        }

        foreach ($workload in @(
            "deployment/frontend",
            "deployment/api-gateway",
            "deployment/helpdesk-core",
            "deployment/notification-service",
            "deployment/ai-platform",
            "deployment/redis",
            "deployment/rabbitmq",
            "deployment/mailpit",
            "statefulset/postgres"
        )) {
            & kubectl rollout status $workload -n $Namespace --timeout=120s
            if ($LASTEXITCODE -ne 0) {
                throw "rollout is not complete: $workload"
            }
        }

        $hpas = (& kubectl get hpa -n $Namespace -o json | ConvertFrom-Json).items
        if (-not $hpas -or $hpas.Count -lt 2) {
            throw "expected at least two HPAs in namespace $Namespace"
        }
        foreach ($hpa in $hpas) {
            $metrics = @($hpa.status.currentMetrics)
            if ($metrics.Count -eq 0) {
                throw "HPA $($hpa.metadata.name) has no current metrics"
            }
            $cpu = $metrics[0].resource.current.averageUtilization
            if ($null -eq $cpu) {
                throw "HPA $($hpa.metadata.name) has no CPU utilization metric"
            }
            Write-Host ("   HPA {0}: {1}% CPU, replicas {2}" -f $hpa.metadata.name, $cpu, $hpa.status.currentReplicas)
        }
    }

    if (-not $SkipSmoke) {
        $smokeScript = Join-Path $Root "tests\kubernetes\smoke.ps1"
        Invoke-Step "Kubernetes @smoke" {
            $smokeArgs = @("-NoProfile", "-ExecutionPolicy", "Bypass", "-File", $smokeScript)
            $smokeMaven = $maven
            if (-not $smokeMaven -and $Maven) {
                $smokeMaven = $Maven
            }
            if ($smokeMaven) {
                $smokeArgs += @("-Maven", $smokeMaven)
            }
            & powershell @smokeArgs
            if ($LASTEXITCODE -ne 0) {
                throw "Kubernetes smoke tests failed with exit code $LASTEXITCODE"
            }
        }
    }
}

$duration = (Get-Date) - $script:StartedAt
Write-Section "Summary"
Write-Host ("Passed: {0}" -f $script:Passed.Count) -ForegroundColor Green
Write-Host ("Failed: {0}" -f $script:Failed.Count) -ForegroundColor ($(if ($script:Failed.Count -eq 0) { "Green" } else { "Red" }))
Write-Host ("Duration: {0:hh\:mm\:ss}" -f $duration)

if ($script:Failed.Count -gt 0) {
    Write-Host ""
    Write-Host "Failures:" -ForegroundColor Red
    foreach ($failure in $script:Failed) {
        Write-Host " - $failure" -ForegroundColor Red
    }
    exit 1
}

Write-Host ""
Write-Host "All Phase 11 validation checks passed." -ForegroundColor Green
