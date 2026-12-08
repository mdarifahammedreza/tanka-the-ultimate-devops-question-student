# Study guide — how to learn this repository

Read this before you touch any infrastructure. A platform engineer who doesn't understand the system
they run will break it. Plan on about **one week** of reading and experimenting before Lab 1.

## The documents

| Read | When | What you get |
|---|---|---|
| [`../README.md`](../README.md) | first | What FinLab is, how to run it, a map of the repo |
| [`GLOSSARY.md`](GLOSSARY.md) | keep open | Every fintech / DevOps term used here, in plain words |
| [`DESIGN.md`](DESIGN.md) | day 1–2 | The rules every service follows, the flows, env vars, event and webhook formats |
| [`API.md`](API.md) | day 2 | Every endpoint with a copy-paste `curl` example |
| [`DATA.md`](DATA.md) | day 3 | Every table and collection, replication and sharding |
| [`OPERATIONS.md`](OPERATIONS.md) | day 3–4 | How to look inside the running system: logs, metrics, databases, events |
| `services/<name>/README.md` | day 4–5 | One page per service: purpose, files, settings, tests |
| [`../CONTRIBUTING.md`](../CONTRIBUTING.md) | before Lab 1 | Branches, commits, running tests without installing compilers |
| [`LABS.md`](LABS.md) | after the week | The assignment and how it is graded |

## Suggested week

**Day 1 — Use it like a customer.**
Run the stack (`make up`), open http://localhost:8081 and do every flow in the README walkthrough:
two users, a transfer, a blocked transfer, a merchant payment, a refund. Then run `make smoke` and
read `scripts/smoke.sh` top to bottom. Every check matches a flow you just did by hand.

**Day 2 — Follow one request.**
Make one transfer with `curl` ([`API.md`](API.md)) and pass your own `X-Request-Id`. Find that id in
the logs of gateway, payment-svc, fraud-svc and wallet-svc ([`OPERATIONS.md`](OPERATIONS.md)). Draw the
path on paper. Compare it with the diagram in the README and with `proto/`.

**Day 3 — Follow the money and the data.**
Open `psql` on the wallet database and look at `ledger_txns` and `ledger_entries` for your transfer
([`DATA.md`](DATA.md)). Prove that the sum of all entries is zero. Look at the same rows on the replica.
Look at the `risk_events` and `deliveries` collections in MongoDB.

**Day 4 — Events and webhooks.**
Open the NATS monitor (http://localhost:8222), find the `PAYMENTS` stream and watch its message count
rise when you pay a merchant. Read `DESIGN.md` → *Webhook signature*, then read
`services/merchant-sim/src/signature.js` and check that you could verify a webhook by hand.

**Day 5 — Read the code of one service per language.**
Use each service's README as the map. For each one, answer: where does a request enter, where is input
validated, where are errors turned into gRPC status codes, where is the database touched, and how
does it shut down on SIGTERM?

**Day 6–7 — Containers and failure.**
Read every `Dockerfile` and explain each line. Stop one container at a time
(`docker compose stop fraud-svc`) and write down what the user sees, what the logs say, and what
`/readyz` returns. Start it again and watch it recover.

## Self-check questions

You are ready for the labs when you can answer these without looking:

1. Which service is the only one reachable from outside, and why is that a good idea?
2. Why does money travel as integer `amount_minor` and never as a float?
3. A client retries a transfer after a timeout. Which two mechanisms make sure the money moves once?
4. What happens, step by step, when fraud-svc returns `BLOCK`? Which tables get a row?
5. Why does wallet-svc lock both wallet rows *in id order*?
6. Which reads go to the Postgres replica, and what could a user notice if the replica lags?
7. Why is the MongoDB shard key `hashed(merchant_id)` instead of `created_at`?
8. How does a merchant know a webhook really came from FinLab and is not a replay?
9. What is the difference between `/healthz` and `/readyz`, and who should call which?
10. A payment shows `FAILED` with `risk_unavailable`. Which service was down, and why was failing
    *closed* the right choice for a payments company?
11. Where would you look first if the web app loads but every action returns 503?
12. Which secrets exist in this system, where are they read, and which ones must never be logged?
