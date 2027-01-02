param(
    [string]$Label = "baseline",
    [int]$Users = 50,
    [int]$SpawnRate = 10,
    [string]$Duration = "30s",
    [string]$UserClass = "",
    [string]$Tags = "",
    [int]$TxCount = 500000,
    [string]$DbName = "vaultly_perf_db",
    [string]$HostUrl = "http://localhost:8080",
    [switch]$Seed,
    [switch]$Explain,
    [switch]$WebUI,
    [switch]$SkipLocust
)

$ErrorActionPreference = "Stop"
$RepoRoot = Split-Path -Parent $PSScriptRoot
$ResultsDir = Join-Path $PSScriptRoot "results"
$LocustExe = Join-Path $PSScriptRoot ".venv\Scripts\locust.exe"

if (-not (Test-Path $ResultsDir)) {
    New-Item -ItemType Directory -Path $ResultsDir | Out-Null
}

# Load .env
$EnvFile = Join-Path $RepoRoot ".env"
if (Test-Path $EnvFile) {
    Get-Content $EnvFile | Where-Object { $_ -and $_ -notmatch '^\s*#' } | ForEach-Object {
        $k, $v = $_ -split '=', 2
        [Environment]::SetEnvironmentVariable($k.Trim(), $v.Trim().Trim('"').Trim("'"), 'Process')
    }
}
$env:PGPASSWORD = $env:DATABASE_PASSWORD

# Locate psql.exe
$PsqlExe = (Get-Command psql -ErrorAction SilentlyContinue | Select-Object -ExpandProperty Source -ErrorAction SilentlyContinue)
if (-not $PsqlExe) {
    $PsqlExe = Get-ChildItem "C:\Program Files\PostgreSQL" -Recurse -Filter "psql.exe" -ErrorAction SilentlyContinue |
        Select-Object -First 1 -ExpandProperty FullName
}
if (-not $PsqlExe) {
    throw "psql.exe not found. Ensure PostgreSQL is installed."
}

if ($Seed) {
    Write-Host "`n[1/4] Seeding $DbName with $TxCount transactions (~$(2 * $TxCount) ledger entries)..." -ForegroundColor Cyan
    & $PsqlExe -v ON_ERROR_STOP=1 -v "tx_count=$TxCount" -U postgres -h localhost -d $DbName -f (Join-Path $PSScriptRoot "seed.sql")
    if ($LASTEXITCODE -ne 0) { throw "Seeding failed." }
}

if ($Explain) {
    $ExplainOut = Join-Path $ResultsDir "explain_$Label.txt"
    Write-Host "`n[2/4] Running EXPLAIN (ANALYZE, BUFFERS) -> $ExplainOut" -ForegroundColor Cyan
    & $PsqlExe -v ON_ERROR_STOP=1 -U postgres -h localhost -d $DbName -f (Join-Path $PSScriptRoot "explain.sql") |
        Tee-Object -FilePath $ExplainOut
    if ($LASTEXITCODE -ne 0) { throw "EXPLAIN failed." }
}

if (-not $SkipLocust) {
    if (-not (Test-Path $LocustExe)) {
        throw "Locust not found at $LocustExe. Run: python -m venv perf\.venv; .\perf\.venv\Scripts\pip install -r perf\requirements.txt"
    }

    if ($WebUI) {
        Write-Host "`n[3/4] Starting Locust Web UI at http://localhost:8089 (target: $HostUrl)..." -ForegroundColor Cyan
        $ArgsList = @("-f", (Join-Path $PSScriptRoot "locustfile.py"), "--host", $HostUrl)
        if ($UserClass) { $ArgsList += $UserClass }
        if ($Tags) { $ArgsList += @("--tags", $Tags) }
        & $LocustExe @ArgsList
        return
    }

    $CsvPrefix = Join-Path $ResultsDir "stats_$Label"
    $HtmlReport = Join-Path $ResultsDir "report_$Label.html"
    Write-Host "`n[3/4] Running Locust headless: users=$Users, spawn=$SpawnRate/s, duration=$Duration, class=$(if ($UserClass) { $UserClass } else { 'ALL' }), label=$Label" -ForegroundColor Cyan

    $ArgsList = @(
        "-f", (Join-Path $PSScriptRoot "locustfile.py"),
        "--host", $HostUrl,
        "--headless",
        "-u", $Users,
        "-r", $SpawnRate,
        "-t", $Duration,
        "--csv", $CsvPrefix,
        "--html", $HtmlReport,
        "--only-summary"
    )
    if ($UserClass) { $ArgsList += $UserClass }
    if ($Tags) { $ArgsList += @("--tags", $Tags) }

    & $LocustExe @ArgsList
    if ($LASTEXITCODE -ne 0) {
        Write-Warning "Locust exited with code $LASTEXITCODE (check failures in $HtmlReport)."
    }

    # Remove noisy Locust sidecar CSVs, keep stats summary + HTML report
    Remove-Item "${CsvPrefix}_exceptions.csv", "${CsvPrefix}_failures.csv", "${CsvPrefix}_stats_history.csv" -ErrorAction SilentlyContinue

    Write-Host "`n[4/4] Verifying post-load accounting invariants on $DbName..." -ForegroundColor Cyan
    $InvariantOut = Join-Path $ResultsDir "invariants_$Label.txt"
    & $PsqlExe -v ON_ERROR_STOP=1 -U postgres -h localhost -d $DbName -f (Join-Path $PSScriptRoot "verify_invariants.sql") |
        Tee-Object -FilePath $InvariantOut
    if ($LASTEXITCODE -ne 0) { throw "Invariant verification query failed." }

    Write-Host "`nArtifacts saved in $ResultsDir :" -ForegroundColor Green
    Write-Host "  - $HtmlReport"
    Write-Host "  - ${CsvPrefix}_stats.csv"
    Write-Host "  - $InvariantOut"
    if ($Explain) { Write-Host "  - $ExplainOut" }
}
