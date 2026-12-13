# Merch fulfilment

The web pages at `/merch/` and `/en/merch/` use the player's Google account.
Apple-only accounts cannot sign in yet. Keep the Worker variable `MERCH_ENABLED`
unset until legal review, consent process, inventory and Indonesian shipping are ready.
Only the literal string `true` opens new orders. Turning it off leaves cancellations open.
A guardian self-declares consent for a minor. There is no independent age or identity check.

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
