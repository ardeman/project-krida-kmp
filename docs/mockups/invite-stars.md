# Stars for inviting friends

Approved by the owner and built 2026-12-16 (relay and `/ajak/`). Goal: give teens (13–17) a reason to invite
friends, without paying cash to minors. Commission rules stay as they are
([decisions.md](../decisions.md), Krida Partner).

## Idea

An invited friend who really plays earns stars for both sides. No purchase is involved, and
nobody is asked their age: every Partner gets the stars, and cash withdrawal stays 18+.

| Who | Reward | When |
|---|---|---|
| Inviter | 50 ★ | The friend becomes active |
| Friend | 30 ★ | Same moment |

Shop items cost 60–120 ★, so two active friends buy one item. At most **5 paid friends per
inviter per calendar month** (250 ★, less than one day's 275 ★ cap). Later friends still
count for commission, but give the inviter no stars; the friend still gets theirs.

Commission is **not** converted into stars. That would put a rupiah price on stars, and stars
are never sold.

## When a friend is active

All of these, checked by the relay:

1. Signed in with Google or Apple, with the inviter's `KR-` code on the account.
2. The game account was made at most 7 days before the code was entered. Old players earn
   commission as today, not stars.
3. Finished at least one game on **3 different days** after the code, within 30 days. Days use
   the relay's clock at arrival, so a phone cannot send three days at once. Games against the
   computer count; nobody has to buy, watch an ad, rate or review.

## Against fake accounts

- Three separate days per account, plus the monthly cap: the most a cheat gains is 250 ★ a month.
- Each friend account pays once, ever. The inviter's own linked game account cannot use the code.
- Stars cannot be withdrawn, sold, sent to others or used for merch.
- No IP or device check at first: siblings share Wi-Fi and phones, and it would mean more data
  about minors. Reconsider if the owner's list shows abuse.
- The Invite list for staff shows active friends and stars paid per code. Staff can stop
  stars for one code without touching its commission.

Known gap: someone with many Google accounts can still farm the cap, and deleting an account
and signing in again makes it new. The cap keeps the damage small.

## Where it shows

- **`/ajak/` first** (no app release): a card "Bintang ajakan" with friends active, friends on
  the way and stars received. The stars go to the linked game account; without a link
  they wait, and the card asks to link.
- **App later:** a message when the stars arrive, and a share button for the `KR-` code. In the
  first version the new balance simply appears at the next sync.

| id | en |
|---|---|
| Ajak teman main, dapat bintang | Invite friends, get stars |
| Temanmu main di 3 hari berbeda, kamu dapat 50 bintang dan dia dapat 30. | When your friend plays on 3 different days, you get 50 stars and they get 30. |
| Sedang jalan: {n} teman | On the way: {n} friends |
| Hubungkan akun game untuk menerima {n} bintang. | Link your game account to receive {n} stars. |
| Bulan ini sudah 5 teman. Bintang ajakan mulai lagi bulan depan. | 5 friends this month. Invite stars start again next month. |

## Promotion

- Two separate campaigns: stars for everyone 13+, commission for 18+. Star posts never mention
  money, and no post is aimed at children under 13 (Play target audience is 13+).
- Say "play together", never "get your friends to buy".
- Reward playing, never installs, ratings or reviews. Google Play bans inflating installs and
  incentivized ratings and reviews; Apple allows rewards for actions inside the app.

## Build notes

- Relay table `invite_rewards` (friend, partner, month, inviter's stars, active date, payment
  id), one row per friend. Friend ID is replaced on account deletion, like `detachBuyer` does for orders.
- Active days come from the `finish:` keys in `progress_grants` and their `created_at`; check on
  each finished game while the friend is inside the 30 days.
- Pay through the star ledger (`star_log`, kind `invite`), outside the daily 275 ★ cap, in one
  batch with the reward row so it can never pay twice.
- Terms, Privacy, `docs/protocol.md` and `docs/decisions.md` change in the same work. Tests:
  third day, same-day repeats, old account, own code, monthly cap, no link yet, account deletion.

Friends who entered a code before 2026-12-16 are not paid; production had none.

Not included: cash for under-18s through a parent. It waits for the legal review.
