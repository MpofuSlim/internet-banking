#!/usr/bin/env python3
"""Checks the staging app from the box itself (python3 check.py, in ~/internet-banking).

Signs in as the check login, reads the sign-in code from the mail catcher, asks /api/auth/session who
it is, fetches the home page as JSON, and signs out. By default it talks straight to the app
(127.0.0.1:17095, no nginx). Give a base URL to go the way the admin frontend does, through Cloudflare
and nginx, with the gateway key taken from IB_GATEWAY_KEY:

    IB_GATEWAY_KEY=... python3 check.py https://dtx-staging.innbucks.co.zw/ib-admin

It signs in as check.maker, a staff login kept for checks, with IB_CHECK_PASSWORD from .env; its code goes
to maker@ib-staging.test, which stays in the mail catcher. Set IB_USERNAME and IB_PASSWORD to sign in as
someone else. It never signs in as a real person by default: every sign-in emails that person a code,
which reads to them as someone else signing in. Without IB_CHECK_PASSWORD it stops.

Prints statuses only: never the password, the code or the session. Signing in ends any other session
check.maker has open, because the app allows one per user.
"""
import base64
import http.cookiejar
import json
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

import os

BASE = sys.argv[1].rstrip("/") if len(sys.argv) > 1 else "http://127.0.0.1:17095"
KEY = os.environ.get("IB_GATEWAY_KEY", "") if len(sys.argv) > 1 else ""
MAIL = "http://127.0.0.1:18025/ib-admin/mailpit"


def env(path=".env"):
    values = {}
    with open(path) as f:
        for line in f:
            key, _, value = line.strip().partition("=")
            if key:
                values[key] = value
    return values


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None


SECRETS = env()
JAR = http.cookiejar.CookieJar()
APP = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(JAR), NoRedirect)
MAIL_AUTH = "Basic " + base64.b64encode(("staff:" + SECRETS["MAILPIT_UI_PASSWORD"]).encode()).decode()


def call(path, data=None, headers=None):
    headers = dict(headers or {})
    if KEY:
        headers["X-IB-Gateway-Key"] = KEY
    request = urllib.request.Request(BASE + path, data=data, headers=headers)
    try:
        with APP.open(request, timeout=30) as response:
            return response.status, response.headers, response.read().decode("utf-8", "replace")
    except urllib.error.HTTPError as error:
        return error.code, error.headers, error.read().decode("utf-8", "replace")


def attr(page, tag, key, value, wanted):
    element = re.search(r"<%s[^>]*%s=\"%s\"[^>]*>" % (tag, key, re.escape(value)), page)
    found = element and re.search(r"%s=\"([^\"]*)\"" % wanted, element.group(0))
    return found.group(1) if found else ""


def mail(path):
    request = urllib.request.Request(MAIL + path, headers={"Authorization": MAIL_AUTH})
    with urllib.request.urlopen(request, timeout=10) as response:
        return json.load(response)


def code_for(action_id):
    """The 6-digit code in the sign-in email for this action (emails arrive in no fixed order)."""
    wanted = re.compile(r"Secure Check-In to Online Banking \| .*\[" + re.escape(action_id[:4]) + r"\]\s*$")
    deadline = time.time() + 20
    while time.time() < deadline:
        for summary in mail("/api/v1/messages?limit=20").get("messages") or []:
            if wanted.match(summary.get("Subject") or ""):
                found = re.search(r"(?<!\d)(\d{6})(?!\d)", mail("/api/v1/message/" + summary["ID"]).get("Text") or "")
                return found.group(1) if found else ""
        time.sleep(0.5)
    return ""


def step(name, ok, detail=""):
    print(("PASS " if ok else "FAIL ") + name + (" - " + detail if detail else ""))
    if not ok:
        sys.exit(1)


status, _, page = call("/auth/login")
step("sign-in page", status == 200)
USERNAME = os.environ.get("IB_USERNAME") or "check.maker"
PASSWORD = os.environ.get("IB_PASSWORD") if os.environ.get("IB_USERNAME") else SECRETS.get("IB_CHECK_PASSWORD")
if not PASSWORD:
    print("FAIL no password for " + USERNAME + ": set IB_CHECK_PASSWORD in .env, or IB_USERNAME and IB_PASSWORD")
    sys.exit(1)
form = urllib.parse.urlencode({"username": USERNAME, "password": PASSWORD,
                               "_csrf": attr(page, "input", "name", "_csrf", "value")}).encode()
status, headers, _ = call("/auth/login", form)
step("password accepted", status == 302 and (headers.get("Location") or "").endswith("/auth/multi-factor-auth"),
     "went to " + str(headers.get("Location")))

status, _, page = call("/auth/multi-factor-auth")
action = attr(page, "input", "id", "actionIdHiddenInput", "value")
code = code_for(action)
step("code email in the mail catcher", bool(code))
answer = json.dumps({"actionId": action, "token": code,
                     "reference": attr(page, "input", "id", "tokenReferenceHiddenInput", "value")}).encode()
status, _, body = call("/api/multi-factor-auth", answer, {"Content-Type": "application/json",
                       "X-CSRF-TOKEN": attr(page, "meta", "name", "_csrf", "content")})
step("code accepted", '"responseCode":"00"' in body)

status, _, body = call("/api/auth/session", headers={"Accept": "application/json"})
session = json.loads(body) if status == 200 else {}
user = session.get("user") or {}
step("session", status == 200 and session.get("signedIn") is True and bool(user),
     "user %s, %d permissions, terms accepted: %s" % (
         user.get("username"), len(user.get("permissions") or []), session.get("termsAccepted")))

status, _, body = call("/", headers={"Accept": "application/json", "X-Requested-With": "XMLHttpRequest"})
step("home page as JSON", status == 200 and body.lstrip().startswith("{"),
     "HTTP %d, keys: %s" % (status, ", ".join(sorted(json.loads(body))[:12]) if body.lstrip().startswith("{") else "-"))

status, _, page = call("/")
logout = urllib.parse.urlencode({"_csrf": attr(page, "meta", "name", "_csrf", "content")}).encode()
status, headers, _ = call("/auth/logout", logout)
step("signed out", status == 302, "went to " + str(headers.get("Location")))
