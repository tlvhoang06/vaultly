-- 1. Users
CREATE TABLE users (
    id           UUID PRIMARY KEY,
    username     VARCHAR(255) NOT NULL,
    email        VARCHAR(255),
    password     VARCHAR(255) NOT NULL,
    display_name VARCHAR(255) NOT NULL,
    system_role  VARCHAR(50)  NOT NULL DEFAULT 'USER',

    CONSTRAINT uk_users_username UNIQUE (username),
    CONSTRAINT uk_users_email UNIQUE (email),
    CONSTRAINT ck_users_system_role CHECK (system_role IN ('USER', 'ADMIN'))
);

-- 2. Funds
CREATE TABLE funds (
    id          UUID PRIMARY KEY,
    name        VARCHAR(100)  NOT NULL,
    description VARCHAR(1000),
    status      VARCHAR(50)   NOT NULL,
    currency    VARCHAR(3)    NOT NULL,
    created_by  UUID          NOT NULL,
    created_at  TIMESTAMPTZ   NOT NULL,

    CONSTRAINT fk_funds_created_by FOREIGN KEY (created_by) REFERENCES users (id),
    CONSTRAINT ck_funds_status CHECK (status IN ('ACTIVE', 'CLOSED', 'ARCHIVED'))
);

-- 3. Fund Members
CREATE TABLE fund_members (
    id        UUID PRIMARY KEY,
    fund_id   UUID        NOT NULL,
    user_id   UUID        NOT NULL,
    joined_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT fk_fund_members_fund FOREIGN KEY (fund_id) REFERENCES funds (id),
    CONSTRAINT fk_fund_members_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT uk_fund_members_fund_user UNIQUE (fund_id, user_id)
);

-- 4. Fund Member Roles
CREATE TABLE fund_member_roles (
    id             UUID PRIMARY KEY,
    fund_member_id UUID        NOT NULL,
    role           VARCHAR(50) NOT NULL,
    granted_at     TIMESTAMPTZ NOT NULL,

    CONSTRAINT fk_fund_member_roles_member FOREIGN KEY (fund_member_id) REFERENCES fund_members (id) ON DELETE CASCADE,
    CONSTRAINT uk_fund_member_roles_member_role UNIQUE (fund_member_id, role),
    CONSTRAINT ck_fund_member_roles_role CHECK (role IN ('FUND_OWNER', 'FUND_MANAGER', 'FUND_INVESTOR', 'FUND_AUDITOR'))
);

-- 5. Ledger Accounts
CREATE TABLE ledger_accounts (
    id             UUID PRIMARY KEY,
    fund_id        UUID        NOT NULL,
    fund_member_id UUID,
    account_type   VARCHAR(50) NOT NULL,

    CONSTRAINT fk_ledger_accounts_fund FOREIGN KEY (fund_id) REFERENCES funds (id),
    CONSTRAINT fk_ledger_accounts_member FOREIGN KEY (fund_member_id) REFERENCES fund_members (id),
    CONSTRAINT ck_ledger_account_member_scope CHECK ((account_type = 'MEMBER_EQUITY') = (fund_member_id IS NOT NULL)),
    CONSTRAINT ck_ledger_accounts_type CHECK (account_type IN ('CASH', 'INVESTMENT', 'EXPENSE', 'REVENUE', 'MEMBER_EQUITY'))
);

-- 6. Ledger Transaction
CREATE TABLE ledger_transaction (
    id                 UUID PRIMARY KEY,
    fund_id            UUID           NOT NULL,
    created_by         UUID           NOT NULL,
    amount             NUMERIC(19, 4) NOT NULL,
    transaction_status VARCHAR(50)    NOT NULL,
    transaction_type   VARCHAR(50)    NOT NULL,
    description        VARCHAR(255),
    idempotency_key    UUID           NOT NULL,
    created_at         TIMESTAMPTZ    NOT NULL,

    CONSTRAINT fk_ledger_transaction_fund FOREIGN KEY (fund_id) REFERENCES funds (id),
    CONSTRAINT fk_ledger_transaction_created_by FOREIGN KEY (created_by) REFERENCES users (id),
    CONSTRAINT uk_ledger_transaction_fund_idempotency_key UNIQUE (fund_id, idempotency_key),
    CONSTRAINT ck_ledger_transaction_amount_positive CHECK (amount > 0),
    CONSTRAINT ck_ledger_transaction_status CHECK (transaction_status IN ('PENDING', 'COMPLETED', 'REJECTED')),
    CONSTRAINT ck_ledger_transaction_type CHECK (transaction_type IN ('DEPOSIT', 'EXPENSE', 'WITHDRAWAL'))
);

-- 7. Ledger Entry
CREATE TABLE ledger_entry (
    id                UUID PRIMARY KEY,
    transaction_id    UUID           NOT NULL,
    ledger_account_id UUID           NOT NULL,
    entry_type        VARCHAR(50)    NOT NULL,
    amount            NUMERIC(19, 4) NOT NULL,

    CONSTRAINT fk_ledger_entry_transaction FOREIGN KEY (transaction_id) REFERENCES ledger_transaction (id),
    CONSTRAINT fk_ledger_entry_account FOREIGN KEY (ledger_account_id) REFERENCES ledger_accounts (id),
    CONSTRAINT ck_ledger_entry_amount_positive CHECK (amount > 0),
    CONSTRAINT ck_ledger_entry_type CHECK (entry_type IN ('CREDIT', 'DEBIT'))
);
