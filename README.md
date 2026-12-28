
# Transaction Risk Portfolio Engine ⚙️💼

A Java-based portfolio engine focused on **correctness, state integrity, and auditable transaction processing** for financial systems.

This project simulates how real-world portfolio engines apply BUY/SELL transactions, enforce invariants, prevent duplicate execution, and clearly explain *why* a transaction was rejected — not just whether it failed.

The primary goal is to demonstrate **engineering decision-making** around immutability, idempotency, validation, and extensible system design — rather than surface-level feature output.

---

## ❓ Why this project exists

Financial systems aren’t just about calculations — they’re about **controlled state transitions**.

This project explores:
- How to safely apply buy/sell transactions to a portfolio
- How to prevent invalid or duplicate transaction execution (idempotency)
- How to maintain portfolio correctness while optimising performance
- How to make transaction failures **observable and explainable**
- How to design systems that remain extensible as complexity grows 📈

---

## 🧠 Core Concepts Demonstrated

- **Invariant Enforcement**  
  Portfolio state is protected across all operations, ensuring invalid transitions cannot corrupt system state.

- **Transaction Identity & Immutability**  
  Transactions are immutable and uniquely identified, separating transaction definition from application and enforcement logic.

- **Idempotent Application**  
  The portfolio guarantees that a transaction can only be applied once — even if the same transaction is submitted multiple times.

- **Efficient State Aggregation**  
  Portfolio value is cached and updated via deltas, reducing repeated recomputation to **O(1)** while preserving correctness.

- **Auditable & Explainable Failures**  
  Every transaction attempt is logged. Rejected transactions include structured rejection reasons rather than silent failures or unchecked exceptions.

---

## 🏗 High-Level Architecture

- **Transaction**  
  Immutable representation of a financial action (BUY / SELL), containing identity, target asset, and amount.

- **Asset**  
  Represents an individual holding with a value and a risk factor (0–1 scale).

- **RiskCalculator**  
  Computes weighted portfolio risk across all assets (each asset's value as a proportion of total portfolio value, multiplied by its risk factor). Also simulates market fluctuations by applying random ±10% changes to asset values.

- **Portfolio**  
  Backed by PostgreSQL — every operation reads/writes the database directly (no in-memory cache of asset values or totals). Solely responsible for:
  - validating transactions
  - enforcing invariants
  - applying state changes
  - preventing duplicate execution
  - recording audit entries

- **Validation & Audit Domain Objects**  
  Structured types model validation outcomes, rejection reasons, and audit entries to keep decision-making explicit and observable.

This separation ensures **clear ownership of responsibility**, a key principle in maintainable backend and financial systems 🧩.

---

## 🗄 Database

Portfolio state, applied transaction IDs, and the audit log are persisted in Postgres rather than held in memory. This means:
- State survives restarts — no rehydration step needed.
- Concurrency safety is handled at the database layer (`SELECT ... FOR UPDATE` row locks within a transaction for each `applyTransaction` call).
- Plain JDBC is used (`org.postgresql:postgresql`) — no ORM — keeping the SQL explicit.
- The schema is versioned with Flyway (`src/main/resources/db/migration`) and migrated on startup, including databases created before Flyway was added.

### Running locally

```bash
docker compose up -d        # starts Postgres on localhost:5433
mvn spring-boot:run -Dspring-boot.run.profiles=demo   # migrates the schema, then runs the console demo
```

Connection settings are read from environment variables (with sensible defaults matching `docker-compose.yml`):

| Variable      | Default     |
|---------------|-------------|
| `DB_HOST`     | `localhost` |
| `DB_PORT`     | `5433`      |
| `DB_NAME`     | `portfolio` |
| `DB_USER`     | `portfolio` |
| `DB_PASSWORD` | `portfolio` |

Tests use [Testcontainers](https://testcontainers.com/) to spin up a throwaway Postgres instance automatically — no manual setup needed for `mvn test`, but Docker must be running.

---

## 🧪 Example Usage

```java
Portfolio portfolio = new Portfolio(dataSource); // or inject the Portfolio bean

portfolio.addAsset(new Asset("AAPL", 1000, 0.2));

Transaction buy  = new Transaction(Transaction.Type.BUY,  "AAPL", 1000);
Transaction sell = new Transaction(Transaction.Type.SELL, "AAPL", 500);

portfolio.applyTransaction(buy);
portfolio.applyTransaction(sell);

double totalValue = portfolio.getTotalValue();
double risk = RiskCalculator.calculatePortfolioRisk(portfolio);
``` 

---

## ✅ Portfolio Guarantees

The portfolio guarantees:
- Transactions are applied at most once
- State remains consistent after every operation
- Invalid transactions are rejected with clear reasoning
- Every transaction attempt is auditable

---

## 📊 Results: concurrency stress test

[`PortfolioConcurrencyTest`](src/test/java/com/abdimaalik/portfolio/model/PortfolioConcurrencyTest.java) runs **4,000 transaction submissions from 16 threads against a single asset row in a real Postgres instance** (Testcontainers). It is the worst case for contention. Every transaction is submitted twice, back-to-back, so each one races a duplicate of itself. Sells are sized to keep the balance near zero, so many sells would overdraw the asset.

| Metric | Result (typical run) |
|---|---|
| Submissions | 4,000 (2,000 unique × 2) |
| Applied | ~1,810 |
| Rejected: insufficient value | ~455 |
| Duplicates rejected (audited) | ~1,735 |
| **Double-applied transactions** | **0** |
| **Lost updates** (final balance vs. ledger) | **0**: reconciles exactly |
| **Oversells** (balance below zero) | **0** |
| **Unaudited submissions** | **0**: every attempt has an audit entry |
| Unexpected errors | 0 |
| Throughput | 342–433 tx/s across 5 runs (8-core laptop, Docker Desktop) |

All of these invariants are checked against the database after every run, not just logged. Throughput is limited on purpose by the setup: every write goes to one row lock, and these numbers were measured before connection pooling was added, when each call opened a new JDBC connection.

Run it with `mvn test -Dtest=PortfolioConcurrencyTest`.

---

## 🛠 Technologies Used

- Java 21
- Spring Boot, with HikariCP connection pooling
- PostgreSQL (via plain JDBC, no ORM)
- Flyway for schema migrations
- Docker / Docker Compose for local development
- Testcontainers for integration testing
- Object-Oriented Design
- Invariant-based system design

---

## ⚖️ Design Trade-offs & Decisions

**Why immutability for transactions?**  
Prevents accidental mutation and ensures transaction history is reliable.

**Why centralise enforcement in `Portfolio`?**  
Keeps all state mutation and invariants in one authoritative location.

**Why validate instead of throwing for expected failures?**  
Expected failures are part of normal system behaviour and should be observable, not exceptional.

**Why no in-memory cache of portfolio state?**  
Postgres is the single source of truth — every read and write goes straight to the database. This avoids drift between memory and storage, and lets correctness (e.g. `SELECT ... FOR UPDATE` row locks) be enforced by the database during concurrent access.

These decisions mirror patterns used in real-world backend and financial systems.

---

## 🔮 Future Improvements

- More advanced risk and exposure models
- Transaction reversal / replay
- External API layer (REST)

---

## 🎯 What this project demonstrates

This project is less about output and more about **how systems should behave under constraints**.

It reflects how I think about:
- Backend correctness  
- State ownership  
- Defensive design  
- Auditable systems  
- Scalable abstractions  
