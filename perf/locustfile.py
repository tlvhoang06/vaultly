import os
import random
import threading
import uuid
from locust import FastHttpUser, between, events, tag, task

HOT_FUND_ID = os.getenv("VAULTLY_HOT_FUND_ID", "00000000-0000-0000-0000-000000000001")
CONTENTION_FUND_ID = os.getenv("VAULTLY_CONTENTION_FUND_ID", "00000000-0000-0000-0000-000000000002")
PERF_PASSWORD = os.getenv("VAULTLY_PERF_PASSWORD", "PerfPass123!")

INVESTOR_USERNAMES = [f"perf_user_{i:02d}" for i in range(1, 21)]
READ_USERNAMES = ["perf_owner", "perf_manager"] + INVESTOR_USERNAMES

# Shared pool of idempotency keys intentionally reused by concurrent users
SHARED_IDEMPOTENCY_KEYS = [str(uuid.uuid5(uuid.NAMESPACE_DNS, f"vaultly-idem-burst-{i}")) for i in range(25)]

# Thread-safe counters for business-level verification summary
_lock = threading.Lock()
_counters = {
    "withdrawals_committed": 0,
    "withdrawals_blocked_insufficient": 0,
    "idempotency_accepted": 0,
    "idempotency_blocked_duplicate": 0,
}
_user_counter = 0


def _inc(key: str) -> None:
    with _lock:
        _counters[key] += 1


def _next_index() -> int:
    global _user_counter
    with _lock:
        idx = _user_counter
        _user_counter += 1
        return idx


def _login(client, username: str) -> str:
    with client.post(
        "/api/v1/auth/login",
        json={"username": username, "password": PERF_PASSWORD},
        name="/api/v1/auth/login",
        catch_response=True,
    ) as resp:
        if resp.status_code != 200:
            resp.failure(f"Login failed for {username}: HTTP {resp.status_code} - {resp.text[:120]}")
            return ""
        payload = resp.json()
        token = payload.get("data", {}).get("accessToken", "")
        if not token:
            resp.failure(f"Missing accessToken for {username}")
            return ""
        resp.success()
        return token


class ReadWorkloadUser(FastHttpUser):
    """Scenario 1: Read-heavy queries targeting V2 composite & covering indexes."""

    weight = 5
    wait_time = between(0.05, 0.2)

    def on_start(self) -> None:
        self.username = READ_USERNAMES[_next_index() % len(READ_USERNAMES)]
        self.token = _login(self.client, self.username)
        self.headers = {"Authorization": f"Bearer {self.token}"} if self.token else {}
        self.sample_tx_id = None

        if self.token:
            with self.client.get(
                f"/api/v1/funds/{HOT_FUND_ID}/ledger/transactions?page=0&size=5",
                headers=self.headers,
                name="[setup] fetch sample tx",
                catch_response=True,
            ) as resp:
                if resp.status_code == 200:
                    content = resp.json().get("data", {}).get("content", [])
                    if content:
                        self.sample_tx_id = content[0].get("transactionId")
                    resp.success()
                else:
                    resp.failure(f"Setup fetch failed: HTTP {resp.status_code}")

    @tag("read")
    @task(4)
    def get_fund_balance(self) -> None:
        if not self.token:
            return
        self.client.get(
            f"/api/v1/funds/{HOT_FUND_ID}/ledger/balance",
            headers=self.headers,
            name="GET /ledger/balance",
        )

    @tag("read")
    @task(4)
    def get_transactions_paginated(self) -> None:
        if not self.token:
            return
        page = random.randint(0, 3)
        self.client.get(
            f"/api/v1/funds/{HOT_FUND_ID}/ledger/transactions?page={page}&size=20",
            headers=self.headers,
            name="GET /ledger/transactions",
        )

    @tag("read")
    @task(2)
    def get_my_funds(self) -> None:
        if not self.token:
            return
        self.client.get(
            "/api/v1/funds",
            headers=self.headers,
            name="GET /funds (getMyFunds)",
        )

    @tag("read")
    @task(2)
    def get_transaction_detail(self) -> None:
        if not self.token or not self.sample_tx_id:
            return
        self.client.get(
            f"/api/v1/funds/{HOT_FUND_ID}/ledger/transactions/{self.sample_tx_id}",
            headers=self.headers,
            name="GET /ledger/transactions/{id}",
        )


class ContentionWithdrawalUser(FastHttpUser):
    """Scenario 2: Concurrent withdrawals contending on PESSIMISTIC_WRITE row locks."""

    weight = 3
    wait_time = between(0.05, 0.15)

    def on_start(self) -> None:
        self.username = INVESTOR_USERNAMES[_next_index() % len(INVESTOR_USERNAMES)]
        self.token = _login(self.client, self.username)
        self.headers = {"Authorization": f"Bearer {self.token}"} if self.token else {}

    @tag("contention")
    @task
    def concurrent_withdrawal(self) -> None:
        if not self.token:
            return
        body = {
            "amount": 10000,
            "description": f"Locust contention withdrawal by {self.username}",
            "idempotencyKey": str(uuid.uuid4()),
        }
        with self.client.post(
            f"/api/v1/funds/{CONTENTION_FUND_ID}/ledger/withdrawal",
            json=body,
            headers=self.headers,
            name="POST /ledger/withdrawal (contention)",
            catch_response=True,
        ) as resp:
            if resp.status_code == 200:
                code = resp.json().get("code")
                if code == 1000:
                    _inc("withdrawals_committed")
                    resp.success()
                else:
                    resp.failure(f"Unexpected 200 code={code}")
            elif resp.status_code == 400:
                code = resp.json().get("code")
                # 1401 = INSUFFICIENT_MEMBER_EQUITY, 1402 = INSUFFICIENT_FUND_CASH
                if code in (1401, 1402):
                    _inc("withdrawals_blocked_insufficient")
                    resp.success()
                else:
                    resp.failure(f"Unexpected 400 code={code}: {resp.text[:120]}")
            else:
                resp.failure(f"HTTP {resp.status_code}: {resp.text[:120]}")


class IdempotencyBurstUser(FastHttpUser):
    """Scenario 3: Concurrent requests colliding on a small pool of idempotency keys."""

    weight = 2
    wait_time = between(0.05, 0.15)

    def on_start(self) -> None:
        self.username = INVESTOR_USERNAMES[_next_index() % len(INVESTOR_USERNAMES)]
        self.token = _login(self.client, self.username)
        self.headers = {"Authorization": f"Bearer {self.token}"} if self.token else {}

    @tag("idempotency")
    @task
    def duplicate_deposit_burst(self) -> None:
        if not self.token:
            return
        shared_key = random.choice(SHARED_IDEMPOTENCY_KEYS)
        body = {
            "amount": 100,
            "description": "Locust idempotency duplicate burst",
            "idempotencyKey": shared_key,
        }
        with self.client.post(
            f"/api/v1/funds/{HOT_FUND_ID}/ledger/deposit",
            json=body,
            headers=self.headers,
            name="POST /ledger/deposit (idempotency burst)",
            catch_response=True,
        ) as resp:
            if resp.status_code == 200:
                code = resp.json().get("code")
                if code == 1000:
                    _inc("idempotency_accepted")
                    resp.success()
                else:
                    resp.failure(f"Unexpected 200 code={code}")
            elif resp.status_code == 400:
                code = resp.json().get("code")
                # 1501 = TRANSACTION_DUPLICATE
                if code == 1501:
                    _inc("idempotency_blocked_duplicate")
                    resp.success()
                else:
                    resp.failure(f"Unexpected 400 code={code}: {resp.text[:120]}")
            else:
                resp.failure(f"HTTP {resp.status_code}: {resp.text[:120]}")


@events.quitting.add_listener
def _print_business_summary(environment, **kwargs) -> None:
    print("\n================ VAULTLY BUSINESS METRICS SUMMARY ================")
    print(f"  Withdrawals committed:              {_counters['withdrawals_committed']}")
    print(f"  Withdrawals blocked (0-balance):    {_counters['withdrawals_blocked_insufficient']}")
    print(f"  Idempotency deposits accepted:      {_counters['idempotency_accepted']} (pool size = {len(SHARED_IDEMPOTENCY_KEYS)})")
    print(f"  Idempotency duplicates blocked:     {_counters['idempotency_blocked_duplicate']}")
    print("==================================================================\n")
