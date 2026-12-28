# Transaction Risk Portfolio Engine

[![CI](https://github.com/asahal7/Transaction-Risk-Portfolio-Engine/actions/workflows/ci.yml/badge.svg)](https://github.com/asahal7/Transaction-Risk-Portfolio-Engine/actions/workflows/ci.yml)

A Java and PostgreSQL service that applies buy and sell transactions to a portfolio, keeps every balance exact under concurrent load, and can explain each balance from its audit log.

**Stack:** Java 21, Spring Boot, plain SQL through `JdbcClient` (no ORM), PostgreSQL 16, Flyway, HikariCP, JUnit 5, Testcontainers, Docker, GitHub Actions.

## What it guarantees

| Guarantee | How |
|---|---|
| A request is applied at most once, however often it is retried | The caller's idempotency key is claimed with `INSERT ... ON CONFLICT` |
| A crash leaves nothing half done | Key, balance change, audit entry and stored result are one database transaction |
| No lost updates between trades and market moves | Both lock the asset's row (`SELECT ... FOR UPDATE`) before reading it |
| Money is exact | `BigDecimal` and `NUMERIC(19,4)`; amounts that do not fit are refused, not rounded |
| A balance is never negative | Checked in Java under the lock, and by a database constraint |
| Every balance can be explained | Audit entries hold the value before and after, and a version that orders them |

These hold under PostgreSQL's default `READ COMMITTED` isolation. There is no locking in Java, so several instances can share one database.

## Results

`PortfolioConcurrencyTest` sends 4,000 submissions (2,000 transactions, each sent twice) from 16 threads to a **single asset row**, the worst case for contention. Measured over 5 runs on an 8-core laptop with PostgreSQL in Docker:

| Metric | Result |
|---|---|
| Applied twice, lost or oversold | **0** |
| Repeats answered with the original result | 2,000 of 2,000 |
| Final balance compared with the audit log | Exact match in every run |
| Throughput | 1,242 to 1,730 transactions/s (median 1,637) |

`LedgerReconciliationTest` mixes buys, sells, market updates and shared idempotency keys across four assets, then rebuilds every balance from the audit log. It runs ten rounds with different seeds on every build.

## Run it

Needs Docker.

```bash
cp .env.example .env          # then choose a password
docker compose up --build --wait
```

The API is now on `http://localhost:8080`. To run the application from Maven instead, start only the database with `docker compose up -d postgres`, then `mvn spring-boot:run`.

| Variable | Default |
|---|---|
| `DB_HOST` | `localhost` |
| `DB_PORT` | `5433` |
| `DB_NAME` | `portfolio` |
| `DB_USER` | `portfolio` |
| `DB_PASSWORD` | none |

## API

| Request | Purpose |
|---|---|
| `POST /api/assets` | Add an asset |
| `GET /api/assets`, `GET /api/assets/{name}` | View assets |
| `POST /api/transactions` | Buy or sell; needs an `Idempotency-Key` header |
| `GET /api/portfolio` | Total value and weighted risk |
| `GET /api/audit-log?page=0&size=20` | Audit log, oldest first, up to 100 entries a page |

```bash
curl -X POST localhost:8080/api/assets -H 'Content-Type: application/json' \
  -d '{"name": "AAPL", "value": 1000, "risk": 0.2}'

curl -X POST localhost:8080/api/transactions -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: order-42' \
  -d '{"type": "BUY", "assetName": "AAPL", "amount": 250.50}'
```

Sending the second request again returns the same status and body, plus an `Idempotency-Replayed: true` header. Rejections are replayed too: to try again after a `422`, use a new key.

Errors use problem details ([RFC 9457](https://www.rfc-editor.org/rfc/rfc9457)) with a stable `code`:

```json
{
  "title": "Unprocessable Content",
  "status": 422,
  "detail": "Cannot sell 5000 from AAPL (only 1250.5000 available).",
  "code": "INSUFFICIENT_ASSET_VALUE",
  "auditEntryId": 2
}
```

| Status | When |
|---|---|
| 400 | Invalid field, unreadable JSON or missing `Idempotency-Key` |
| 404 | Unknown asset or URL |
| 409 | Asset already exists, or the key was used for a different request |
| 422 | Insufficient value, unknown asset in a trade, or a value above the limit |
| 503 | Database unavailable |

## Design decisions

- **The key is claimed before the asset is locked.** Two requests can share a key but name different assets, so the asset lock alone cannot stop the second one. A competing request waits for the first: if that commits, it gets the stored result; if it crashes, it goes ahead.
- **Rounding happens in one place.** Trades are never rounded. Market updates multiply, so `Money.applyRate` rounds half to even at 4 decimal places, and the audit entry stores the rate so the result can be recalculated.
- **Market updates lock assets in name order**, so two of them cannot deadlock. They run in the service layer and are not exposed through the API.
- **Risk comes from a single query**, so the total and the weights always describe the same moment.
- **Invalid requests are refused before they reach the ledger.** A `400` from the API leaves no audit entry and does not use up the key.
- **Migrations adopt existing databases.** Flyway upgrades databases created before it was added, and stops with a clear message if a value cannot be converted to exact money.

## Tests

```bash
mvn verify                    # needs Docker; coverage report in target/site/jacoco
```

To try the API by hand, import `postman/portfolio-engine.postman_collection.json` into Postman and run it from top to bottom against the Compose stack. Every request checks its own response, including the failures. From the command line:

```bash
npx newman run postman/portfolio-engine.postman_collection.json
```

Integration tests run against a real PostgreSQL. They cover migrations from the original schema, database constraints, every endpoint and error, and crashes at each step of a trade, including a lost database connection. CI runs everything on each push, including the Postman collection against the Compose stack, and shows coverage in the job summary.

## Limitations

- No authentication, so do not expose it publicly as it is.
- One portfolio per database.
- All trades on an asset wait for the same row lock, which limits throughput per asset.
- Idempotency keys are kept forever.
