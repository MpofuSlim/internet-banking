# Staging: the admin portal's backend on ticketing staging

online-banking runs here as the backend for the new admin portal frontend, at
**https://ib-admin-staging.innbucks.co.zw**. Staff and customers both sign in to it, as online banking always worked (`service-config.staff-only` is off); the admin frontend and the customer frontend share it.

**No real money moves.** Every upstream (bank, wallet, ZIPIT, utilities, RTGS, SMS, banks and
rates) is a stand-in from `online-banking-stand-ins`. The stand-ins keep their books in memory and
start again from their seed whenever their container restarts.

## What runs where

The box is `innbucks-ticketing-staging`: Amazon Linux, 31 GB, no swap. It also runs ticketing
staging on k3s, and nginx for `dtx-staging` and a few internal sites. This stack leaves all of
those alone. It is in `~/internet-banking`, and its Compose project is named `internet-banking`.
Every container is capped, so the stack can never take more than about 5.3 GB.

| Container | What it is | Reachable from |
|---|---|---|
| `app` | online-banking, built from the commit in `VERSION` | nginx, through `127.0.0.1:17095` |
| `stand-ins` | the seven upstream stand-ins | the app only (they share one network) |
| `postgres` | the app's own database, volume `pgdata` | the stack only |
| `mail` | Mailpit: catches every email; forwards real ones as `MAIL_RELAY_TO` says (see Real email) | `/ib-admin/mailpit/` on the site |

nginx (`/etc/nginx/conf.d/ib-admin-staging.conf`, a copy of `nginx/` here) ends HTTPS. A request
reaches the app only if it comes from an address in `/etc/nginx/ib-admin-staging/allow.conf` OR
carries the gateway key in the `X-IB-Gateway-Key` header. Everything else gets 403. Cloudflare
proxies the name; the visitor's own address is read from Cloudflare's header only when the
connection comes from Cloudflare. The mail catcher's inbox (`/ib-admin/mailpit/`) is guarded by its own
password instead, because whoever signs in through the frontend needs their code.

## The admin frontend (Vercel) and the gateway key

The admin frontend runs on Vercel, whose servers have no fixed addresses, so they cannot be put on
the address list. Instead, the frontend's SERVER sends the gateway key on every call to this
backend:

```
X-IB-Gateway-Key: <the key>
```

- Keep it in a server-only Vercel environment variable (never `NEXT_PUBLIC_...`). A key in browser
  code is public, and the backend would then be open to everyone.
- The key lives on the box in `/etc/nginx/ib-admin-staging/gateway-key.conf` (root only). Read it
  there and pass it on privately: `sudo grep -o '"[0-9a-f]*"' /etc/nginx/ib-admin-staging/gateway-key.conf`
- nginx removes the header before the app; the app never sees it.
- To change it, put a new 32-character value in that file (`openssl rand -hex 16`; longer values
  overflow nginx's default map size), then `sudo nginx -t && sudo systemctl reload nginx`, and update
  Vercel.
- Calls the browser makes straight to this backend can't carry the key. They get through only from
  a listed address.

## Until the name has DNS: the dtx-staging path (temporary)

`ib-admin-staging.innbucks.co.zw` has no DNS record yet; only the cyber security team can add one.
Until then the backend is also served under the ticketing staging site, which already points at this
box:

- **Base URL for the admin frontend's server:** `https://dtx-staging.innbucks.co.zw/ib-admin`. Every
  backend path goes under it, for example `/ib-admin/auth/login` and `/ib-admin/api/auth/session`.
- **The gateway key is the only way in on this path;** the address list is not checked there.
- **JSON only.** nginx strips the prefix and puts it back on the app's redirects and cookie path. But
  the old back-office HTML screens call root paths from their scripts, so they don't work under the
  prefix. Use the SSH tunnel (below) for those.
- **The inbox** is at `https://dtx-staging.innbucks.co.zw/ib-admin/mailpit/`.
- **How it's wired:** `nginx/dtx-staging-ib-admin.conf` is installed as
  `/etc/nginx/ib-admin-staging/dtx-staging-locations.conf` and included by one line in the
  dtx-staging HTTPS block of `/etc/nginx/conf.d/dtx.conf`. To take it away, delete that line, then run
  `sudo nginx -t && sudo systemctl reload nginx`.
- **Check it from the box,** through Cloudflare, the way the frontend goes:
  ```bash
  IB_GATEWAY_KEY=$(sudo sed -n 's/^ *"\([0-9a-f]\{32\}\)" 1;$/\1/p' /etc/nginx/ib-admin-staging/gateway-key.conf) python3 check.py https://dtx-staging.innbucks.co.zw/ib-admin
  ```

## From your Mac: the SSH tunnel

For people with the box's SSH key. Nothing is opened to the internet:

```bash
ssh -N -o ExitOnForwardFailure=yes -o ServerAliveInterval=30 -L 17095:127.0.0.1:17095 -L 18025:127.0.0.1:18025 innbucks-ticketing-staging
```

Then open http://localhost:17095/auth/login (every screen works) and
http://localhost:18025/ib-admin/mailpit/ for the codes.

## The certificate

The site uses InnBucks' DigiCert wildcard for `*.innbucks.co.zw`, which is already on the box:
`/etc/digicert/certificates/2026_06_24_10_06_49/_.innbucks.co.zw/`. It is trusted, so Cloudflare's strictest SSL mode accepts it.

**It expires on 6 January 2027.** Whoever renews it gets a new dated folder under
`/etc/digicert/certificates/`. Point both paths in `/etc/nginx/conf.d/ib-admin-staging.conf` (and
`nginx/` here) at it, then run `sudo nginx -t && sudo systemctl reload nginx`.

## Deploy or update

From a clean checkout of the commit to ship (normally `main`), on the machine that has the in-house
core in its Maven repository:

```bash
STAND_INS_JAR=../online-banking-stand-ins/target/online-banking-stand-ins-0.1.0-SNAPSHOT.jar sh deploy/staging/deploy.sh
```

It builds the jar, uploads it with this folder, and runs `box.sh up` on the box. `box.sh` makes the
secrets the first time, rebuilds the images, restarts what changed, and waits for the app to report
UP. The first time only, it also switches the audit trail on and gives the seeded admin an email
address the mail catcher accepts.

## Signing in

- Username `admin.OnlineBanking`. The password is `OB_ADMIN_PASSWORD` in `~/internet-banking/.env`
  on the box. Nothing prints it, so read it there.
- The sign-in code arrives by email. Open `/ib-admin/mailpit/` on whichever route you use (below) as user
  `staff` with `MAILPIT_UI_PASSWORD` from the same file.
- On a fresh database, the first sign-in asks the admin to accept the terms before any page opens.
- Make each person their own user (Users screen). Their welcome link arrives in the mail catcher.

## Real email

Every email lands in the test inbox. `MAIL_RELAY_TO` in `~/internet-banking/.env` decides which are also
forwarded for real, through Amazon SES (`email-smtp.eu-west-1.amazonaws.com:587`, as
`banking@innbucks.co.zw`):

- `MAIL_RELAY_TO=*` (staging since 2026-12-03): every address. Clients created on staging get their
  Welcome email and the emails telling them about approved changes to their profile. Addresses at
  made-up test domains (`example.com/.net/.org`, `.test`, `.invalid`, `.example`, `.localhost`, `.local`)
  are never sent, so SES does not collect bounces for them; they stay in the test inbox.
- `MAIL_RELAY_TO=a@x.com,b@y.com`: ONLY those addresses. Every other email stays in the test inbox, and
  even an email someone releases by hand from the inbox is refused.

So on staging, type a real address only for a client who should really receive the emails.

It needs SES SMTP credentials. Add them on the box with this command, which asks for them without
showing them and then restarts the mail catcher:

```bash
ssh -t innbucks-ticketing-staging 'cd ~/internet-banking && read -r -p "SES SMTP username: " u && stty -echo && read -r -p "SES SMTP password: " p; stty echo; echo; printf "MAIL_RELAY_USERNAME=%s\nMAIL_RELAY_PASSWORD=%s\n" "$u" "$p" >> .env && unset u p && sh box.sh up'
```

Without the credentials, or with an empty `MAIL_RELAY_TO`, nothing leaves the box. Always restart through
`sh box.sh up`: it writes the forwarding settings. A bare `docker compose up` starts the mail catcher
with forwarding off.

A person's sign-in codes go to the email on their own user, so each person needs their own user. The
app allows one session per user, so two people sharing a user keep signing each other out.

## Staff on staging (as of 2 December 2026)

| Username | Email (sign-in codes) | Rights |
|---|---|---|
| `admin.OnlineBanking` | tmpofu@innbucks.co.zw | `ROLE_ADMIN` (the seeded first admin) |
| `snyanyiwa` | snyanyiwa@innbucks.co.zw | `ROLE_ADMIN`, granted by hand (below) |

Both passwords were set through the app's own calls: the welcome-link call for `snyanyiwa`, and the
change-password call for the admin. `.env`'s `OB_ADMIN_PASSWORD` was kept in step. Scripts and
`check.py` never sign in as either of them: each sign-in emails that person a real code. They use
`check.maker` and `check.checker` (staff, `ROLE_ADMIN`, codes to `@ib-staging.test`, which stays in the
mail catcher), whose shared password is `.env`'s `IB_CHECK_PASSWORD`. The app gives `ROLE_ADMIN` only to the first admin it seeds. The Users screen can only assign
roles, and no role carries it. So the second admin got it with one database row, which the audit
trail does not record. Do this on staging only:

```sql
INSERT INTO user_permissions (user_id, permissions_id)
SELECT u.id, p.id FROM users u, permissions p
WHERE u.email = '<their email>' AND p.name = 'ROLE_ADMIN';
```

Restart the app afterwards (`docker compose restart app`), because it caches users.

## Check it

On the box, `cd ~/internet-banking && python3 check.py` signs in as `check.maker` straight to the app,
reads the code from the mail catcher, checks the session and the home page, and signs out. It
prints only PASS or FAIL lines, and stops if `.env` has no `IB_CHECK_PASSWORD`. Set `IB_USERNAME` and
`IB_PASSWORD` to sign in as someone else; their code goes to their own email.

## Allow an address

For a person opening the backend directly (not through the frontend):

```bash
ssh innbucks-ticketing-staging
echo '203.0.113.7 1;   # who, why' | sudo tee -a /etc/nginx/ib-admin-staging/allow.conf
sudo nginx -t && sudo systemctl reload nginx
```

## Everyday commands (on the box, in ~/internet-banking)

```bash
docker compose ps
docker compose logs --tail 200 app
docker compose restart app            # restart the app only
docker compose restart stand-ins app  # the app shares the stand-ins' network, so restart both
```

## Roll back

Each deploy tags the app image with its commit. To run an earlier one that is still on the box:

```bash
cd ~/internet-banking && docker images internet-banking/online-banking
APP_TAG=<earlier commit> STAND_INS_TAG=$(sha256sum stand-ins/online-banking-stand-ins.jar | cut -c1-12) docker compose up -d --no-build app
```

Or check out the earlier commit here and run `deploy.sh` again. The database is never rolled back.

## Start again from an empty database

This deletes all of staging's data:

```bash
cd ~/internet-banking && docker compose down -v && rm -f .first-start-done && sh box.sh up
```
