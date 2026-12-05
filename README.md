# Account Transfers & Ledger

A small full-stack app for a retail banking operations team: list accounts, move money between
them, and browse each account's transaction history.

- **Backend:** Java 17+, Spring Boot 3.3, Spring Data JPA, H2 (in-memory), seeded by SQL script
- **Frontend:** Angular 18 (standalone components, reactive forms, signals)

```
ledger-app/
├── backend/            Spring Boot REST API + tests
│   └── src/main/resources/{schema.sql, data.sql}   ← schema + seed script
├── frontend/           Angular app
└── docker-compose.yml  one-command startup
```

---

## Quick start (one command)

Requires Docker.

```bash
docker compose up --build
```

- App: http://localhost:4200
- API: http://localhost:8080 (e.g. `curl localhost:8080/accounts`)

The database is in memory, so every restart begins again from the seed data.

## Running without Docker

**Backend** (JDK 17+ and Maven 3.9+):

```bash
cd backend
mvn spring-boot:run          # http://localhost:8080
```

**Frontend** (Node 18.19+ / 20 / 22):

```bash
cd frontend
npm install
npm start                    # http://localhost:4200
```

`npm start` runs `ng serve` with `proxy.conf.json`, which forwards `/api/*` to `http://localhost:8080/*`.
In Docker, nginx does the same forwarding, so the browser always talks to one origin.

## Running the tests

```bash
cd backend
mvn test
```

The tests run against the real in-memory database (not mocks) so that transactions, row locks
and constraints behave as in production.

| Test class | Covers |
|---|---|
| `TransferServiceTest` | Every rejection case (zero/negative/missing amount, >2 decimals, same account, insufficient funds, unknown account, currency mismatch) and that a rejected transfer leaves balances and ledger untouched; happy path writes one DEBIT and one CREDIT; **balance conservation** over 300 random transfers (sum unchanged, nothing negative, every balance explained by its ledger); **concurrency** (20 parallel transfers against a balance that covers only 10 → exactly 10 succeed; 40 opposing A↔B transfers → no deadlock); **idempotency** (retry, reuse with a different payload, 10 concurrent retries → money moves once). |
| `AccountCreationTest` | Extra feature: opening an account returns 201, writes one "Opening balance" CREDIT (none for 0), the new account can send and receive transfers, and blank name / negative / >2-decimal balances are rejected. |
| `ApiIntegrationTest` | HTTP status codes and error bodies, validation messages, idempotent replay over HTTP, pagination order, type/date filters, bad query parameters, and that the seed data is internally consistent. |

---

## API

All errors use [RFC 7807](https://www.rfc-editor.org/rfc/rfc7807) `application/problem+json` with
an extra stable `code` (and `errors` per field for validation failures):

```json
{ "status": 422, "title": "Unprocessable Entity", "code": "INSUFFICIENT_FUNDS",
  "detail": "Insufficient funds: account EG-0001-0004 has 0.00 EGP but the transfer needs 10.00." }
```

### `GET /accounts`
Accounts with current balances, ordered by id. (`GET /accounts/{id}` returns one.)

### `POST /transfers`

```bash
curl -i -X POST localhost:8080/transfers \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: 7d1c1f0e-6d2a-4a3c-9a55-1d1f0b0c9e11' \
  -d '{"sourceAccountId":1,"destinationAccountId":2,"amount":150.25}'
```

| Result | Status | `code` |
|---|---|---|
| Created | 201 + `Location` | – |
| Replay of an earlier request with the same key | 200 + `Idempotent-Replayed: true` | – |
| Missing field / amount ≤ 0 / > 2 decimals | 400 | `VALIDATION_FAILED` |
| Source = destination | 400 | `SAME_ACCOUNT` |
| Unknown account | 404 | `ACCOUNT_NOT_FOUND` |
| Insufficient funds | 422 | `INSUFFICIENT_FUNDS` |
| Different currencies | 422 | `CURRENCY_MISMATCH` |
| Same key, different payload | 409 | `IDEMPOTENCY_KEY_REUSED` |

### `POST /accounts` (extra, not in the brief)
Opens a new EGP account so a reviewer can test with their own accounts, not only the four seeded ones.

```json
{ "ownerName": "Nasr Mohamed", "openingBalance": 1000.00 }
```

`201 Created` with a `Location` header and the account (a generated number like `EG-4821-0937`).
A positive opening balance is recorded as an "Opening balance" CREDIT, exactly like the seeded
accounts, so the balance still equals the sum of the ledger. Blank name, negative balance or more
than 2 decimals → `400 VALIDATION_FAILED`.

### `GET /accounts/{id}/transactions`

| Param | Default | Notes |
|---|---|---|
| `page` | `0` | zero-based |
| `size` | `20` | 1–100 |
| `from`, `to` | – | `yyyy-MM-dd`, **inclusive**, UTC calendar days |
| `type` | – | `DEBIT` (money out) or `CREDIT` (money in) |

Newest first. Response:
`{ "content": [...], "page": 0, "size": 20, "totalElements": 3, "totalPages": 1 }`

---

## Design notes

### Atomic debit and credit
`TransferProcessor.execute` runs in a single `@Transactional` database transaction: debit the
source, credit the destination, insert the transfer row, insert two ledger rows. Any exception
rolls everything back, so money is never debited without being credited. A database `CHECK
(balance >= 0)` is a last line of defence on top of the application check.

### Two concurrent transfers from the same account (stretch)
Both account rows are locked with `SELECT … FOR UPDATE` (JPA `PESSIMISTIC_WRITE`) **before** the
balance is read. A second transfer from the same account blocks until the first commits, then
reads the *updated* balance. With 100 left, two simultaneous withdrawals of 80 therefore give one
success and one `INSUFFICIENT_FUNDS`, never a balance of −60.

Locks are always taken in ascending account-id order, so A→B and B→A at the same moment cannot
deadlock. Both behaviours are covered by tests.

I chose pessimistic locking over optimistic (`@Version` + retry) because transfers on one hot
account (e.g. a payroll account) are exactly the case where optimistic locking would retry a lot.
The lock is held only for a few short statements.

### Idempotency keys (stretch)
The client sends an `Idempotency-Key` header. The key is stored on the transfer row under a
unique index.
- Same key and same payload → the original transfer is returned (200) and no money moves.
- Same key and a different payload → 409.
- Two identical requests at the same instant: they serialise on the account locks, and the
  second one finds the first's committed row. If two requests with the same key but different
  accounts race, the unique index lets only one insert succeed; the other rolls back and
  `TransferService` returns the winner's result.

The Angular form creates a key per submission and reuses it if the operator presses *Transfer*
again after a network error. Editing the form generates a new key.

### Ledger
Every transfer writes a DEBIT row on the source and a CREDIT row on the destination, each with
`balance_after`. Opening balances are seeded as CREDIT rows, so each account's balance always
equals the sum of its ledger. A test checks this.

### Frontend
- **Accounts:** table of balances, with links to history and to a transfer pre-filled with that account.
  A **+ New account** button (extra) opens a small form for owner name and opening balance.
- **Transfer:** reactive form with client-side checks (required, > 0, ≤ 2 decimals, different
  accounts, amount ≤ shown balance). Server errors appear in a banner using the server's `detail`
  text. Balances refresh after every attempt.
- **History:** date-range and type filters, page navigation, page-size selector.
- **Every view** has loading, empty and error states, and the error states have a retry button.

---

## Assumptions

- A single currency per transfer: both accounts must share a currency (no FX). The seed uses EGP.
- Amounts are decimals with at most 2 places, stored as `DECIMAL(19,2)` / `BigDecimal`, never floating point.
- No overdrafts: a balance can reach exactly 0 but not below.
- Date filters are calendar days in **UTC**, and both ends are inclusive. The UI shows times in UTC for consistency.
- No authentication. This is an internal ops tool, and auth was out of scope.
- Only successful transfers are stored. A rejected request can be retried with the same idempotency key.
- Account creation was not requested, so I added it as a small extra: EGP only, and the opening
  balance is treated as an external deposit (it is the only way money enters the system apart from the seed).
- In-memory H2 keeps setup to zero. Swapping to Postgres only needs the datasource URL and driver;
  the SQL is standard, and `SELECT … FOR UPDATE` behaves the same.

## What I would do with more time

- **Postgres + Flyway** migrations instead of an in-memory DB with `schema.sql`, plus Testcontainers for tests.
- **Frontend tests:** component tests for the form validation and the error states, and a Playwright end-to-end test.
- **Idempotency-key expiry** (e.g. 24 h) and also storing *rejected* outcomes for full replay semantics.
- **Auth and audit:** who initiated each transfer, maker/checker approval above a threshold.
- **OpenAPI/Swagger** docs generated from the controllers.
- **Observability:** structured logs with a correlation id, metrics for transfer latency and rejection reasons.
- **Money as minor units** (long cents) or a `Money` value type to make currency handling explicit.
- **Cursor-based pagination** for very large histories, and a CSV export.
