"""Build the Invoice Discounting SIGN-OFF pack — the essentials only.

The Round-3 pack (build-invoice-discounting-pack.py, 68 scenarios) is the engineering-grade
script. This one is what the customer signs: one invoice through every hand, the refusals a
customer will actually meet, the payout figures, and a signature block. Approvals are kept
simple on purpose — both companies on Simple authorisation, no one-time codes — so the session
is about the product, not the maker-checker plumbing (the bank's own two-person approval stays,
because that IS the control being signed off).

Writes BOTH the .docx and the .md from one content definition (docs/uat/uat_pack_lib.py).

Run from anywhere:  python docs/uat/build-invoice-discounting-signoff-pack.py
"""
import os

from uat_pack_lib import Pack

HERE = os.path.dirname(os.path.abspath(__file__))
OUT_DOCX = os.path.join(HERE, "invoice-discounting-signoff-pack.docx")
OUT_MD = os.path.join(HERE, "invoice-discounting-signoff-pack.md")

SITE = "http://13.247.249.182:7095"

pack = Pack(
    title="Invoice Discounting",
    subtitle="UAT sign-off pack — the essentials, one invoice from setup to payout",
    strap=f"InnBucks MicroBank · Online Banking     |     Test environment: {SITE}"
          "     |     For Credit and the business owners",
    md_title="# Invoice Discounting — UAT Sign-off Pack (essentials)",
    md_meta=["**InnBucks MicroBank · Online Banking**",
             f"**Test environment:** {SITE}",
             "**For:** Credit and the business owners of invoice discounting"],
)
p = pack

p.para("This is the short version. It takes one invoice through every pair of hands — credit sets "
       "the two companies up, the supplier submits, the anchor confirms, credit reviews and approves, "
       "the bank pays out — and stops at the checks a customer will actually meet. Tick each row, "
       "note anything that surprised you, and sign the last page. The full 68-scenario script "
       "remains available if you want to go deeper on any part.", after=10)

# ---- A ---------------------------------------------------------------------
p.heading("A.  Before you start", space_before=6)

p.sub("A1. Kept simple on purpose")
p.callout([
    ("Both companies are on Simple authorisation for this session: the person who submits also "
     "authorises, and no one-time codes are asked for. That keeps the session about the product. "
     "The bank's own two-person approval (an officer reviews, a supervisor approves) stays exactly "
     "as it will be live — that is the control you are signing off.", False),
])

p.sub("A2. Getting in")
p.para(f"The site is **{SITE}**. If it does not open from your network, say so before anything "
       "else. To be signed in as two people at once, use two different browsers, or one normal "
       "window and one private/incognito window — signing in as a second person in the same window "
       "signs the first one out.")

p.sub("A3. Who does what — and how to sign in")
p.para(f"Everyone signs in at **{SITE}/auth/login**. Bank staff use their own back-office "
       "logins; the two companies' users are test logins for the test environment only.")
p.table(["Company / team", "Person", "Username", "Password", "Does"], [
    ["InnBucks — Credit", "A Credit Supervisor", "your own login", "—",
     "Sets up the anchor and the supplier (Part 1); gives the bank's second approval (Part 4)"],
    ["InnBucks — Credit", "A Credit Officer", "your own login", "—",
     "Reviews — the bank's first approval (Part 4)"],
    ["ABC Holdings — the supplier", "Tim Jasper", "tim.ABC", "password123",
     "Submits invoices (Part 2); sees the payout (Part 5)"],
    ["Probrands — the anchor", "Peter Johns", "pJohns.ProBrands", "Password12#",
     "Confirms or declines invoices raised against Probrands (Part 3)"],
], widths=[3.6, 3.6, 3.2, 2.4, 5.2])
p.para("The reviewer and the approver must be different people — one row has you prove the system "
       "refuses the same person doing both.")

# ---- B ---------------------------------------------------------------------
p.heading("B.  Setup values")
p.table(["What you need", "Value"], [
    ["The anchor (debtor)", "**Probrands** — client 008350"],
    ["The supplier", "**ABC Holdings**"],
    ["ABC Holdings' client ID in core banking", "**105605**"],
    ["ABC Holdings' facility (overdraft) account — the payout is drawn from it", "**010061056050001**"],
    ["ABC Holdings' settlement account — where the money lands", "**010060026240001** (USD)"],
    ["Rates the anchor suggests for ABC Holdings", "**12 % p.a.** discount · **2.5 %** processing fee"],
    ["Supplier limit / expiry", "**USD 60,000** · **31 Dec 2027**"],
    ["Anchor limit", "**USD 20,000** (lower than the supplier limit, so row 2.4 can breach it)"],
], widths=[9.0, 7.0])

# ---- C ---------------------------------------------------------------------
p.heading("C.  The journey at a glance")
p.table(["Step", "Who", "What happens", "Status the supplier sees"], [
    ["1", "Credit", "Enables the anchor and captures its approved-supplier list; enables the supplier with its client ID, facility account, limit and rates. The facility is created at the bank.", "—"],
    ["2", "Supplier", "Submits an invoice against the anchor with a supporting document.", "Awaiting debtor confirmation"],
    ["3", "Anchor", "Confirms the invoice is genuine and payable — or declines it with a reason.", "Pending bank review / Rejected"],
    ["4", "Credit", "An officer reviews, a supervisor approves.", "Bank approved — pending disbursement"],
    ["5", "System", "Inside the payout window the bank sanctions the amount, deducts its charge and transfers the net to the settlement account.", "Disbursed"],
], widths=[1.2, 2.2, 8.6, 4.0])

p.page_break()

# ---- D ---------------------------------------------------------------------
p.heading("D.  Test script", space_before=6)

p.sub("Part 1 — set up (credit, as a Credit Supervisor)")
p.para("Back office → Corporates. The anchor comes first: a supplier can only be set up against an "
       "anchor that already lists them.")
p.scenarios([
    ["1.1", "**Enable the anchor.** Open Probrands → Invoice Discounting, enable it as a debtor with a limit of USD 20,000, save. Then on the Approved Suppliers card add ABC Holdings with the suggested rates.",
     "It saves. ABC Holdings is listed with 12.00 % p.a. · 2.50 % fee, who added it and when."],
    ["1.2", "**Enable the supplier.** Open ABC Holdings → Invoice Discounting, enable it as a supplier: client ID 105605, facility account 010061056050001, limit USD 60,000, expiry 31 Dec 2027. Watch the rate fields, then save.",
     "The rates pre-fill from the anchor's suggestion. It saves and shows a Facility ID from the bank — the facility was created at the bank first."],
    ["1.3", "**Try to leave out the facility account.** Clear the facility account and save.",
     "It refuses: the facility account is required for a supplier. Put it back."],
])

p.sub("Part 2 — submit (the supplier, as tim.ABC)")
p.scenarios([
    ["2.1", "**Submit an invoice.** Invoice Discounting → New Invoice. Pick Probrands, the settlement account, an invoice number, **USD 5,000**, an issue date in the past and a due date about 60 days out, attach a PDF, tick both confirmations, Continue, then Authorize.",
     "The summary shows the discount, the fee and an **Estimated Payout** marked indicative. After Authorize: 'sent to the debtor for confirmation'. The invoice shows **Awaiting debtor confirmation**."],
    ["2.2", "**Check the estimate.** On the summary, compare the figures.",
     "Discount = amount × 12 % × days ÷ 365; fee = amount × 2.5 %. For USD 5,000 over 60 days: 98.63 + 125.00, estimated payout USD 4,776.37. The bank deducts the same charge at payout, so the paid figure matches this to the cent."],
    ["2.3", "**Check the facility moved.** Start a new invoice and look at the available facility at the top.",
     "It has come down by USD 5,000 — the facility reflects invoices in flight, not just those paid."],
    ["2.4", "**Try more than the anchor's limit.** Submit a second invoice for **USD 16,000**.",
     "Refused — the message names the **debtor's** limit (5,000 in flight + 16,000 exceeds 20,000)."],
    ["2.5", "**Try the same invoice number again.** Submit another invoice with the number used in 2.1.",
     "Refused — an invoice with that number is already in flight against this debtor."],
    ["2.6", "**Submit one more to decline.** Submit a valid second invoice, **USD 3,000**, for Part 3.",
     "It reaches **Awaiting debtor confirmation** like the first."],
])

p.sub("Part 3 — confirm (the anchor, as pJohns.ProBrands)")
p.scenarios([
    ["3.1", "**Look at what the anchor sees.** Supplier Invoices → open the USD 5,000 invoice.",
     "The invoice facts and the document — but **no pricing and no settlement account**; those are the supplier's arrangement with the bank."],
    ["3.2", "**Confirm it.** Confirm → Authorize.",
     "It moves to **Pending bank review**. The supplier's copy shows 'Debtor confirmation — Probrands' (the company, not the person)."],
    ["3.3", "**Decline the other one.** Open the USD 3,000 invoice, Decline, give a reason.",
     "It shows **Declined** with your reason. The supplier sees **Rejected — Debtor: Probrands** and the reason, with the option to resubmit as a new invoice. The supplier's facility goes back up by 3,000."],
])

p.sub("Part 4 — the bank's two approvals (credit)")
p.scenarios([
    ["4.1", "**Review.** As a Credit Officer, Invoice Discounting → Invoices → open the USD 5,000 invoice. Approve.",
     "The prompt says this is the first of two approvals. Status becomes **Partially approved**; the timeline shows 'Reviewed — Malcom'."],
    ["4.2", "**Try to approve as the reviewer.** Still as the officer, Approve again.",
     "Not possible — the officer's only remaining action is Reject."],
    ["4.3", "**Approve as the supervisor.** As a Credit Supervisor, open the invoice, Approve.",
     "The prompt says this is the second of two approvals. Status becomes **Approved — pending disbursement**."],
    ["4.4", "**Prove dual control.** On any other invoice, have the supervisor do the first approval and then try the second as well.",
     "Refused: 'The same user cannot both review and approve an invoice'."],
])

p.sub("Part 5 — the payout")
p.para("The payout runs automatically inside the payout window (weekdays 08:00–17:00), on a "
       "five-minute cycle.")
p.scenarios([
    ["5.1", "**Wait for the payout.** Within about five minutes of 4.3 (inside the window), refresh the invoice in the back office.",
     "Status **Disbursed**. The Disbursement section shows the application reference, **Sanctioned** USD 5,000.00, **Charge Deducted** USD 223.63 and **Transferred to Settlement Account** USD 4,776.37 — the estimate from 2.2 — with the bank's transfer reference."],
    ["5.2", "**Check the supplier's view.** As tim.ABC, open the invoice.",
     "**Disbursed**, with the same Sanctioned / Charge Deducted / Transferred figures beside the original estimate."],
    ["5.3", "**Check the register the next morning.** At 07:00 on the next business day, check the register mailbox.",
     "An email lists every payout of the previous business day — date, supplier, invoice number, amount applied, charge, amount paid, status — as an attached spreadsheet. On a day with no payouts it still arrives, saying so."],
    ["5.4", "**If a payout fails.** Should 5.1 show **Needs attention** instead, open the invoice.",
     "The last bank response is shown, and a Retry Disbursement card asks for a reason. Nothing is re-approved on a retry."],
])

p.page_break()

# ---- E ---------------------------------------------------------------------
p.heading("E.  Permissions you can combine into roles", space_before=6)
p.para("Access is built from these permissions; assign whichever combination fits each role in Admin → "
       "Roles. Setting a facility and approving invoices against it are separate on purpose, so the two "
       "jobs can sit with different people — or the same one, if that is how your team works.")
p.table(["Permission", "What it lets a person do", "Seeded on"], [
    ["Invoice Discounting View", "Open the invoices queue, the suppliers and the debtors — read only.", "Credit Officer, Credit Supervisor"],
    ["Invoice Discounting Process", "Review an invoice (the first of the bank's two approvals), hold and release it, and re-drive a failed payout.", "Credit Officer, Credit Supervisor"],
    ["Invoice Discounting Approve", "The second approval, and reject.", "Credit Supervisor"],
    ["Invoice Discounting Export", "Download the invoices list as a spreadsheet.", "Credit Supervisor"],
    ["Invoice Discounting Limits Manage", "Enable a debtor or supplier; set limits, expiry, rates, client ID and facility account; capture a debtor's approved-supplier list.", "No role by default — assign as needed"],
    ["Confirm Invoice (client side)", "Lets a debtor's user confirm or decline invoices raised against it without holding Approve Transaction. Users who can approve transactions confirm without it.", "Per user, on the debtor's mandate"],
], widths=[4.6, 8.0, 3.8])

p.heading("F.  Confirmations we need from you")
p.table(["#", "Item", "Your answer"], [
    ["F1", "**The two mailboxes.** Confirm the addresses you sent for the 'pending review' notification and for the daily payout register, so they can be set for production.", ""],
    ["F2", "**The payout window.** Weekdays 08:00–17:00 — confirm, or give the hours you want.", ""],
], widths=[1.0, 10.0, 5.0], answer_cols=(2,))

p.heading("G.  Anything else you noticed")
p.answer_box(5)

p.heading("H.  Sign-off")
p.para("By signing you confirm that the rows above were run on the test environment and behaved as "
       "described, except where noted in your comments, and that section F carries your answers.")
p.table(["Name", "Role", "Date", "Signature"], [
    ["", "Credit", "", ""],
    ["", "Business owner", "", ""],
    ["", "Operations", "", ""],
], widths=[5.0, 4.0, 3.0, 4.0], answer_cols=(0, 2, 3))

pack.save(OUT_DOCX, OUT_MD)
