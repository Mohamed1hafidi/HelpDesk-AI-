param(
    [string]$BaseUrl = "http://127.0.0.1:8080",
    [string]$HostHeader = "helpdesk.local",
    [int]$Port = 8080,
    [string]$Maven = ""
)

$ErrorActionPreference = "Stop"
$Root = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path

if (-not $Maven) {
    $knownMaven = "C:\Users\simoh\.m2\wrapper\dists\apache-maven-3.10.0-bin\39q0qgmngdu329psje7bjgne79\apache-maven-3.10.0\bin\mvn.cmd"
    if (Test-Path -LiteralPath $knownMaven) {
        $Maven = $knownMaven
    } else {
        $Maven = "mvn"
    }
}

$portForward = Start-Process -FilePath "kubectl" `
    -ArgumentList @("port-forward", "-n", "ingress-nginx", "svc/ingress-nginx-controller", "${Port}:80") `
    -PassThru -WindowStyle Hidden

try {
    $ready = $false
    for ($i = 0; $i -lt 60; $i++) {
        Start-Sleep -Seconds 2
        if ($portForward.HasExited) {
            throw "kubectl port-forward exited before the smoke test started."
        }
        $code = (& curl.exe -s -o NUL -w "%{http_code}" -H "Host: $HostHeader" "$BaseUrl/" 2>$null)
        if ($code -eq "200") {
            $ready = $true
            break
        }
    }
    if (-not $ready) {
        throw "Ingress did not become reachable at $BaseUrl."
    }

    & $Maven -B -f "$Root\tests\acceptance\pom.xml" test "-Dapp.baseUrl=$BaseUrl" "-Dapp.hostHeader=$HostHeader"
    if ($LASTEXITCODE -ne 0) {
        throw "Cucumber smoke tests failed."
    }
    Write-Output "Kubernetes smoke tests passed."
}
finally {
    if (-not $portForward.HasExited) {
        Stop-Process -Id $portForward.Id -Force -ErrorAction SilentlyContinue
    }
}
