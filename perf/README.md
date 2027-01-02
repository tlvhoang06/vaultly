# perf

Locust load tests and PostgreSQL `EXPLAIN ANALYZE` scripts for Vaultly, running against isolated databases with Spring profile `perf` (`src/main/resources/application-perf.yaml`).

Files:
- `seed.sql` — seeds 22 users, 21 funds, and `tx_count` transactions (default 500,000 tx / 1,000,000 `ledger_entry` rows).
- `explain.sql` — runs `EXPLAIN (ANALYZE, BUFFERS)` on the core fund/ledger queries and lists current indexes.
- `verify_invariants.sql` — checks balanced double-entry transactions, non-negative `CASH`/`MEMBER_EQUITY` balances, and unique `(fund_id, idempotency_key)`.
- `locustfile.py` — defines `ReadWorkloadUser`, `ContentionWithdrawalUser`, and `IdempotencyBurstUser`.
- `run_benchmark.ps1` — runs seed, `EXPLAIN`, Locust, and invariant checks in one command; writes output to `perf/results/` (HTML reports are gitignored; CSV/TXT results are kept in git).

## Setup

```powershell
python -m venv perf\.venv
.\perf\.venv\Scripts\pip.exe install -r perf\requirements.txt
```

Create databases in PostgreSQL:

```sql
CREATE DATABASE vaultly_perf_db;
CREATE DATABASE vaultly_perf_small_db;
```

## Run the app (`perf` profile)

```powershell
Get-Content .env | Where-Object { $_ -and $_ -notmatch '^\s*#' } | ForEach-Object {
    $k, $v = $_ -split '=', 2
    [Environment]::SetEnvironmentVariable($k.Trim(), $v.Trim().Trim('"').Trim("'"), 'Process')
}
$env:SERVER_PORT = "8081"
$env:PERF_DB_URL = "jdbc:postgresql://localhost:5432/vaultly_perf_db"
$env:HIKARI_MAX_POOL_SIZE = "20"
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=perf"
```

## Benchmarks

Index benchmark on 1M ledger entries (`vaultly_perf_db`):

```powershell
# Before V2
.\perf\run_benchmark.ps1 -Seed -Explain -Label before_v2 -Users 40 -SpawnRate 10 -Duration 25s -HostUrl http://localhost:8081

# After adding V2__add_indexes.sql and restarting the app
.\perf\run_benchmark.ps1 -Explain -Label after_v2 -Users 40 -SpawnRate 10 -Duration 25s -HostUrl http://localhost:8081
```

Concurrency and idempotency checks (200 HTTP clients on `vaultly_perf_small_db`; start the app with `PERF_DB_URL` pointing to `vaultly_perf_small_db`):

```powershell
.\perf\run_benchmark.ps1 -Seed -TxCount 100 -DbName vaultly_perf_small_db -UserClass ContentionWithdrawalUser -Label contention_200 -Users 200 -SpawnRate 25 -Duration 30s -HostUrl http://localhost:8081
.\perf\run_benchmark.ps1 -DbName vaultly_perf_small_db -UserClass IdempotencyBurstUser -Label idempotency_200 -Users 200 -SpawnRate 25 -Duration 25s -HostUrl http://localhost:8081
```

Web UI (`http://localhost:8089`):

```powershell
.\perf\run_benchmark.ps1 -WebUI -HostUrl http://localhost:8081
```
