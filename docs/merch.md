# Merch fulfilment

**Redemption is closed since 2026-12-15** and the page shows the catalogue as coming soon
([decisions.md](decisions.md)). To open it, set `MERCH_ENABLED = "true"` in
`relay/wrangler.toml` and `open = true` in `web/src/components/Merch.astro`, and restore the
weekly cup line in `web/src/components/Home.astro` and the "not open yet" line on the two cup
rules pages.

The web pages at `/merch/` and `/en/merch/` show the catalogue to everyone and sign in with
the player's game account, Apple or Google, to redeem.

Sign in with Apple on the web needs a one-time setup in Apple Developer, or the Apple button
only says it is not available yet:

1. Identifiers → Services IDs → new, e.g. `com.ardeman.krida.web`. Enable Sign in with Apple
   and set the **primary App ID to `com.ardeman.krida`**. Without that grouping Apple gives
   a different user id on the web and players get a second, empty account.
2. Domain `krida-relay.ardeman.com`, return URL
   `https://krida-relay.ardeman.com/v1/auth/apple/callback`.
3. Set `APPLE_SERVICES_ID` under `[vars]` in `relay/wrangler.toml` to that id and deploy.

The web flow asks Apple for no name or email and needs no key. An account first made on
the web has no Apple refresh token, so deleting it cannot revoke at Apple. The owner turned
`MERCH_ENABLED` on under `[vars]` in `relay/wrangler.toml` on 2026-12-14 (a dashboard value
would be lost on the next deploy) and off on 2026-12-15. Only the literal string `true` opens new orders. Turning it off leaves cancellations open.
A guardian self-declares consent for a minor. There is no independent age or identity check.

The owner signs in with the owner email and ships or cancels orders in the queue on `/merch/`,
with an emailed code. The steps below do the same by hand.

In the private D1 console, list pending orders. Shipping JSON includes the shirt size
(S, M, L or XL). Keep addresses out of logs, tickets and chat.

```sql
SELECT id, sku, shipping FROM merch_orders WHERE status='pending' ORDER BY created;
```

Pack the item. At handoff, substitute the selected UUID below. Release the parcel only
if the update returns a row. A player could have cancelled while you were packing.

```sql
UPDATE merch_orders SET status='shipped' WHERE id='<uuid>' AND status='pending' RETURNING id;
```

For an unavailable item, use the same update with `SET status='cancelled'`.
D1 triggers refund the stored cost on cancellation and clear shipping on either transition.
Never reopen an order or adjust the balance manually. Account deletion removes outstanding
orders and points. Test locally with Node 22.18+ in relay using
`node --test scripts/test-merch.mjs` and `npm run smoke:accounts`.
