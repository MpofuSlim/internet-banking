# Staging: the admin portal's backend on cbs-staging

online-banking runs here as the backend for the new admin portal frontend, at
**https://ib-admin-staging.innbucks.co.zw**. It is staff-only (`service-config.staff-only: true`).

**No real money moves.** Every upstream (bank, wallet, ZIPIT, utilities, RTGS, SMS, banks and
rates) is a stand-in from `online-banking-stand-ins`. The stand-ins keep their books in memory and
start again from their seed whenever their container restarts.

## What runs where

The box is `innbucks-cbs-staging` (Amazon Linux, Docker). It also runs Fineract and the middleware,
and this stack leaves them alone. The stack is in `~/internet-banking` and its Compose project is
named `internet-banking`.

| Container | What it is | Reachable from |
|---|---|---|
| `app` | online-banking, built from the commit in `VERSION` | nginx, through `127.0.0.1:17095` |
| `stand-ins` | the seven upstream stand-ins | the app only (they share one network) |
| `postgres` | the app's own database, volume `pgdata` | the stack only |
| `mail` | Mailpit: catches every email and sends nothing on | `/mailpit/` on the site |

nginx (`/etc/nginx/conf.d/ib-admin-staging.conf`, a copy of `nginx/` here) ends HTTPS. A request
reaches the app only if it comes from an address in `/etc/nginx/ib-admin-staging/allow.conf` OR
carries the gateway key in the `X-IB-Gateway-Key` header. Everything else gets 403. Cloudflare
proxies the name; the visitor's own address is read from Cloudflare's header only when the
connection comes from Cloudflare. The mail catcher's inbox (`/mailpit/`) is guarded by its own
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

## The certificate

nginx's site file in this folder expects a Let's Encrypt certificate, issued the way cbs-staging's
was (certbot's Cloudflare DNS check, using the token in `/home/ec2-user/.secrets/cloudflare.ini`).
On 2 December 2026 Cloudflare refused that token as invalid (cbs-staging's own certificate expired on
22 October 2026, and the box has no renewal timer). Until that is fixed, the box runs this site with
a temporary self-signed certificate from `/etc/nginx/ib-admin-staging/` (60 days). Cloudflare
accepts that only if the zone's SSL mode is Full, not Full (strict).

Once the token is valid again:

```bash
sudo certbot certonly --dns-cloudflare --dns-cloudflare-credentials /home/ec2-user/.secrets/cloudflare.ini -d ib-admin-staging.innbucks.co.zw
sudo cp ~/internet-banking/nginx/ib-admin-staging.conf /etc/nginx/conf.d/ib-admin-staging.conf
sudo nginx -t && sudo systemctl reload nginx
```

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
- The sign-in code arrives by email. Open `https://ib-admin-staging.innbucks.co.zw/mailpit/` as user
  `staff` with `MAILPIT_UI_PASSWORD` from the same file.
- On a fresh database, the first sign-in asks the admin to accept the terms before any page opens.
- Make each person their own user (Users screen). Their welcome link arrives in the mail catcher.

## Check it

On the box, `cd ~/internet-banking && python3 check.py` signs in as the admin straight to the app,
reads the code from the mail catcher, checks the session and the home page, and signs out. It
prints only PASS or FAIL lines. Signing in ends any other session the admin has open.

## Allow an address

For a person opening the backend directly (not through the frontend):

```bash
ssh innbucks-cbs-staging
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
