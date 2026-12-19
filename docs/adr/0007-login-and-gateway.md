# ADR 7: Keycloak for login, one gateway in front

**Status:** accepted

## Context
`declarations` kept its own users and checked a bcrypt password on every call, about 80 ms. `payments` was a second public address.

## Decision
- Keycloak holds users and roles and signs tokens that last 5 minutes
- `gateway` is the only public way to the services. It checks tokens, limits requests and routes. It knows no business rules, not even which role may do what
- `declarations` checks the token again: signature, issuer, audience, expiry, role. Getting around the gateway gains nothing
- Network rules let a service be called only by the ones that need it. `tariff` and `risk` have no login, this is what protects them
- Bank calls pass the gateway without a token. They are signed, and `payments` checks that
- 50 requests a second per user, 100 at once, then 429. The service behind a 503 was never reached; behind a 504 it may have done the work

## What it costs
- About 6 ms per call for the extra step
- A disabled user keeps access until the token ends, up to 5 minutes
- Keycloak down: nobody new gets in. Who has a token stays in, as long as the service has Keycloak's keys in memory
- Limits are counted in the gateway's memory. Two gateways would allow twice as much, then the count belongs in Redis
- Bank calls have no limit
- Traders are known by user name, so Keycloak must not let names change
- The demo client sends the password itself, which is fine for a script only. A web page would use the authorization code flow with PKCE
