# Invoice Discounting — UAT Pack

**InnBucks MicroBank · Online Banking**
**Test environment:** http://13.247.249.182:7095
**For:** Credit, Operations and the business owners of invoice discounting

This pack replaces the short version shared on 19 August. Everything you need is now in
this one document — the logins, the setup values, the test script and the questions we
need answered. You should not need to go hunting through Slack for anything.

---

## A. Before you start

### A1. What this feature does

Invoice discounting lets a corporate supplier turn an unpaid invoice into cash before the
due date. The supplier submits the invoice on the portal, their own approvers authorise
it, our credit team reviews and confirms it, and the payout then runs automatically
through the supplier's overdraft facility in Bankers Realm.

The supplier is the borrower. The advance sits as an overdraft on their facility, the
recourse terms make them liable if the debtor never pays, and the debtor's payment at
maturity is what clears the overdraft.

**Not in this system:** collecting from the debtor on the due date, and acting on recourse
against the supplier. Both stay with the credit team, outside the portal.

### A2. Getting in

The site is **http://13.247.249.182:7095**. If it does not open from your network, say so
in the channel **before anything else** — nothing in this pack works until everyone can
reach the site.

To be signed in as two people at once (you will need to), use **two different browsers**,
or one normal window and one private/incognito window. Signing in as a second person in
the same window signs the first one out.

If a password does not work, ask in the channel and we will reset it. **A reset email
comes from the system, not from a person — it is not phishing. Please do not delete it.**

### A3. Who does what

Invoice discounting is deliberately a four-hands process on both sides. The person who
raises something never approves it.

| Stage | Who | Logins |
|---|---|---|
| **Set the limits** (Part 1) | Credit — anchor limits | `beatrice.InnBucks`, `malcom.InnBucks` |
| **Submit the invoice** (Part 2) | The customer, ABC Holdings | `tim.ABC` |
| **Authorise the submission** (Part 2) | The customer's own approver | `pBanda.ABC` |
| **Review the invoice** (Part 3) | Credit Officer | `wmaumbe` (Wadzanai), `cnyamadzawo` (Crispen) |
| **Confirm — the bank's final approval** (Part 3) | Credit Supervisor | `dmadya` (Denzel), `lkuwaza` (Luckmore) |

Wadzanai, Crispen, Denzel and Luckmore are newly created and **have not signed in yet** —
please sign in early, before the session, so we can sort out any access problem in advance
rather than in the middle of the run.

A Credit Officer reviews. A Credit Supervisor confirms. **They must be different people** —
one scenario has you prove the system refuses it.

### A4. One thing we need from you before we start

**Which mailbox should receive the "pending review" notification?**

Each time an invoice reaches your review queue, the system can email your team so nobody
has to watch the screen. We do not yet know which address that should be, so it is not
switched on.

**Please send it to us in the channel now, before the session** — a shared team mailbox is
usually better than named people, so it survives leave and staff changes, and tell us any
addresses to copy in. We will configure it as part of setup so you test with the
notification live, rather than discovering it missing and waiting a round to see it work.

If it has not reached us by the time you start, say so in the channel and we will switch it
on within minutes — you do not need to finish the run without it.

### A5. Reporting something

Please post it in the channel with: which **step** of this pack you were on, which
**login** you were using, what you **expected**, what **actually happened**, a
**screenshot** if you can, and roughly **what time**. That combination is what lets us find
it quickly.

---

## B. The journey at a glance

| Step | Who | What happens |
|---|---|---|
| 1 | Credit team | One-time setup: enable the corporate as a supplier with a limit and an expiry date, and enable its debtors, each with a limit. Nothing works before this. |
| 2 | Supplier | Submits an unpaid invoice against an approved debtor: amount, dates, supporting documents, and accepts the recourse terms. Sees the facility still available before submitting. |
| 3 | Supplier's approver | Authorises the submission — the same maker-checker as other transfers. The initiator can never authorise their own. |
| 4 | Credit Officer | Reviews the invoice and its documents. Can approve (including at a lower amount, with a reason), put it on hold, or reject it with a reason. |
| 5 | Credit Supervisor | Confirms the officer's review. This is the bank's final approval, and it must be a different person. |
| 6 | The system | Pays out automatically through the facility in Bankers Realm. Nobody pushes the money by hand. |
| 7 | Supplier | Is emailed that the funds have landed on the settlement account. The invoice shows **Disbursed**. |

---

## C. The words you will see

Statuses matter here, because an invoice passes through two separate approval chains — the
customer's, then the bank's. This is the vocabulary:

| What you see | What it means | Who has it |
|---|---|---|
| **Initiated** | Submitted, waiting for the customer's own approvers | The customer |
| **Partially approved** | One of the customer's approvers has authorised it, and it still needs another. **It is not yet with the bank.** | The customer |
| **Approved — pending bank review** | The customer's side is finished. It is now in the credit team's queue | Credit Officer |
| **On hold** | An officer has paused it and asked a question. The customer has been emailed the reason | The customer |
| **Pending bank approval** | An officer has reviewed it. Waiting for a supervisor to confirm | Credit Supervisor |
| **Bank approved** | The bank has approved it. The payout is queued and will run automatically | The system |
| **Disbursed** | The money has landed on the customer's settlement account | Done |
| **Rejected** | Turned down, with a reason the customer can see. Final — the customer raises a fresh invoice if they want to try again | Final |
| **Cancelled** | The customer withdrew it before it was decided. They can resubmit it pre-filled | Final |
| **Error** | The payout was attempted and could not complete. Tell us — these need looking at | Needs us |

---

## D. Setup values for Part 1

These are the real Bankers Realm details for this environment. **USD only this round.**

| What you need | Value |
|---|---|
| Bankers Realm client ID for ABC Holdings (the supplier) | `002624` |
| Settlement account (where the money lands) | `010060026240001` (USD) |
| Debtor to enable | client `008350`, account `010060083500001` (USD) |
| Supplier limit, expiry date, debtor limit | **Your call** — choosing them is part of what you are testing |
| Spare client, if a second supplier or debtor is needed | `021205`, accounts `010060212050001` / `010060212050003` (both USD) |

Two things to keep in mind when you choose the limits:

- Keep the **supplier limit comfortably above** the invoices you plan to submit in Part 2 —
  except for scenario 2.8, where you will deliberately breach it.
- **An invoice cannot be due after the supplier limit's expiry date**, so set the expiry
  well out.

---

## E. Part 1 — set ABC Holdings up (credit team)

Sign in to the back office, open **Corporates**, find **ABC Holdings**, and go to its
**Invoice Discounting** tab. This is where the bank decides who may discount invoices and
up to how much.

| # | Try this | What you should see | OK? | Your comments |
|---|---|---|---|---|
| 1.1 | **Look before you set up.** In a second browser, sign in to the customer portal as `tim.ABC` and try to open Invoice Discounting. | The customer gets nowhere. A corporate that is not enabled as a supplier has no access to the feature at all. | | |
| 1.2 | **Try a limit with no bank client ID.** On the Invoice Discounting tab, enter a supplier limit but leave Bank Client ID empty, and save. | It refuses. The bank client ID is what ties the limit to the facility in Bankers Realm, so it is required before a limit can be set. | | |
| 1.3 | **Try to skip the expiry date.** Enter the bank client ID and a supplier limit, but no expiry date, and save. | It refuses — a supplier limit must carry an expiry date. | | |
| 1.4 | **Enable ABC Holdings as a supplier.** Enter bank client ID `002624`, a supplier limit and an expiry date, and save. | It saves and shows the limit and expiry. The facility is created **at the bank first** — if the Bankers Realm side fails, nothing is saved here either. | | |
| 1.5 | **Change the limit.** Come back and increase (or decrease) the supplier limit, and save. | It saves, and updates the same facility at the bank rather than creating a second one. | | |
| 1.6 | **Enable the debtor.** Find the debtor corporate and enable it as a debtor, with its own limit. | The debtor becomes selectable when a supplier raises an invoice. Invoices can only be raised against a debtor on this list. | | |
| 1.7 | **Look again as the customer.** Back in the customer's browser, refresh Invoice Discounting. | It is now reachable — no need to sign out and back in. The customer can see the facility you just gave them. | | |

---

## F. Part 2 — as the supplier (ABC Holdings)

Sign in to the customer portal as `tim.ABC`. One-time authorisation codes are switched off
for this round, so authorising is just a click.

Statuses in order: **Initiated** (waiting for ABC's own approver) → **Approved — pending
bank review** (with the credit team) → **Bank approved** (payout on its way) →
**Disbursed** (money landed).

| # | Try this | What you should see | OK? | Your comments |
|---|---|---|---|---|
| 2.1 | **Submit an invoice, end to end.** Pick the debtor, the settlement account, an invoice number and amount, the dates, attach a PDF, tick the recourse terms, and authorise. | A guided four-step form, with the facility still available shown at the top. You reach a success message, the invoice shows as awaiting authorisation, and the approver is emailed. | | |
| 2.2 | **Check the facility figure moved.** Look at the available facility on the form again. | It has come down by the amount you just submitted — the facility reflects invoices in flight, not just those already paid out. | | |
| 2.3 | **Try to submit without a document.** Leave the supporting document off and try to continue. | The form stops you — at least one supporting document is required. You may attach up to five. | | |
| 2.4 | **Try to skip the recourse terms.** Leave the recourse terms box unticked and try to submit. | It refuses. You must accept the terms, and every approver confirms the same terms again when they authorise. | | |
| 2.5 | **Submit the same invoice twice.** Try another invoice with the same invoice number against the same debtor while the first is still in flight. | The second is refused. (An invoice number can be reused once the first one is finished with — rejected or cancelled.) | | |
| 2.6 | **Try an amount above the facility.** Submit an invoice for more than the supplier limit you set in Part 1. | It refuses, and tells you the outstanding invoices plus this amount exceed the approved limit. | | |
| 2.7 | **Try a due date too close.** Submit with a due date only a day or two away. | It refuses — there is a minimum number of days between today and the due date. Note the number it quotes; section I asks whether it is the right one. | | |
| 2.8 | **Try an issue date in the future.** Set the invoice's issue date to tomorrow. | It refuses — an invoice cannot be issued in the future. | | |
| 2.9 | **Cancel one, then resubmit it.** Submit another invoice, cancel it while it is still awaiting authorisation, then choose to resubmit. | It moves to **Cancelled**, and the resubmit form opens pre-filled — only the settlement account and the documents need choosing again. | | |

**To move an invoice on to the credit team**, sign in as `pBanda.ABC` in the other browser,
open the invoice and authorise it. You will be asked to confirm the recourse terms again.
The invoice then shows **Approved — pending bank review** and is with the credit team.

This is ABC Holdings' normal approval mandate — the same maker-checker used on transfers,
already proven in earlier testing. **We are not re-testing it this round**, exactly as we
did with telegraphic transfers; it is here only to carry the invoice into Part 3.

---

## G. Part 3 — as the credit team

Back in the back office, open **Invoice Discounting → Invoices**. Invoices the customer's
approvers have authorised land in this queue, and the counts at the top show what is
waiting.

**Two of you are needed for this part** — one to review, a different one to confirm.

> **The "pending review" email depends on the mailbox we asked for in A4.** If you have
> given it to us, you should receive an email as each invoice lands in the queue — please
> check it arrived and reads well, and note it in 3.1. If we do not have the address yet,
> nothing is being sent: **that is not a fault, please do not report it as one** — post the
> address in the channel and we will switch it on while you carry on.

| # | Try this | What you should see | OK? | Your comments |
|---|---|---|---|---|
| 3.1 | **Find the invoice.** Open the Invoices queue after Part 2, and check your team mailbox. | It is there with the supplier, debtor, amount and status, and the counts at the top reflect it. If we have your mailbox (A4), a "pending review" email has arrived for it — check it reads well and carries what you need. | | |
| 3.2 | **Open it and check the detail.** As a Credit Officer (`wmaumbe` or `cnyamadzawo`), open the invoice. | Everything the customer submitted is there, including the supporting documents, which you can open, and the exact recourse wording they accepted. | | |
| 3.3 | **Review it, approving a lower amount — first with no reason.** Change the amount down and submit without a reason. | It stops you. Lowering what the bank will fund needs a reason on the record. | | |
| 3.4 | **Now review it properly.** Same again, with a reason. | It moves to **Pending bank approval**, showing both figures, marked as adjusted, with your name as the reviewer. | | |
| 3.5 | **Try to confirm your own review.** As the same officer, try to give the bank's final approval. | You cannot — the confirmation must come from a different person. | | |
| 3.6 | **Confirm it as the supervisor.** Sign in as `dmadya` or `lkuwaza` and confirm. | It becomes **Bank approved**, and the record shows who reviewed and who confirmed. | | |
| 3.7 | **Put one on hold, then release it.** On another invoice, use Hold with a reason, then Release. | On hold, the customer is emailed your reason. Released, it returns to the review queue. | | |
| 3.8 | **Check the customer's side of a hold.** In the customer browser, look at that invoice. | The customer can see it is on hold and why. | | |
| 3.9 | **Reject one, with a reason.** Reject an invoice with a written reason. | The customer sees **Rejected** and your reason, on the portal and by email. | | |
| 3.10 | **Watch the money go out.** After an invoice is **Bank approved**, wait. The payout runs on a timer — roughly **every five minutes, between 08:00 and 17:00, Monday to Friday**. | The payout runs by itself through the Bankers Realm facility. The invoice moves to **Disbursed** and the customer is emailed that the funds have landed. If it has not moved within about fifteen minutes inside those hours, tell us — do not wait it out. | | |
| 3.11 | **Check the audit trail.** Open the client's Audit Trail tab. | Every step is recorded — who submitted, who authorised, who reviewed, who confirmed, and the payout — each with a name and a time. | | |

---

## H. Questions we have already been asked

Answered here so you do not have to ask them. If an answer is not what you expect
operationally, that itself is feedback — please say so in section I or J.

**Is this real money?**
It is a real Bankers Realm facility on a test environment, using test client IDs supplied
by the Bankers Realm team. Treat the amounts as real for the purposes of the test.

**How long between the bank approving and the money landing?**
The payout runs on a timer, roughly every five minutes during business hours (08:00–17:00,
Monday to Friday). An invoice confirmed at 16:58 on a Friday will not pay out until Monday
morning. If that window is wrong for how the desk works, tell us in section I.

**What if the payout fails?**
The system retries automatically for a few attempts, picking up from whichever stage
failed rather than starting again. If it still cannot complete, the invoice moves to
**Error** and stops. Every attempt is recorded. An invoice in **Error** needs us.

**What does the customer get told, and when?**
The customer's approvers are emailed when an invoice needs authorising. The customer is
emailed when the bank approves, rejects, holds or releases it, and again when the funds
land. The rejection and hold emails carry your reason.

**Can a customer fix a rejected invoice and resend it?**
No. A rejection is final and the customer raises a fresh invoice, which goes through their
approvers again. If you only need something corrected or explained, use **Hold** rather
than Reject — that keeps the invoice alive and tells the customer why.

**Who chases the debtor on the due date?**
You do, outside this system. The portal does not yet track repayment, collection or
recourse — that is a later phase.

**How do we tell a portal invoice from one raised another way?**
Every invoice gets a system reference on submission, shown to both the customer and you.
If you need a different or more distinctive format, say so in section I.

---

## I. Decisions we need from you

These are configured values. They are running on provisional settings today, and we need
your real ones before go-live. Please fill in what you can.

| # | What we need | Currently | Your answer |
|---|---|---|---|
| I1 | **The recourse terms wording**, exactly as the customer and every approver should see it. This is the wording the system records as binding. | A provisional wording is in place — read it on the submission form and tell us what it should say. | |
| I2 | **Minimum tenor** — how many days out, at the least, may an invoice be due? Nothing is configured, so the system is falling back to its built-in **7 days**. Confirm 7, or give us the number. | **7 days** (built-in fallback — nothing configured) | |
| I3 | **Maximum invoice age** — how old may an invoice be, counting from its issue date, and still be discountable? Currently **30 days**. | **30 days** | |
| I4 | **Maximum single invoice amount** — the ceiling per invoice, on top of the facility limit. It is currently **USD 1,000**, which is almost certainly a test value rather than a policy: an invoice above it is refused no matter how much facility is free. Tell us the real figure, or that there should be no per-invoice ceiling at all. | **USD 1,000** | |
| I5 | **Discount rate and fee rate.** The submission form shows the customer an indicative cost before they commit — currently a **12.0% p.a.** discount (pro-rated over the tenor) and a **2.5%** processing fee. On a USD 5,000 invoice over 60 days that reads as USD 98.63 discount + USD 125.00 fee, so the customer is shown "you'll receive USD 4,776.37". Confirm both rates, and tell us whether these are indicative only or the figures the bank will actually charge. | 12.0% p.a. discount / 2.5% fee | |
| I6 | **The mailbox for "pending review" notifications** — asked for in A4 and configured during setup. Confirm here that the address we used is the right one for **production**, and whether it should differ from the test one. | Whatever you sent us in A4 | |
| I7 | **When should the money actually go out?** Today the payout runs automatically every five minutes between 08:00 and 17:00, Monday to Friday, so an invoice confirmed at 16:58 on a Friday pays out on Monday morning. Please confirm, or tell us what it should be: (a) are those the right hours and days? (b) should there be a **daily cut-off** after which a confirmed invoice waits for the next working day? (c) should a payout ever run at a weekend or on a public holiday? (d) is "within five minutes" the right expectation to set with the customer, or should we promise something else? | Every 5 min, 08:00–17:00, Mon–Fri | |
| I8 | **What should the customer be told while they wait?** Between the bank approving and the money landing, the customer sees **Bank approved** and gets no further message until the funds arrive. Is that enough, or should we tell them a payout is on its way and by when? And if a payout fails and needs us, who should be told — the customer, your team, or both? | Nothing sent between approval and arrival | |
| I9 | **Who should hold which role** in production — who reviews, who confirms, and who may set limits. | | |

---

## J. Anything else you noticed

Anything that does not fit a scenario above — wording, layout, something missing,
something that should work differently, something a customer or your team would trip over.
Please be blunt; this is the most useful section in the document.

<br><br><br>

---

## K. Sign-off

When you have been through the scenarios, send this document back with the **OK?** and
**comments** columns filled in, and tell us plainly: **"we are happy to go live"**, or not
yet and why.

Your returned copy of this document is the sign-off record for this round. Whatever comes
out of it becomes Round 2, the same way we ran telegraphic transfers.

**Signed:**

| | |
|---|---|
| Name | |
| Role | |
| Date | |
| Happy to go live? | |
