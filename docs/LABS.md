# FinLab DevOps Capstone — Labs

You are the platform team for **FinLab**, a payments company. The developers handed you eight services
(seven backends in five languages plus a React web app) and a working `docker compose` setup. Nothing else exists yet:
no Kubernetes manifests, no pipelines, no cloud, no monitoring. **You build all of it.** Your job: ship them safely, keep them observable, and recover when things break.

Read [`DESIGN.md`](DESIGN.md) first. Every lab has **acceptance criteria**. A lab is done only when you can
demonstrate every criterion live (or show the CI run / screenshot asked for).

> Golden rule: **everything is code.** No change made by clicking in a console counts unless it is
> also in git.

---

## Lab 0 — Run it locally
- `cp .env.example .env`, then `make up`, then `make smoke`. Open the web app at http://localhost:8081.
- Read one request end to end: take the `X-Request-Id` from a gateway response and find it in the logs of
  gateway, payment-svc, fraud-svc and wallet-svc (`make logs s=<svc>`).

**Accept:** smoke prints `all 18 checks passed`; you can explain which service wrote each log line.

## Lab 1 — Git & GitHub workflow
- Protect `main`: PRs only, 1 review, CI must pass, linear history.
- Add `CODEOWNERS` (one owner per service folder), a PR template, and Conventional Commit messages.
- Work only on feature branches: `feat/…`, `fix/…`, `ci/…`.

**Accept:** a direct push to `main` is rejected; every merged PR has a green CI run.

## Lab 2 — Docker
- For each `services/*/Dockerfile` explain every stage. Measure image sizes (`docker images finlab/*`).
- Make the two largest images ≥30% smaller without breaking `make smoke`.
- Prove each container runs as non-root and has no shell where none is needed.
- Scan all images: `trivy image --severity HIGH,CRITICAL finlab/<svc>:dev`.

**Accept:** a size before/after table, zero fixable CRITICAL CVEs, and `docker inspect` showing a non-root user.

## Lab 3 — Data layer: replication & sharding
- Postgres: prove the wallet replica is streaming (`pg_stat_replication` on the primary,
  `pg_is_in_recovery()` on the replica). Measure the replication lag.
- **Failover drill:** stop `pg-wallet`, promote the replica (`pg_ctl promote` / `SELECT pg_promote()`),
  point wallet-svc at it, and run `make smoke` again. Write down what broke and why.
- Mongo: `make up-ha`, then show `sh.status()` and how `notify.deliveries` is distributed across the shards.
  Explain why the shard key is `hashed(merchant_id)` and not `created_at`.
- Backups: script a `pg_dump` and a `mongodump`, then restore both into fresh containers.

**Accept:** failover runbook (markdown); restored data passes a balance check: the sum of all ledger entries is 0.

## Lab 4 — CI with GitHub Actions
- Pipeline per PR: proto lint + breaking check, lint + test per language, image build + Trivy scan,
  compose e2e (`scripts/smoke.sh`).
- Only build services whose folder changed (path filters), and pin every third-party action to a commit SHA.
- On `main`: push images to GHCR tagged with the commit SHA (never only `latest`).

**Accept:** a PR touching only `services/gateway` runs only gateway jobs, plus e2e.

## Lab 5 — CI with Jenkins
- Run Jenkins in Docker with Docker-in-Docker or a socket-mounted agent.
- Re-implement the same gates as Lab 4 in a declarative `Jenkinsfile`, with parallel stages and credentials
  coming from the Jenkins credential store.

**Accept:** one green Jenkins build and one red one (an intentionally failing test) with readable output.

## Lab 6 — Kubernetes (kind / minikube, NodePort)
- Write `deploy/k8s/` with Kustomize: a `base/` plus `overlays/dev` (kind) and `overlays/prod` (cloud).
  - Postgres primary + streaming replica, Mongo, NATS (JetStream) and Redis as StatefulSets with PVCs.
  - Every service is a Deployment + Service with probes, resource requests and limits, non-root, and a read-only root fs.
  - Config in a ConfigMap and secrets in a Secret; no value is baked into an image.
  - Expose the web app (NodePort 30200) and the gateway (NodePort 30180) on kind.
- Run `scripts/smoke.sh` against the NodePorts (`GATEWAY=… MERCHANT_SIM=… WEB=…`).
- For every Deployment, explain `startupProbe` vs `livenessProbe` vs `readinessProbe`, and why the
  gateway's readiness depends on its backends.
- Add **NetworkPolicies**: default-deny in `finlab`, then allow only the paths in DESIGN.md. For example,
  only payment-svc and gateway may reach wallet-svc:50051.
- In the prod overlay, add an HPA and a PodDisruptionBudget for gateway, payment-svc and wallet-svc. Load-test with `k6` or `hey` and watch them scale.

**Accept:** smoke still passes with NetworkPolicies on, and `kubectl exec` from merchant-sim to `pg-main:5432` fails.

## Lab 7 — Terraform on AWS
- Write `infra/terraform/aws` (use the community `vpc` and `eks` modules, pinned). Create the S3 state bucket + DynamoDB lock table first and enable the remote backend.
- Apply in a sandbox account: VPC (3 AZ), EKS, managed node group, EBS CSI driver.
- Add a monthly **AWS Budget** alarm and tag everything. `terraform destroy` when done.

**Accept:** `plan` shows no changes after apply; you can log in with `kubectl` via the output command; you
have a cost estimate.

## Lab 8 — GitOps with Argo CD
- Install Argo CD (pinned version) and write an `AppProject` + `Application` that watches `deploy/k8s/overlays/<env>` with automated sync, prune and self-heal.
- Prove self-heal: `kubectl scale deploy user-svc --replicas=0` and watch Argo CD revert it.
- Release flow: CI bumps the image tag in git, and Argo CD syncs. Nobody runs `kubectl apply` in prod.

**Accept:** commit history shows bot-made release commits, and each one matches an Argo CD sync.

## Lab 9 — Deployment strategies
| Strategy | Where | Try it |
|---|---|---|
| Rolling update | every Deployment | change an env var, then watch `maxSurge 1 / maxUnavailable 0` |
| Canary | gateway (Argo Rollouts) | ship a new tag; watch 25% → 50% → 100% with Prometheus analysis |
| Blue-green | payment-svc (Argo Rollouts) | test the preview service, then `kubectl argo rollouts promote payment-svc` |

- **Bad release drill:** ship a gateway build that returns 500 on `/v1/wallets` and show the canary
  analysis aborting it automatically.
- Explain why canary would *not* split traffic properly on payment-svc: gRPC uses long-lived HTTP/2
  connections and there is no service mesh.

**Accept:** a recording or screenshots of an automatic canary abort and a manual blue-green promote + rollback.

## Lab 10 — Observability (Prometheus, Grafana, Loki, Alloy)
- Install Prometheus, Loki, Alloy and Grafana with Helm (values files in git, chart versions pinned).
- Every service exposes `/metrics`; make Prometheus scrape them. Ship pod logs through Alloy to Loki and parse the JSON log lines.
- Build a **FinLab — Service Overview** dashboard *as code* (provisioned, not clicked): request rate, error rate, p95 latency per service, webhook deliveries, and a logs panel filterable by `request_id`.
- Using only Grafana, trace one failed payment from the gateway down to the wallet log line (`request_id` variable).
- Add alert rules:
  - payment error rate > 2% for 5 minutes;
  - p95 gateway latency > 500 ms;
  - webhook FAILED deliveries > 0;
  - replica lag > 30 s.
- Define one **SLO** (for example 99.5% of transfers succeed over 30 days) and its error-budget panel.

**Accept:** each alert fires at least once in a controlled test, with a screenshot of it firing.

## Lab 11 — Security pass
- Rotate `INTERNAL_TOKEN` and `JWT_SECRET` with zero downtime. Explain your order of operations.
- Keep secrets out of git entirely: use a real store (External Secrets + AWS SSM, or Sealed Secrets).
- Replace the shared internal token with mTLS between services (cert-manager), as a stretch goal.

**Accept:** no secret value appears anywhere in git (`gitleaks detect` passes).

---

## Grading (100)
| Area | Points |
|---|---|
| Labs 0–3 (local, git, Docker, data) | 20 |
| Labs 4–5 (CI) | 15 |
| Labs 6–7 (K8s, Terraform) | 20 |
| Labs 8–9 (GitOps, deployment strategies) | 20 |
| Lab 10 (observability + alerts + SLO) | 15 |
| Lab 11 + runbooks/docs quality | 10 |

Runbooks, diagrams and a short demo video are part of the submission. Explaining why you did something
earns as much credit as getting it to work.
