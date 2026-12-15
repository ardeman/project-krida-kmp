# Relay database: backup and recovery

Everything the relay keeps about accounts is in one D1 database, `krida`: accounts, sessions,
friends, stars, cosmetics, Plus, cups, merch, testers and Partner money.

| What went wrong | Use | Reaches back |
|---|---|---|
| Wrong `DELETE` or `UPDATE`, bad deploy, damaged rows | [Time Travel](#1-go-back-in-time) | 30 days, any minute |
| Database deleted, Cloudflare account lost, or noticed too late | [Encrypted copy](#2-restore-an-encrypted-copy) | the copies you made (about 60 days) |

Time Travel is D1's own history: always on, nothing to set up. It reached back 25 days when
checked on 2026-12-15, so the account has the paid plan's 30 days (the free plan has 7).

Run every command from `relay/`, signed in with `npx wrangler login`.

## 1. Go back in time

This overwrites the live database: everything written after the chosen moment is lost.

1. Stop the cause first (revert the bad deploy), or it happens again.
2. Write down the current bookmark. It is the way back if the restore was a mistake:

   ```sh
   npx wrangler d1 time-travel info krida
   ```

3. Restore to a minute before the damage. Times are UTC, seven hours behind WIB:

   ```sh
   npx wrangler d1 time-travel restore krida --timestamp 2026-12-15T03:00:00Z
   ```

4. [Check](#3-check-after-a-restore). To undo:
   `npx wrangler d1 time-travel restore krida --bookmark <bookmark from step 2>`.

If only a few rows are wrong, correcting them by hand loses less than a restore.

## 2. Restore an encrypted copy

Restore into a new database, so nothing is overwritten.

1. Decrypt a copy to a place outside the repo:

   ```sh
   ../scripts/backup-relay-db.sh --open ~/KridaBackups/krida-<time>.sql.gz.enc ~/krida-open.sql
   ```

2. Create the database and load the copy:

   ```sh
   npx wrangler d1 create krida-restored
   npx wrangler d1 execute krida-restored --remote --file ~/krida-open.sql
   ```

3. Compare the number of accounts with what the script printed when it made the copy:

   ```sh
   npx wrangler d1 execute krida-restored --remote --command "SELECT COUNT(*) FROM users"
   ```

4. In `relay/wrangler.toml`, under `[[d1_databases]]`, set `database_name = "krida-restored"`
   and add `database_id` with the id from step 2. Push to deploy the relay.
5. [Check](#3-check-after-a-restore), then delete `~/krida-open.sql`. It holds personal data.

In a new Cloudflare account, set every relay secret again (the comments in `wrangler.toml`
name them) and the domain too. Cloudflare never shows a secret's value, so keep them in a
password manager. Without the same `PARTNER_PAYOUT_KEY`, saved payout destinations and
transfer proofs cannot be read.

## 3. Check after a restore

- `https://krida-relay.ardeman.com/v1/stats` and `/v1/testers` answer 200.
- Sign in on a phone; stars, Plus and friends are there.
- Accounts deleted after the restored moment are back: delete them again.
- Plus bought after that moment may be missing until the player uses Restore.
- Compare Partner withdrawals and merch orders with bank transfers and parcels already sent,
  so nothing is paid or shipped twice.

Open rooms, the invite inbox and the games-played totals live in Durable Objects, not in this
database. A restore does not change them and the copies do not hold them.

## Make a copy

Once, choose a long passphrase. The command asks for it and keeps it in the Mac's Keychain.
**Keep it in a password manager too: without it the copies cannot be opened.**

```sh
security add-generic-password -a krida -s krida-relay-backup -w
```

Then once a month, and before a risky database change:

```sh
scripts/backup-relay-db.sh
```

It exports the live database, checks that the copy loads, encrypts it (AES-256) into
`~/KridaBackups` (or `KRIDA_BACKUP_DIR`) and deletes copies older than 60 days. With a
run every month no copy gets older than the 90 days the privacy policy promises; if you stop
making copies, delete the old ones by hand. The relay may
answer slowly or with errors for a moment during the export. Keep one copy off this Mac as
well, and delete that one after 90 days too, for the same reason.

The copies hold names, emails and addresses. This repo is public: never commit one, and never
make one in GitHub Actions.

The way back was tried on 2026-12-15 with a local test database: export, encrypt, decrypt and
load gave the same tables, rows and triggers. It has not been tried on the live database.
