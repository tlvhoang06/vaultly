# Vaultly

Vaultly models all fund movements as an append-only journal (`LedgerTransaction` → `LedgerEntry` → `LedgerAccount`) rather than mutating a stored balance column. Every transaction enforces balanced debits and credits (`Σ DEBIT = Σ CREDIT`), and account balances are derived directly from completed ledger entries.

![Double-Entry Ledger Transaction](docs/vaultly-ledger-architecture.png)
