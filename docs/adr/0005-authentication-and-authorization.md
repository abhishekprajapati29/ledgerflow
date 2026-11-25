# ADR-0005: Authentication and authorization

**Status:** Accepted

## Decision
- **Access token:** a JWT signed with HS256, valid for 15 minutes, carrying `sub` (username) and
  `role`. The API validates it with Spring Security's resource server. No server-side session.
- **Refresh token:** 256 random bits, stored only as a SHA-256 hash, valid for 7 days, sent in an
  `HttpOnly; Secure; SameSite=Strict` cookie scoped to `/api/v1/auth`. JavaScript cannot read it,
  so an XSS bug cannot steal it, and browsers do not attach it to cross-site requests, so the refresh
  endpoint is not exposed to CSRF.
- **Rotation with reuse detection:** every refresh issues a new token and marks the old one as
  replaced. If a replaced token is presented again, someone kept a copy, so every token of that user
  is revoked and the event is audited. (The approach recommended by the OAuth 2.0 Security BCP.)
- **Roles:** `CUSTOMER` owns accounts and moves only their own money. `OPERATOR` sees all accounts,
  can freeze and unfreeze them and reads the audit log, but **cannot move customer money**
  (separation of duties).
- **Ownership:** someone else's account or transfer answers `404`, the same as a missing one, so ids
  cannot be probed. Ownership for transfers is checked on the locked rows inside the transaction.
- **Idempotency keys are scoped per user** (`UNIQUE (initiated_by, idempotency_key)`). With global keys,
  one user could send another user's key and receive their transfer back as a "replay".
- **Login:** an unknown username still runs one bcrypt comparison, so response time does not reveal
  which usernames exist, and both failures return the same message.
- **Audit log:** registrations, logins (successful and failed), token reuse, money movements and
  account freezes are written to `audit_events` in the same transaction as the action.

## Why HS256 and not RS256?
One service both issues and verifies tokens, so a shared secret is enough. If other services need to
verify tokens, switch to RS256 and publish a JWKS endpoint; only `SecurityConfig` changes.

## Consequences
- Access tokens cannot be revoked before they expire (15 minutes at most). Freezing an account takes
  effect immediately because it is checked on every money movement, not in the token.
