# Reverse Proxy, Security Headers, and Operational Observability Blueprint

This directory contains isolated reference configurations for placing an HTTPS-terminating reverse proxy in front of the Gym Progress Tracker React bundle and Spring Boot API. All hostnames, TLS paths, and secret placeholders are non-functional examples — never commit real domains, certificates, private keys, or credentials.

## 1. HTTP Security Headers

### API responses (emitted by Spring Boot `SecurityConfig` and early `TrustedProxyFilter` rejections)

| Header | Value | Purpose |
| --- | --- | --- |
| `Content-Security-Policy` | `default-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'` | Prevents JSON/error responses from executing scripts, loading subresources, or being framed. |
| `X-Content-Type-Options` | `nosniff` | Prevents MIME-sniffing of JSON/API payloads. |
| `X-Frame-Options` | `DENY` | Legacy clickjacking defense paired with CSP `frame-ancestors 'none'`. |
| `Referrer-Policy` | `no-referrer` | Prevents URLs or query metadata from leaking in `Referer` headers. |
| `Permissions-Policy` | `camera=(), microphone=(), geolocation=(), payment=(), usb=()` | Disables sensitive browser hardware/payment APIs by default. |
| `Strict-Transport-Security` | `max-age=31536000; includeSubDomains` | Emitted **only** when `request.isSecure()` is true (genuine TLS or verified `TrustedProxyFilter` with `X-Forwarded-Proto: https`). **Never** emitted over local plain HTTP development. |
| `Cache-Control` | `no-store` (health/429/proxy errors) / Spring Security defaults (`no-cache, no-store, max-age=0, must-revalidate` on auth/API) | Prevents shared/browser caching of authenticated or sensitive responses. |

### Production React/Vite SPA responses (emitted by the reverse proxy)

| Directive | Value | Reason |
| --- | --- | --- |
| `default-src` | `'none'` | Deny-by-default baseline for all resource types. |
| `script-src` | `'self'` | Allows only the Vite-built ES modules from the same origin. Zero `'unsafe-inline'`, zero `'unsafe-eval'`. |
| `style-src` | `'self'` | Allows only Vite-bundled stylesheets. All component `<style>` blocks were extracted into CSS files; dynamic chart coordinates use React CSSOM style properties rather than inline `<style>` tags. |
| `img-src` | `'self'` | Allows static local assets (`/favicon.svg`, `/icons.svg`). |
| `font-src` | `'self'` | Restricts fonts to same origin if added locally. |
| `connect-src` | `'self'` | Restricts `fetch()` to same-origin `/api/**`. |
| `base-uri` | `'none'` | Blocks `<base>` tag injection. |
| `form-action` | `'self'` | Allows form submissions only to the same origin. |
| `frame-ancestors` | `'none'` | Prevents clickjacking / iframe embedding. |
| `object-src` | `'none'` | Disables Flash/plugin embeds. |

**CSP exception note:** Zero `'unsafe-inline'` and zero `'unsafe-eval'` directives are used in the production SPA policy. During local Vite development (`npm run dev`), Vite's HMR client injects development scripts/styles and therefore cannot use this strict production policy; always test CSP against `vite build` (`dist/`).

## 2. Reverse Proxy Blueprints & Trusted Proxy Assumptions

Reference files:
- [nginx.conf.example](nginx.conf.example)
- [Caddyfile.example](Caddyfile.example)
- Local rehearsal implementation: [private_https_proxy.mjs](../../backend/demo/private_https_proxy.mjs)
- Environment profile & secret hardening blueprint: [CONFIGURATION_AND_PROFILES.md](../CONFIGURATION_AND_PROFILES.md)
- Monitoring & alerting blueprint: [monitoring/README.md](../monitoring/README.md)
- Strategy B cutover prerequisites (`NO-GO`): [STRATEGY_B_CUTOVER_CHECKLIST.md](../STRATEGY_B_CUTOVER_CHECKLIST.md)

Required Spring Boot settings when behind the proxy:

```yaml
server:
  address: 127.0.0.1
  forward-headers-strategy: none

gym:
  security:
    proxy:
      mode: trusted-proxy
      trusted-proxies:
        - 127.0.0.1 # Supports loopback, RFC1918 (/24../32), ::1, or RFC4193 ULA (/64../128) only
      allowed-hosts:
        - tracker.example.internal
      require-trusted-proxy: true
      shared-secret: "${GYM_PROXY_SHARED_SECRET}" # >= 32 random characters required for private-prod
      trusted-proto: https
```

Trusted proxy guarantees and assumptions:
1. Spring Boot binds strictly to `127.0.0.1` (or a private non-routable interface) and rejects direct callers (`403`) when `require-trusted-proxy: true`.
2. `server.forward-headers-strategy` stays `none`; `TrustedProxyFilter` is the sole authority for forwarded metadata and validates `Host`, `X-Forwarded-Host`, `X-Forwarded-Proto`, `X-Forwarded-Port`, `X-Proxy-Secret` (constant-time comparison), and right-to-left `X-Forwarded-For` IP parsing.
3. The reverse proxy **must** strip incoming untrusted `Forwarded`, `X-Real-IP`, `X-Forwarded-*`, and `X-Proxy-Secret` headers from clients before setting its own verified values.
4. `JSESSIONID` keeps `Secure`, `HttpOnly`, and `SameSite=Lax`, and `/api/auth/csrf` remains same-origin under one HTTPS origin without expanding CORS.
5. MySQL 8.0 stays on loopback or an isolated private subnet (`sslMode=VERIFY_IDENTITY` for remote DBs) and is never reachable from the proxy's public network.
6. Request body (`64 KB`) and upstream timeouts (`5s` connect, `25s` read/write — above the frontend's `20s` mutation timeout) limit slowloris and oversized payload abuse while `/assets/` uses `Cache-Control: public, max-age=31536000, immutable` and `index.html`/SPA fallbacks use `Cache-Control: no-cache`.
7. Trusted proxy allowlists reject public Internet CIDRs and overly broad subnets (`/0`–`/23` IPv4, `/0`–`/63` IPv6) so client subnets can never be skipped during `X-Forwarded-For` right-to-left parsing.
8. Nginx templating, version & host-header notes: [nginx.conf.example](nginx.conf.example) includes explicit `default_server` rejection blocks on ports 80 (`return 444;`) and 443 (`ssl_reject_handshake on;`, Nginx `>= 1.19.4`) plus an explicit `$server_name` HTTP-to-HTTPS redirect so untrusted `Host` values are never reflected, uses `http2 on;` (requires Nginx `>= 1.25.1`; use `listen 443 ssl http2;` on older builds), and requires restricted deploy-time templating (e.g., `umask 077` + `envsubst '${GYM_PROXY_SHARED_SECRET}'` reading from a protected secret store, never inline CLI secrets, shell history, or logs). Replace `tracker.example.internal` with your configured private hostname. Similarly, Caddy reads `{$GYM_PROXY_SHARED_SECRET}` from a restricted `0600` service environment file.

## 3. TLS Certificate Requirements

- Terminate TLS 1.2+ (prefer TLS 1.3) at the reverse proxy using a certificate issued by an enterprise/internal CA (private deployment) or trusted public CA (e.g., Let's Encrypt ACME for public deployment).
- Ensure automated renewal, strict file permissions (`0600`) on the private key, and SAN entries matching `gym.security.proxy.allowed-hosts`.
- Never commit private keys, disable TLS verification in clients/proxies, or modify system trust stores on developer machines for rehearsals.

## 4. Structured Security Audit Logging

`SecurityAuditLogger` (`com.gymtracker.security.audit`) emits single-line JSON events:

```json
{"ts":"2026-12-06T03:30:00Z","event":"AUTH_LOGIN_FAILURE","severity":"WARN","method":"POST","path":"/api/auth/login","clientRef":"ip_4f9a1c2e8b01","reason":"invalid_credentials"}
```

Events emitted:
- `AUTH_LOGIN_SUCCESS` (`INFO`, pseudonymous `userRef: "u_<id>"`)
- `AUTH_LOGIN_FAILURE` (`WARN`, identical `reason: "invalid_credentials"` for unknown user and wrong password)
- `AUTH_LOGIN_UNEXPECTED_FAILURE` (`ERROR`, `errorType` exception class name only)
- `AUTH_REGISTRATION_SUCCESS` (`INFO`, `userRef: "u_<id>"`)
- `AUTH_REGISTRATION_FAILURE` (`WARN`, `reason`: `"validation_failed"`, `"conflict"`, or `"unavailable"`)
- `AUTH_LOGOUT_SUCCESS` (`INFO`)
- `RATE_LIMIT_EXCEEDED` (`WARN`, `endpoint`, `retryAfterSeconds`)
- `CSRF_REJECTED` (`WARN`, `reason: "invalid_or_missing_csrf"`)
- `ACCESS_DENIED` (`WARN`, `reason: "forbidden"`)
- `SESSION_EXPIRED` (`INFO`, logged on `401` when an invalid/expired session cookie was presented)
- `TRUSTED_PROXY_REJECTED` (`WARN`, fixed `reason` enum)

Redaction & log-injection safeguards:
- Never logs passwords, password hashes, raw usernames, raw emails, `JSESSIONID`, CSRF tokens, cookies, `Authorization`, `X-Proxy-Secret`, or request bodies.
- `clientRef` hashes the verified remote IP with an ephemeral per-JVM `SecureRandom` salt (`SHA-256` prefix) to avoid storing raw client IPs while retaining short-term correlation.
- Control characters (`\r`, `\n`, tabs) and unsafe symbols are stripped/escaped so attacker-supplied inputs cannot forge log records.

## 5. Health & Readiness Endpoints

Spring Boot Actuator is intentionally **not** exposed. Only two minimal endpoints exist:

| Endpoint | Purpose | `200 OK` | `503 Service Unavailable` |
| --- | --- | --- | --- |
| `GET /api/health/live` | Process liveness (does not query DB) | `{"status":"UP"}` | N/A |
| `GET /api/health/ready` | Traffic readiness (checks `ApplicationReadyEvent` & `SELECT 1` with 2s timeout) | `{"status":"UP"}` | `{"status":"DOWN"}` (during startup/shutdown or DB outage) |

Both return `Cache-Control: no-store` and omit DB URLs, credentials, SQL errors, stack traces, and environment variables. Non-`GET` methods, `/api/health/details`, and `/actuator/**` remain denied. In production reverse-proxy configurations ([nginx.conf.example](nginx.conf.example), [Caddyfile.example](Caddyfile.example)), `/api/health/live` and `/api/health/ready` should be restricted to loopback and a dedicated monitoring/orchestrator subnet placeholder (e.g., `10.30.0.0/24`, distinct from trusted proxy tier `10.20.0.0/24`) so un-rate-limited `SELECT 1` readiness probes are not exposed to untrusted clients.

## 6. Local Development vs Production Comparison

| Aspect | Local Dev / Loopback Demo | Private / Production Deployment |
| --- | --- | --- |
| Frontend serving | Vite dev (`http://localhost:5173`) or loopback demo / `private_https_proxy.mjs` (`127.0.0.1`) | Nginx/Caddy serving built `frontend/dist` over HTTPS |
| TLS | None (dev) or ephemeral local OpenSSL CA (`--https-rehearsal`) | CA-signed certificate with automated rotation |
| Proxy trust | `gym.security.proxy.mode=direct` (or `trusted-proxy` in `--https-rehearsal`) | `trusted-proxy`, `require-trusted-proxy=true`, `shared-secret` |
| HSTS | Not sent on HTTP; sent in `--https-rehearsal` | Sent (`max-age=31536000; includeSubDomains`) |
| Rate limiting | Single-instance `InMemoryAuthRateLimiter` | Add edge/WAF + distributed store (e.g., Redis) if multi-instance |
| Database TLS | `sslMode=REQUIRED` on loopback disposable MySQL | `sslMode=VERIFY_IDENTITY` on private-subnet MySQL |

## 7. Remaining Public Deployment Blockers (NO-GO)

Even with security headers, reverse proxy blueprints, and structured audit logging complete, **public Internet deployment remains NO-GO** until:
1. Automated CA-signed TLS lifecycle and real browser verification against the target domain are in place.
2. Distributed/edge rate limiting (and Redis-backed sessions if scaling beyond 1 instance) replaces JVM-local state.
3. Account registration `409` enumeration mitigation, email verification, and password reset flows are implemented.
4. Production log aggregation/alerting, secrets manager integration, WAF/DDoS protection, and backup/restore drills on target infrastructure are operational.
