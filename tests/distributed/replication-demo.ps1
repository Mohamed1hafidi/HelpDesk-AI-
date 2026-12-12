# Phase 8 / concept 13.7 - Streaming replication demo (PowerShell)
#
# Boots PostgreSQL primary + streaming standby + the two shards, ensures the
# replication role / pg_hba entry exist on an already-initialized volume, then
# proves WAL streaming, replay lag, and read-after-write visibility.
#
# Usage:
#   pwsh ./tests/distributed/replication-demo.ps1          # run demo, keep stack up
#   pwsh ./tests/distributed/replication-demo.ps1 -Down    # run demo then stop db-dist

param(
    [switch]$Down,
    [string]$EnvFile = ".env",
    [string]$ReplicationUser = "",
    [string]$ReplicationPassword = ""
)

$ErrorActionPreference = "Stop"
$repoRoot = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
Push-Location $repoRoot
try {
    function Get-DotEnvValue([string]$key, [string]$fallback) {
        if (Test-Path $EnvFile) {
            $line = Get-Content $EnvFile | Where-Object { $_ -match "^\s*$key\s*=" } | Select-Object -First 1
            if ($line) {
                $value = ($line -split "=", 2)[1].Trim()
                if ($value) { return $value }
            }
        }
        return $fallback
    }

    $pgUser = $env:POSTGRES_USER; if (-not $pgUser) { $pgUser = Get-DotEnvValue "POSTGRES_USER" "helpdesk_admin" }
    $pgDb   = $env:POSTGRES_DB;   if (-not $pgDb)   { $pgDb   = Get-DotEnvValue "POSTGRES_DB" "helpdesk_ai" }
    if (-not $ReplicationUser)     { $ReplicationUser     = Get-DotEnvValue "POSTGRES_REPLICATION_USER" "replicator" }
    if (-not $ReplicationPassword) { $ReplicationPassword = Get-DotEnvValue "POSTGRES_REPLICATION_PASSWORD" "local_dev_only_repl_password" }

    $compose = @("compose", "--profile", "infra", "--profile", "db-dist")
    if (Test-Path $EnvFile) { $compose += @("--env-file", $EnvFile) }

    function Invoke-Compose([string[]]$arguments) {
        & docker @compose @arguments
        if ($LASTEXITCODE -ne 0) { throw "docker compose $($arguments -join ' ') failed (exit $LASTEXITCODE)" }
    }

    function Invoke-PrimarySql([string]$sql) {
        $out = & docker @compose exec -T postgres psql -U $pgUser -d $pgDb -tAc $sql
        if ($LASTEXITCODE -ne 0) { throw "primary SQL failed: $sql" }
        return ($out -join "`n").Trim()
    }

    function Invoke-ReplicaSql([string]$sql) {
        $out = & docker @compose exec -T postgres-replica psql -U $pgUser -d $pgDb -tAc $sql
        if ($LASTEXITCODE -ne 0) { throw "replica SQL failed: $sql" }
        return ($out -join "`n").Trim()
    }

    Write-Host "== 1. Starting primary + replica + shards ==" -ForegroundColor Cyan
    Invoke-Compose @("up", "-d", "postgres", "postgres-shard-0", "postgres-shard-1")

    for ($i = 0; $i -lt 30; $i++) {
        & docker @compose exec -T postgres pg_isready -U $pgUser -d $pgDb *> $null
        if ($LASTEXITCODE -eq 0) { break }
        Start-Sleep -Seconds 2
    }

    # Volumes created before Phase 8 never ran the new init-script lines.
    Write-Host "== 2. Ensuring replication role + pg_hba on primary ==" -ForegroundColor Cyan
    $roleExists = Invoke-PrimarySql "SELECT 1 FROM pg_roles WHERE rolname='$ReplicationUser'"
    if ($roleExists -ne "1") {
        Invoke-PrimarySql "CREATE ROLE $ReplicationUser WITH REPLICATION LOGIN PASSWORD '$ReplicationPassword'" | Out-Null
        Write-Host "   created role $ReplicationUser"
    } else {
        Write-Host "   role $ReplicationUser already present"
    }
    $hbaCommand = "grep -q 'replication $ReplicationUser' `$PGDATA/pg_hba.conf || echo 'host replication $ReplicationUser all scram-sha-256' >> `$PGDATA/pg_hba.conf"
    & docker @compose exec -T postgres sh -c $hbaCommand
    if ($LASTEXITCODE -ne 0) { throw "failed to update pg_hba.conf" }
    Invoke-PrimarySql "SELECT pg_reload_conf()" | Out-Null

    Write-Host "== 3. (Re)starting standby (pg_basebackup on first boot) ==" -ForegroundColor Cyan
    Invoke-Compose @("up", "-d", "--force-recreate", "postgres-replica")

    $healthy = $false
    for ($i = 0; $i -lt 45; $i++) {
        & docker @compose exec -T postgres-replica pg_isready -U $pgUser -d $pgDb *> $null
        if ($LASTEXITCODE -eq 0) { $healthy = $true; break }
        Start-Sleep -Seconds 2
    }
    if (-not $healthy) { throw "replica did not become ready (check: docker compose logs postgres-replica)" }

    $inRecovery = Invoke-ReplicaSql "SELECT pg_is_in_recovery()"
    Write-Host "   replica pg_is_in_recovery = $inRecovery"
    if ($inRecovery -ne "t") { throw "replica is not in recovery mode" }

    Write-Host "== 4. Streaming state on primary ==" -ForegroundColor Cyan
    $replication = $null
    for ($i = 0; $i -lt 20; $i++) {
        $replication = Invoke-PrimarySql "SELECT client_addr || '|' || state || '|' || sync_state FROM pg_stat_replication LIMIT 1"
        if ($replication) { break }
        Start-Sleep -Seconds 1
    }
    if (-not $replication) { throw "no row in pg_stat_replication" }
    Write-Host "   pg_stat_replication -> $replication"

    Write-Host "== 5. Read-after-write on the standby ==" -ForegroundColor Cyan
    Invoke-PrimarySql "CREATE TABLE IF NOT EXISTS public.replication_demo (id uuid PRIMARY KEY, payload text NOT NULL, created_at timestamptz NOT NULL DEFAULT now())" | Out-Null
    $demoId = [guid]::NewGuid().ToString()
    Invoke-PrimarySql "INSERT INTO public.replication_demo (id, payload) VALUES ('$demoId', 'phase8')" | Out-Null

    $replicaCount = "0"
    for ($i = 0; $i -lt 30; $i++) {
        $replicaCount = Invoke-ReplicaSql "SELECT count(*) FROM public.replication_demo WHERE id = '$demoId'"
        if ($replicaCount -eq "1") { break }
        Start-Sleep -Milliseconds 500
    }

    $lag = Invoke-ReplicaSql "SELECT coalesce(round(extract(epoch from now() - pg_last_xact_replay_timestamp())::numeric, 3), 0)"
    Write-Host "   replica row visible = $replicaCount (expected 1)"
    Write-Host "   replica replay lag   = ${lag}s"

    if ($replicaCount -ne "1") { throw "read-after-write failed: row not visible on replica" }
    Write-Host "RESULT: streaming replication + read-after-write verified." -ForegroundColor Green

    if ($Down) {
        Write-Host "== 6. Stopping db-dist stack (volumes preserved) ==" -ForegroundColor Cyan
        Invoke-Compose @("stop", "postgres-replica", "postgres-shard-0", "postgres-shard-1")
    }
}
finally {
    Pop-Location
}
