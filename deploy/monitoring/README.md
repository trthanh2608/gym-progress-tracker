# Operational Monitoring and Alerting Blueprint

This document defines how operators should monitor Gym Progress Tracker security events and health probes in a private deployment.

> **Status Distinction (Important):**
> - **Implemented locally:** `SecurityAuditLogger` (`com.gymtracker.security.audit`), Logback file/console separation and rotation (`logback-spring.xml`), `/api/health/live`, and `/api/health/ready`.
> - **Configuration templates:** `application-private-prod.yml`, `deploy/reverse-proxy/nginx.conf.example`, and `deploy/reverse-proxy/Caddyfile.example`.
> - **Proposed external integrations (Documentation Blueprint Only):** Log shipping (Filebeat / Fluent Bit / Promtail -> SIEM / ELK / Loki), health probe scrapers, and PagerDuty/Slack alert rules are **NOT implemented or tested** in this repository. Local verification requires **zero** external services or online accounts.

---

## 1. Monitored Telemetry Sources

| Source | Format & Location (`private-prod`) | Sensitive Data Policy |
| --- | --- | --- |
| `com.gymtracker.security.audit` | Single-line JSON in `${GYM_LOG_DIR}/gym-tracker-security-audit.log` and stdout | Never logs passwords, hashes, session IDs, CSRF tokens, cookies, raw usernames/emails, or proxy secrets. Uses salted `clientRef` (`ip_<12hex>`) and `userRef` (`u_<id>`). |
| `GET /api/health/live` | HTTP `200 {"status":"UP"}` (`Cache-Control: no-store`) | No DB call, no config/env/version exposure. |
| `GET /api/health/ready` | HTTP `200 {"status":"UP"}` or `503 {"status":"DOWN"}` (`Cache-Control: no-store`) | Checks `acceptingTraffic` gate and `SELECT 1` (2s timeout). Never exposes JDBC URL, SQL errors, or stack traces. |

---

## 2. Example Alert Conditions and Operator Interpretation

Because external alerting pipelines are not yet wired into this repository, the thresholds below serve as a starting blueprint when integrating a log collector or uptime prober:

| Alert Name | Source / Signal | Example Trigger Condition | Severity | What It Means & Recommended Action |
| --- | --- | --- | --- | --- |
| **Readiness Outage** | `GET /api/health/ready` | Status `!= 200` (`503 DOWN` or connection refused) for `>= 2` consecutive checks (`>= 30s`) | **Critical** | Backend is still starting, shutting down, or lost connectivity to MySQL. Remove instance from proxy pool; inspect MySQL availability, TLS cert validity, and DB pool health without exposing DB credentials. |
| **Liveness Failure** | `GET /api/health/live` | Non-200 or TCP timeout for `>= 3` consecutive checks | **Critical** | JVM process is unresponsive, crashed, or hung. Restart container/service and inspect stderr/heap diagnostics. |
| **Rate Limit Spike** | `RATE_LIMIT_EXCEEDED` | `>= 10` events in `5m` across one `clientRef` or `>= 50` global events in `5m` | **High / Warning** | Possible credential stuffing, brute-force login, or automated account registration probing (`/api/auth/login`, `/api/auth/register`, `/api/auth/csrf`). Verify reverse proxy forwarding rules and consider edge IP throttling. |
| **Trusted Proxy Boundary Rejection** | `TRUSTED_PROXY_REJECTED` | `>= 1` `untrusted_peer` or `>= 5` `invalid_*` events in `5m` | **High** | Either a client bypassed the reverse proxy attempting direct backend access (`untrusted_peer`), forwarding headers/proxy secret are misconfigured, or spoofed `Host` / `X-Forwarded-*` headers were injected. Immediately verify firewall isolation and reverse proxy header stripping. |
| **Repeated Login Failures** | `AUTH_LOGIN_FAILURE` | `>= 15` events in `5m` from one `clientRef` or `>= 100` globally in `10m` | **Warning** | Sustained password guessing below/alongside rate limits, or users failing login after a deployment/credential change. Correlate `clientRef` (remember `clientRef` salt rotates per JVM restart). |
| **Unexpected Auth Backend Errors** | `AUTH_LOGIN_UNEXPECTED_FAILURE` or `AUTH_REGISTRATION_FAILURE` (`reason=unavailable`) | `>= 1` event (`unavailable`) or `>= 3` unexpected failures in `5m` | **High** | Authentication or registration hit an unexpected runtime/database error rather than invalid credentials or normal 409 conflicts. Check application error logs and DB health immediately. |
| **CSRF / Access Denied Spike** | `CSRF_REJECTED` / `ACCESS_DENIED` | `>= 20` events in `5m` from a single `clientRef` | **Medium** | Cross-site request forgery probes, stale frontend tabs after cookie/session expiry, or unauthorized IDOR probing across user-owned workout/nutrition endpoints. |
| **Session Expiry Surge** | `SESSION_EXPIRED` | Unusual spike shortly outside normal `30m` idle timeout windows | **Info / Low** | May indicate unexpected backend restarts (in-memory JVM sessions cleared), proxy cookie stripping, or normal morning traffic with stale browser tabs. |

---

## 3. Recommended Production Integration Steps (Future Task)

1. Point a read-only log forwarder (e.g., Fluent Bit or Vector with restricted filesystem read permissions) at `${GYM_LOG_DIR}/gym-tracker-security-audit.log` parsing each line as JSON directly.
2. Configure the reverse proxy or internal synthetic prober to poll `/api/health/ready` every 10–15 seconds and `/api/health/live` every 10 seconds from the private management subnet only.
3. Configure disk-usage monitoring on the log partition (`GYM_LOG_APP_TOTAL_SIZE_CAP` + `GYM_LOG_AUDIT_TOTAL_SIZE_CAP` keep JVM log growth bounded, but host `/var` or Windows volume alarms remain essential).
4. Restrict read access to audit log archives so only security/operations operators can view security event history.
