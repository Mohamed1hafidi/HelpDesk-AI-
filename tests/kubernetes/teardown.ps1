param(
    [switch]$StopMinikube
)

$ErrorActionPreference = "Stop"

kubectl delete namespace helpdesk-ai --ignore-not-found=true
if ($LASTEXITCODE -ne 0) {
    throw "Failed to delete the helpdesk-ai namespace."
}

if ($StopMinikube) {
    minikube stop
    if ($LASTEXITCODE -ne 0) {
        throw "Failed to stop Minikube."
    }
}
