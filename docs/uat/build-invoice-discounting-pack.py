"""Build the Invoice Discounting UAT pack — Round 3 (anchor-led model).

Writes BOTH the .docx the credit team fills in and the .md kept in the repo, from one
content definition, so the two can never drift. The .docx mirrors the telegraphic-transfer
pack's look: title block, lettered sections, bordered tables with a shaded header row, and
shaded answer cells so the recipient can see exactly where to type.

Run from anywhere:  python docs/uat/build-invoice-discounting-pack.py
"""
import os
from docx import Document
from docx.enum.table import WD_TABLE_ALIGNMENT
from docx.oxml import OxmlElement
from docx.oxml.ns import qn
from docx.shared import Pt, RGBColor, Cm

ACCENT = RGBColor(0x1F, 0x49, 0x7D)
GREY = "F2F2F2"
ANSWER = "FFFDF0"
WARN = "FFF4E5"

HERE = os.path.dirname(os.path.abspath(__file__))
OUT_DOCX = os.path.join(HERE, "invoice-discounting-uat-pack.docx")
OUT_MD = os.path.join(HERE, "invoice-discounting-uat-pack.md")

doc = Document()
MD = []   # markdown lines, appended by every helper alongside the docx write

# ---- base styles -----------------------------------------------------------
normal = doc.styles["Normal"]
normal.font.name = "Calibri"
normal.font.size = Pt(10.5)
normal.paragraph_format.space_after = Pt(6)

for sec in doc.sections:
    sec.left_margin = Cm(2.0)
    sec.right_margin = Cm(2.0)
    sec.top_margin = Cm(1.8)
    sec.bottom_margin = Cm(1.8)


def shade(cell, colour):
    tcPr = cell._tc.get_or_add_tcPr()
    shd = OxmlElement("w:shd")
    shd.set(qn("w:val"), "clear")
    shd.set(qn("w:color"), "auto")
    shd.set(qn("w:fill"), colour)
    tcPr.append(shd)


def set_borders(table):
    tblPr = table._tbl.tblPr
    borders = OxmlElement("w:tblBorders")
    for edge in ("top", "left", "bottom", "right", "insideH", "insideV"):
        el = OxmlElement(f"w:{edge}")
        el.set(qn("w:val"), "single")
        el.set(qn("w:sz"), "4")
        el.set(qn("w:color"), "BFBFBF")
        borders.append(el)
    tblPr.append(borders)


def _runs(p, text, size=10.5, bold=False, italic=False, colour=None):
    """**bold** segments inside text."""
    for j, seg in enumerate(text.split("**")):
        if seg:
            r = p.add_run(seg)
            r.bold = bold or (j % 2 == 1)
            r.italic = italic
            r.font.size = Pt(size)
            if colour:
                r.font.color.rgb = colour


def _b(text):
    """Bold for markdown, with the whitespace kept OUTSIDE the markers so it renders."""
    lead = text[:len(text) - len(text.lstrip())]
    trail = text[len(text.rstrip()):]
    core = text.strip()
    return lead + ("**%s**" % core if core else "") + trail


def para(text="", size=10.5, bold=False, italic=False, after=6, colour=None):
    p = doc.add_paragraph()
    p.paragraph_format.space_after = Pt(after)
    if text:
        _runs(p, text, size, bold, italic, colour)
        MD.append((_b(text) if bold else text) + "\n")
    return p


def rich(parts, after=6):
    """parts: list of (text, bold) tuples."""
    p = doc.add_paragraph()
    p.paragraph_format.space_after = Pt(after)
    for text, bold in parts:
        r = p.add_run(text)
        r.font.size = Pt(10.5)
        r.bold = bold
    MD.append("".join(_b(t) if b else t for t, b in parts) + "\n")
    return p


def heading(text, size=14, space_before=16, level=2):
    p = doc.add_paragraph()
    p.paragraph_format.space_before = Pt(space_before)
    p.paragraph_format.space_after = Pt(6)
    r = p.add_run(text)
    r.bold = True
    r.font.size = Pt(size)
    r.font.color.rgb = ACCENT
    MD.append("#" * level + " " + text.replace("  ", " ") + "\n")
    return p


def sub(text):
    """A bold run-in sub-heading (### in markdown)."""
    para(text, bold=True, after=3)
    MD[-1] = "### " + text + "\n"


def bullet(text, bold_prefix=None):
    p = doc.add_paragraph(style="List Bullet")
    p.paragraph_format.space_after = Pt(3)
    if bold_prefix:
        r = p.add_run(bold_prefix)
        r.bold = True
        r.font.size = Pt(10.5)
    _runs(p, text)
    MD.append("- " + (_b(bold_prefix) if bold_prefix else "") + text)
    return p


def end_bullets():
    MD.append("")


def table(headers, rows, widths=None, answer_cols=(), header_fill=GREY):
    t = doc.add_table(rows=1, cols=len(headers))
    t.alignment = WD_TABLE_ALIGNMENT.CENTER
    set_borders(t)
    hdr = t.rows[0].cells
    for i, h in enumerate(headers):
        hdr[i].text = ""
        p = hdr[i].paragraphs[0]
        p.paragraph_format.space_after = Pt(2)
        r = p.add_run(h)
        r.bold = True
        r.font.size = Pt(9.5)
        shade(hdr[i], header_fill)
    for row in rows:
        cells = t.add_row().cells
        for i, val in enumerate(row):
            cells[i].text = ""
            p = cells[i].paragraphs[0]
            p.paragraph_format.space_after = Pt(2)
            _runs(p, str(val), size=9.5)
            if i in answer_cols:
                shade(cells[i], ANSWER)
    if widths:
        for r_ in t.rows:
            for i, w in enumerate(widths):
                r_.cells[i].width = Cm(w)
    MD.append("| " + " | ".join(h or " " for h in headers) + " |")
    MD.append("|" + "---|" * len(headers))
    for row in rows:
        MD.append("| " + " | ".join(str(v).replace("|", "\\|") or " " for v in row) + " |")
    MD.append("")
    return t


def callout(lines):
    t = doc.add_table(rows=1, cols=1)
    set_borders(t)
    c = t.rows[0].cells[0]
    shade(c, WARN)
    c.text = ""
    for k, (text, bold) in enumerate(lines):
        p = c.paragraphs[0] if k == 0 else c.add_paragraph()
        p.paragraph_format.space_after = Pt(3)
        _runs(p, text, size=10, bold=bold)
    doc.add_paragraph().paragraph_format.space_after = Pt(2)
    for text, bold in lines:
        MD.append("> " + (_b(text) if bold else text))
        MD.append(">")
    MD[-1] = ""
    return t


def answer_box(height_lines=4):
    t = doc.add_table(rows=1, cols=1)
    set_borders(t)
    c = t.rows[0].cells[0]
    shade(c, ANSWER)
    c.text = ""
    for i in range(height_lines):
        p = c.paragraphs[0] if i == 0 else c.add_paragraph()
        p.paragraph_format.space_after = Pt(2)
        if i == 0:
            r = p.add_run("(type here)")
            r.font.size = Pt(9.5)
            r.italic = True
            r.font.color.rgb = RGBColor(0x88, 0x88, 0x88)
    MD.append("_(type here)_\n")
    return t


def page_break():
    doc.add_page_break()
    MD.append("---\n")


def spacer():
    doc.add_paragraph().paragraph_format.space_after = Pt(2)


SCENARIO_HEADERS = ["#", "Try this", "What you should see", "OK?", "Your comments"]
SCENARIO_WIDTHS = [1.0, 5.6, 6.4, 1.3, 2.7]


def scenarios(rows):
    table(SCENARIO_HEADERS, [[n, a, b, "", ""] for n, a, b in rows],
          widths=SCENARIO_WIDTHS, answer_cols=(3, 4))


# ---- title -----------------------------------------------------------------
p = doc.add_paragraph()
p.paragraph_format.space_after = Pt(0)
r = p.add_run("Invoice Discounting")
r.bold = True
r.font.size = Pt(24)
r.font.color.rgb = ACCENT

p = doc.add_paragraph()
p.paragraph_format.space_after = Pt(2)
r = p.add_run("UAT pack · Round 3 — the anchor-led model, from setup to the money landing")
r.font.size = Pt(13)
r.font.color.rgb = RGBColor(0x59, 0x59, 0x59)

p = doc.add_paragraph()
p.paragraph_format.space_after = Pt(10)
r = p.add_run("InnBucks MicroBank · Online Banking     |     Test environment: "
              "http://13.247.249.182:7095     |     For Credit and Operations")
r.font.size = Pt(9.5)
r.font.color.rgb = RGBColor(0x59, 0x59, 0x59)

MD += ["# Invoice Discounting — UAT Pack · Round 3", "",
       "**InnBucks MicroBank · Online Banking**",
       "**Test environment:** http://13.247.249.182:7095",
       "**For:** Credit, Operations and the business owners of invoice discounting", ""]

para("This pack replaces the Round-1 pack of 26 August. It is built around the model you "
     "described in your 3 September return: the anchor company shares its list of approved "
     "suppliers, credit sets each supplier up first, the anchor confirms every invoice raised "
     "against it, credit's review is a sign-off rather than a re-pricing, and the bank takes its "
     "charge at payout. Everything you need is in this one document — the logins, the setup "
     "values, the test script and the decisions still owed.", after=10)

# ---- A ---------------------------------------------------------------------
heading("A.  Before you start", space_before=6)

sub("A1. What this feature does")
para("Invoice discounting lets a corporate supplier turn an unpaid invoice into cash before "
     "the due date. The supplier submits the invoice on the portal, their own approvers "
     "authorise it, the anchor company it was raised against confirms it is genuine, our credit "
     "team signs it off, and the payout then runs automatically through the supplier's overdraft "
     "facility in Bankers Realm.")
para("The supplier is the borrower. The advance sits as an overdraft on their facility, the "
     "recourse terms make them liable if the anchor never pays, and the anchor's payment at "
     "maturity is what clears the overdraft.")
rich([("Not in this system: ", True),
      ("collecting from the anchor on the due date, and acting on recourse against the "
       "supplier. Both stay with the credit team, outside the portal.", False)], after=10)

sub("A2. What changed since Round 1")
bullet(" — credit captures the anchor's list of approved suppliers, with the rate the anchor "
       "suggests. A supplier can only raise an invoice against an anchor that lists them.",
       bold_prefix="The anchor's supplier list gates submission")
bullet(" — after the supplier's own approvers, the invoice goes to the anchor's approvers, under "
       "the anchor's own approval rules. The anchor sees the invoice and its documents, never the "
       "supplier's pricing. A decline closes the invoice as rejected.",
       bold_prefix="The anchor confirms every invoice")
bullet(" — approve as raised, hold, or reject. Approving at a lower amount is gone.",
       bold_prefix="Credit's review is a sign-off")
bullet(" — the discount and fee are one charge the bank deducts at payout; the supplier "
       "receives the balance. The portal shows the figure as an **estimated payout** until the "
       "bank has paid, then shows what was sanctioned, deducted and transferred.",
       bold_prefix="The bank takes its charge at payout")
bullet(" — weekdays 08:00–17:00, never on an RTGS holiday.",
       bold_prefix="Payouts run inside a window")
bullet(" — credit captures the supplier's overdraft (facility) account beside the bank client "
       "ID. The payout is drawn from it, so it is required to enable a supplier.",
       bold_prefix="The facility account is captured at setup")
bullet(" — a register of the previous business day's payouts, every weekday at 07:00.",
       bold_prefix="A daily register email")
end_bullets()

sub("A3. Getting in")
rich([("The site is ", False), ("http://13.247.249.182:7095", True),
      (". If it does not open from your network, say so in the channel ", False),
      ("before anything else", True),
      (" — nothing in this pack works until everyone can reach the site.", False)])
rich([("To be signed in as two people at once (you will need to), use ", False),
      ("two different browsers", True),
      (", or one normal window and one private/incognito window. Signing in as a second "
       "person in the same window signs the first one out.", False)])
rich([("One-time codes are ", False), ("switched on for the anchor's confirmation", True),
      (" this round — that step has never been exercised with a code before. Codes come by "
       "email or SMS to the details on the user record; if one does not arrive within a minute, "
       "say so in the channel with the time, and use ", False), ("Resend code", True),
      (" once before reporting it.", False)])
rich([("If a password does not work, ask in the channel and we will reset it. ", False),
      ("A reset email comes from the system, not from a person — it is not phishing. "
       "Please do not delete it.", True)], after=10)

sub("A4. Who does what")
para("Invoice discounting is deliberately a many-hands process. The person who raises "
     "something never approves it, and three separate organisations touch every invoice.",
     after=6)
table(["Stage", "Who", "Logins"],
      [["**Set up the anchor and the supplier** (Part 1)", "Credit — limits and facilities",
        "beatrice.InnBucks, malcom.InnBucks"],
       ["**Submit the invoice** (Part 2)", "The supplier, ABC Holdings", "tim.ABC"],
       ["**Authorise the submission** (Part 2)", "The supplier's own approver", "pBanda.ABC"],
       ["**Confirm the invoice** (Part 3)", "The anchor's approvers",
        "**To be confirmed in the channel before the session** — any anchor user who can "
        "approve transactions; a Confirm Invoice permission also exists for a user who should "
        "confirm without authority over payments"],
       ["**Review the invoice** (Part 4)", "Credit Officer",
        "wmaumbe (Wadzanai), cnyamadzawo (Crispen)"],
       ["**Approve — the bank's final approval** (Part 4)", "Credit Supervisor",
        "dmadya (Denzel), lkuwaza (Luckmore)"]],
      widths=[5.4, 5.0, 6.6])
spacer()
rich([("A Credit Officer reviews. A Credit Supervisor approves. ", False),
      ("They must be different people", True),
      (" — one scenario has you prove the system refuses it.", False)])
rich([("Setting limits, rates and the facility account is a ", False),
      ("separate permission", True),
      (" (“Invoice Discounting Limits Manage”) from reviewing invoices, so the people "
       "who size a facility need not be the people who approve invoices against it. Tell us in "
       "section J who should hold it in production.", False)], after=10)

sub("A5. Three things we need from you before we start")
callout([("1. The anchor’s approved supplier list.", True),
         ("At least one line: the supplier (ABC Holdings for this test), and the discount rate "
          "and fee rate the anchor suggests. Credit captures this in Part 1; it pre-fills the "
          "supplier's pricing.", False),
         ("2. ABC Holdings’ overdraft (facility) account on this environment.", True),
         ("The OD account the bank opened against client 002624. It is captured at setup and "
          "the payout is drawn from it. **It must not be the settlement account** "
          "(010060026240001) — the system refuses that.", False),
         ("3. The two mailboxes.", True),
         ("Which address receives the “pending review” notification, and which receives "
          "the daily payout register. Your Round-1 return named Credit Operations, and the "
          "channel gave sme@innbucks.co.zw for the register — **confirm both in the channel "
          "before the session** so you test with them live. If they have not reached us when "
          "you start, say so and we will switch them on within minutes.", False)])

sub("A6. Reporting something")
rich([("Please post it in the channel with: which ", False), ("step", True),
      (" of this pack you were on, which ", False), ("login", True),
      (" you were using, what you ", False), ("expected", True), (", what ", False),
      ("actually happened", True), (", a ", False), ("screenshot", True),
      (" if you can, and roughly ", False), ("what time", True),
      (". That combination is what lets us find it quickly.", False)], after=10)

# ---- B ---------------------------------------------------------------------
heading("B.  The journey at a glance")
table(["Step", "Who", "What happens"],
      [["1", "Credit team",
        "One-time setup of the anchor: enable it as a debtor with its limit, and capture its "
        "approved supplier list with the suggested rates."],
       ["2", "Credit team",
        "One-time setup of the supplier: enable it with a limit, an expiry date, its rates "
        "(pre-filled from the anchor's suggestion) and its facility account. Nothing works "
        "before this."],
       ["3", "Supplier",
        "Submits an unpaid invoice against an anchor that lists them: amount, dates, "
        "supporting documents, accepts the recourse terms. Sees the facility still available "
        "and the estimated payout before submitting."],
       ["4", "Supplier's approver",
        "Authorises the submission — the same maker-checker as other transfers. The "
        "initiator can never authorise their own."],
       ["5", "Anchor's approvers",
        "Confirm the invoice is genuine, under the anchor's own approval rules, with a "
        "one-time code. A decline closes it as rejected with the reason."],
       ["6", "Credit Officer",
        "Reviews the invoice and its documents. Approves it as raised, puts it on hold, or "
        "rejects it with a reason."],
       ["7", "Credit Supervisor",
        "Gives the bank's final approval. Must be a different person from the officer."],
       ["8", "The system",
        "Inside the payout window, applies for the invoice amount on the facility in Bankers "
        "Realm; the bank deducts its charge and the balance is transferred to the settlement "
        "account. Nobody pushes the money by hand."],
       ["9", "Supplier",
        "Is emailed that the funds have landed. The invoice shows **Disbursed**, with what was "
        "sanctioned, what was deducted and what was transferred."],
       ["10", "Credit team",
        "Receives the register of the previous business day's payouts at 07:00."]],
      widths=[1.3, 3.5, 12.2])

# ---- C ---------------------------------------------------------------------
heading("C.  The words you will see")
para("Statuses matter here, because an invoice passes through three separate approval chains "
     "— the supplier's, the anchor's, then the bank's. This is the vocabulary:", after=6)
table(["What you see", "What it means", "Who has it"],
      [["**Initiated**", "Submitted, waiting for the supplier's own approvers", "The supplier"],
       ["**Partially approved**",
        "One of the supplier's approvers has authorised it, and it still needs another. "
        "**It is not yet with the anchor.**", "The supplier"],
       ["**Awaiting debtor confirmation**",
        "The supplier's side is finished. The anchor's approvers must now confirm the invoice "
        "is genuine. The anchor sees it as **Awaiting your confirmation** \u2014 and this is the "
        "FIRST moment the anchor or the bank sees the invoice at all", "The anchor"],
       ["**Approved — pending bank review**",
        "The anchor has confirmed it. It is now in the credit team's queue; the anchor sees "
        "**Pending bank review** until the bank decides", "Credit Officer"],
       ["**On hold**",
        "An officer has paused it and asked a question. The supplier has been emailed the "
        "reason", "The supplier"],
       ["**Pending bank approval**",
        "An officer has given the first of the bank's two approvals (the bank's queue calls "
        "this **Partially approved**). Waiting for a supervisor's", "Credit Supervisor"],
       ["**Bank approved \u2014 pending disbursement**",
        "The bank has approved it. The payout is queued and runs automatically inside the "
        "payout window; the supplier sees this one label until the money lands", "The system"],
       ["**Disbursed**",
        "The money has landed on the supplier's settlement account", "Done"],
       ["**Rejected**",
        "Turned down by the anchor or the bank, with a reason the supplier can see (an "
        "anchor's reason is marked “Debtor:”). Final — the supplier raises a fresh "
        "invoice if they want to try again", "Final"],
       ["**Cancelled**",
        "The supplier withdrew it before it was decided. They can resubmit it pre-filled",
        "Final"],
       ["**Error**",
        "The payout was attempted and could not complete, or the anchor's confirmation could "
        "not be requested. Tell us — these need looking at", "Needs us"]],
      widths=[4.4, 9.6, 3.0])

# ---- D ---------------------------------------------------------------------
heading("D.  Setup values for Part 1")
rich([("These are the real Bankers Realm details for this environment. ", False),
      ("USD only this round.", True)], after=6)
table(["What you need", "Value"],
      [["The anchor (debtor) to enable", "client **008350** — account **010060083500001** (USD)"],
       ["Bankers Realm client ID for ABC Holdings (the supplier)", "**002624**"],
       ["ABC Holdings' settlement account (where the money lands)", "**010060026240001**  (USD)"],
       ["ABC Holdings' overdraft (facility) account (where the money is drawn from)",
        "**You bring this** (A5) — it must differ from the settlement account"],
       ["The anchor's suggested rates for ABC Holdings", "**You bring these** (A5)"],
       ["Supplier limit, expiry date, anchor limit",
        "**Your call** — choosing them is part of what you are testing"],
       ["Spare client, if a second supplier or anchor is needed",
        "**021205** — accounts 010060212050001 / 010060212050003 (both USD)"]],
      widths=[8.0, 9.0])
spacer()
para("Three things to keep in mind when you choose the limits:", after=3)
bullet("above the invoices you plan to submit in Part 2 — except for scenario 2.8, where "
       "you will deliberately breach it.", bold_prefix="Keep the supplier limit comfortably ")
bullet(" than the supplier limit, so scenario 2.9 can breach the anchor's limit without "
       "breaching the supplier's.", bold_prefix="Set the anchor's limit lower")
bullet(", so set the expiry well out.",
       bold_prefix="An invoice cannot be due after the supplier limit's expiry date")
end_bullets()

# ---- E ---------------------------------------------------------------------
page_break()
heading("E.  Part 1 — set the anchor and the supplier up (credit team)", space_before=0)
rich([("Sign in to the back office and open ", False), ("Corporates", True),
      (". The anchor comes first: a supplier can only be set up against an anchor that "
       "already lists them.", False)], after=6)

sub("The anchor")
scenarios([
    ["1.1", "**Look before you set up.** In a second browser, sign in to the supplier's "
            "portal as tim.ABC and try to open Invoice Discounting.",
     "The supplier gets nowhere. A corporate that is not enabled as a supplier has no "
     "access to the feature at all."],
    ["1.2", "**Enable the anchor.** Find client 008350, open its Invoice Discounting tab, "
            "enable it as a debtor with its own limit, and save.",
     "It saves. An **Approved Suppliers** card appears on the tab — empty, telling you "
     "no supplier is listed yet."],
    ["1.3", "**Capture the anchor's supplier list.** On the Approved Suppliers card, add "
            "ABC Holdings with the discount rate and fee rate the anchor suggested.",
     "ABC Holdings is listed with the suggested rates, who added it and when. The rates are "
     "a suggestion — credit decides the supplier's actual pricing in 1.8."],
    ["1.4", "**Add the same supplier again.** Try to add ABC Holdings a second time.",
     "It refuses — the supplier is already listed."],
])

sub("The supplier")
rich([("Now find ", False), ("ABC Holdings", True), (" and open its ", False),
      ("Invoice Discounting", True),
      (" tab. This is where the bank decides who may discount invoices, up to how much, "
       "at what price, and from which facility.", False)], after=6)
scenarios([
    ["1.5", "**Look at the tab before the anchor lists this supplier.** Open a corporate no "
            "anchor has listed (the spare client 021205 will do), toggle Enabled as Supplier.",
     "The supplier settings unfold under the toggle, and a warning under it says the corporate "
     "is not on any anchor's approved supplier list and enabling will be refused. Save with the "
     "toggle on to prove it refuses. ABC Holdings, listed in 1.3, shows **Approved supplier of "
     "Probrands** instead."],
    ["1.5a", "**Try a limit with no client ID.** On ABC Holdings, enter a supplier limit but "
             "leave Client ID empty, and save.",
     "It refuses. The client ID is what ties the limit to the facility in core banking, so it "
     "is required before a limit can be set. The field accepts digits only."],
    ["1.6", "**Try to skip the expiry date.** Enter the bank client ID and a supplier "
            "limit, but no expiry date, and save.",
     "It refuses — a supplier limit must carry an expiry date. There is no built-in "
     "default any more."],
    ["1.7", "**Try to skip the facility account.** Enter the bank client ID, a limit, an "
            "expiry date and the rates, but leave Facility Account empty, and save.",
     "It refuses — “Facility account is required when enabled as a supplier”. "
     "The payout is drawn from this account, so nothing can be enabled without it."],
    ["1.8", "**Enable ABC Holdings as a supplier.** Enter client ID 002624, the "
            "facility account, a supplier limit and an expiry date. Watch the rate fields.",
     "The discount and fee rates **pre-fill from the anchor's suggestion** in 1.3; you may "
     "keep or change them. It saves and shows the limit, expiry, rates and facility account. "
     "The facility is created **at the bank first** — if the Bankers Realm side fails, "
     "nothing is saved here either."],
    ["1.9", "**Try to remove the rates.** Clear the discount rate and save.",
     "It refuses — a supplier that is enabled must carry both rates. Pricing is per "
     "supplier; there is no bank-wide default."],
    ["1.10", "**Change the limit.** Come back and increase (or decrease) the supplier "
             "limit, and save.",
     "It saves, and updates the same facility at the bank rather than creating a second "
     "one."],
    ["1.11", "**Change only the facility account.** Correct the facility account and save "
             "nothing else.",
     "It saves and the change is recorded on the client's Audit Trail tab with the old and "
     "new account."],
    ["1.12", "**Take ABC off the anchor's list, then put it back.** On the anchor "
             "(008350), remove ABC Holdings from Approved Suppliers. In the supplier's "
             "browser, start a new invoice. Then re-add ABC on the anchor.",
     "While removed, the supplier's invoice form offers **no debtor to pick** and says why, and "
     "ABC's own tab warns it is no longer listed. Re-added, the anchor is selectable again."],
    ["1.13", "**Look again as the supplier.** Back in the supplier's browser, refresh "
             "Invoice Discounting.",
     "It is now reachable — no need to sign out and back in. The supplier can see the "
     "facility you just gave them and the rates they will be charged."],
])

# ---- F ---------------------------------------------------------------------
page_break()
heading("F.  Part 2 — as the supplier (ABC Holdings)", space_before=0)
rich([("Sign in to the supplier's portal as ", False), ("tim.ABC", True), (".", False)])
rich([("Statuses in order: ", False), ("Initiated", True),
      (" (waiting for ABC's own approver) → ", False),
      ("Awaiting debtor confirmation", True), (" (with the anchor) → ", False),
      ("Approved — pending bank review", True), (" (with the credit team) → ", False),
      ("Bank approved — pending disbursement", True), (" (payout on its way) → ", False), ("Disbursed", True),
      (" (money landed).", False)], after=6)
scenarios([
    ["2.1", "**Submit an invoice, end to end.** Pick the anchor, the settlement account, "
            "an invoice number and amount, the dates, attach a PDF, tick the recourse "
            "terms, and authorise.",
     "A guided four-step form, with the facility still available shown at the top. The "
     "review step shows the discount, the fee and an **Estimated Payout**, and says the bank "
     "deducts the charge when it pays out. You reach a success message with the invoice's "
     "reference, the invoice shows as awaiting authorisation, and the approver is emailed."],
    ["2.2", "**Check the estimate by hand.** Take the amount, the rates on the form and "
            "the days to the due date.",
     "Discount = amount × discount rate × days ÷ 365. Fee = amount × fee rate. "
     "Estimated payout = amount − discount − fee. For USD 5,000 at 12% over 60 days "
     "with a 2.5% fee: 98.63 + 125.00, so USD 4,776.37. It is labelled an estimate: the bank "
     "applies one rounded percentage at payout, so the paid figure can differ by cents (see "
     "4.11)."],
    ["2.3", "**Check the facility figure moved.** Look at the available facility on the "
            "form again.",
     "It has come down by the amount you just submitted — the facility reflects "
     "invoices in flight, not just those already paid out."],
    ["2.4", "**Check the anchor list.** Open the debtor picker on a new invoice.",
     "Only anchors that list ABC Holdings as an approved supplier are offered — an "
     "enabled debtor that has not listed ABC does not appear."],
    ["2.5", "**Try to submit without a document.** Leave the supporting document off and "
            "try to continue.",
     "The form stops you — at least one supporting document is required. You may "
     "attach up to five."],
    ["2.6", "**Try to skip the recourse terms.** Leave the recourse terms box unticked "
            "and try to submit.",
     "It refuses. You must accept the terms, and every approver confirms the same terms "
     "again when they authorise."],
    ["2.7", "**Submit the same invoice twice.** Try another invoice with the same invoice "
            "number against the same anchor while the first is still in flight.",
     "The second is refused. (An invoice number can be reused once the first one is "
     "finished with — rejected or cancelled.)"],
    ["2.8", "**Try an amount above the supplier limit.** Submit an invoice for more than "
            "the supplier limit you set in Part 1.",
     "It refuses, and tells you the outstanding invoices plus this amount exceed the "
     "approved limit."],
    ["2.9", "**Try an amount above the anchor's limit.** Submit an invoice within the "
            "supplier limit but above the anchor's limit from 1.2.",
     "It refuses, and the message names the **debtor's** limit, not the supplier's."],
    ["2.10", "**Try the facility account as the settlement account.** If ABC's overdraft "
             "account appears in the settlement account list, choose it and continue.",
     "It refuses — the settlement account cannot be the facility account. (If the "
     "account is not offered in the list, note “not offered”: that is also correct.)"],
    ["2.11", "**Try a due date too close.** Submit with a due date only a day or two away.",
     "It refuses — there is a minimum number of days between today and the due date. "
     "Note the number it quotes; section J asks whether it is the right one."],
    ["2.12", "**Try an issue date in the future.** Set the invoice's issue date to "
             "tomorrow.",
     "It refuses — an invoice cannot be issued in the future."],
    ["2.13", "**Approve it as the second person.** In the other browser, sign in as "
             "pBanda.ABC, open the invoice and approve it.",
     "You confirm the recourse terms again. The invoice then shows **Awaiting debtor "
     "confirmation** — it is with the anchor, not yet with the bank — and the "
     "anchor's confirmers are emailed."],
    ["2.14", "**Try to approve your own submission.** As tim.ABC, the person who "
             "submitted, try to approve it.",
     "You cannot. The initiator is never allowed to be the approver."],
    ["2.15", "**Cancel one while the anchor has it, then resubmit it.** Submit another "
             "invoice, have pBanda.ABC approve it, cancel it while it shows Awaiting debtor "
             "confirmation, then choose to resubmit.",
     "It moves to **Cancelled**. The anchor, who had already been asked to confirm it, "
     "sees it as **Withdrawn by supplier** with nothing left to do. The resubmit form "
     "opens pre-filled — only the settlement account and the documents need choosing "
     "again."],
    ["2.16", "**Check the facility came back.** After the cancellation (and after any "
             "rejection in Parts 3 and 4), look at the available facility.",
     "It has gone back up by the amount of the cancelled or rejected invoice."],
    ["2.17", "**Run one invoice under tiered approval.** Ask in the channel to have ABC "
             "switched to tiered approval, with two amount bands. Submit an invoice in the "
             "upper band and have it approved.",
     "The band decides how many approvals it needs; after the first it shows **Partially "
     "approved** and only after the last does it move to the anchor. An invoice in the "
     "lower band moves after one. Ask to be switched back afterwards."],
])

# ---- G ---------------------------------------------------------------------
page_break()
heading("G.  Part 3 — as the anchor (client 008350)", space_before=0)
rich([("Sign in to the portal as one of the anchor's users who can ", False),
      ("approve transactions", True), (" (or holds Confirm Invoice \u2014 A4). The menu item is ", False),
      ("Supplier Invoices", True), (" \u2014 under Invoice Discounting when the company is also a "
       "supplier, at the top level otherwise. An invoice appears here only once the supplier's own "
       "approvers have finished with it \u2014 never while it is still theirs to approve.", False)])
rich([("This is the step that has never been tested before. ", True),
      ("The anchor never sees the supplier's pricing — only the invoice, its dates, its "
       "documents and who raised it.", False)], after=6)
scenarios([
    ["3.1", "**Check the email.** After 2.13, check the anchor confirmer's mailbox.",
     "An email says a supplier has submitted an invoice against the anchor and asks for "
     "confirmation, naming the supplier, invoice number and amount. It tells you where to "
     "sign in; it carries no link to click."],
    ["3.2", "**Open Supplier Invoices.**",
     "The invoice is listed as **Awaiting your confirmation** with the supplier, invoice "
     "number, amount and due date. Invoices already confirmed or declined are listed with "
     "their outcome."],
    ["3.3", "**Open it and check what the anchor can see.**",
     "The invoice's number, amount, issue and due dates, the supplier's name, the documents "
     "(which you can open and download) and the recourse wording. **No discount rate, fee, "
     "estimated payout, settlement account or facility figures** — those are between "
     "the supplier and the bank."],
    ["3.4", "**Confirm it.** Choose Confirm, enter the one-time code that arrives.",
     "It moves to **Approved — pending bank review**. The supplier's page shows "
     "**Confirmed by** with the anchor user's name; the supplier and the credit team are "
     "emailed."],
    ["3.5", "**Decline one, with a reason.** On another invoice (submit and approve a fresh "
            "one in Part 2), choose Decline with a written reason and the code.",
     "It becomes **Rejected**. The supplier sees the reason marked “Debtor: …” on "
     "the portal and by email. It does not come back for correction — the supplier "
     "raises a fresh invoice."],
    ["3.6", "**Try it as an anchor user who cannot approve transactions.** Sign in as an "
            "anchor user with neither Approve Transaction nor Confirm Invoice.",
     "Supplier Invoices is not in their menu, and typing the address gives Access denied. "
     "The anchor's pages exist only for the people who confirm."],
    ["3.7", "**Resend the code.** On a confirmation, ask for the code to be resent, "
            "choosing the other channel if offered.",
     "A fresh code arrives; the old one no longer works."],
])

sub("Under each of the anchor's approval rules")
para("The anchor confirms under its OWN approval rules, exactly as it approves its own "
     "transfers. Ask in the channel to have client 008350 switched between the four rules "
     "below (we will do it while you wait), and run one confirmation under each. Each row is "
     "a scenario: tick it when the behaviour matches.", after=6)
scenarios([
    ["3.8", "**Simple** — one confirmer.",
     "One anchor user who can approve transactions confirms, with a code, and the invoice "
     "moves to the bank. There is **no automatic confirmation** — someone at the anchor must act."],
    ["3.9", "**Basic** — one confirmer, maker-checker.",
     "Same as Simple from the anchor's side: one confirmation moves it on. (The "
     "“maker” is the supplier, so the initiator-cannot-approve rule never bites "
     "the anchor.)"],
    ["3.10", "**Extended** — two confirmers.",
     "The first anchor user's action records as **verified** and the invoice stays awaiting "
     "confirmation; the second user's action confirms it and moves it to the bank. The same "
     "user cannot do both."],
    ["3.11", "**Tiered** — confirmers by amount band. Set two bands on the anchor and "
             "submit one invoice inside the lower band and one inside the upper.",
     "Each invoice needs the confirmations its band demands. Then submit one whose amount "
     "falls in **no band at all**."],
    ["3.12", "**The no-band case, from the bank's side.** Open the invoice from 3.11 whose "
             "amount fell outside every band, in the back office.",
     "It sits **Awaiting debtor** with a note that the anchor's confirmation could not be "
     "requested and why. Fix the anchor's bands, then use **Resend to Debtor** on the "
     "invoice — it reaches the anchor's confirmers."],
    ["3.13", "**Anchor with nobody to confirm.** Remove Approve Transaction and Confirm "
             "Invoice from every user at the anchor, submit and approve an invoice, then look "
             "in the back office.",
     "The invoice parks as in 3.12, saying no user at the anchor can confirm it, and the "
     "credit team is emailed. Restore the permission and Resend to Debtor."],
])

# ---- H ---------------------------------------------------------------------
page_break()
heading("H.  Part 4 — as the credit team", space_before=0)
rich([("Back in the back office, open ", False), ("Invoice Discounting → Invoices", True),
      (". Invoices the anchor has confirmed land in this queue, and the counts at the top "
       "show what is waiting. The **Awaiting Debtor** filter shows what is still with an "
       "anchor. An invoice still with the supplier's own approvers is not in this list at all "
       "— the bank first sees it when it reaches the anchor.", False)])
rich([("Two of you are needed for this part", True),
      (" — one to review, a different one to approve.", False)], after=6)

callout([("The “pending review” email depends on the mailbox we asked for in A5.", True),
         ("If you have given it to us, you should receive an email as each invoice lands in "
          "the queue — please check it arrived and reads well, and note it in 4.1. If we "
          "do not have the address yet, nothing is being sent: **that is not a fault, "
          "please do not report it as one** — post the address in the channel and we "
          "will switch it on while you carry on.", False)])

scenarios([
    ["4.1", "**Find the invoice.** Open the Invoices queue after 3.4, and check your "
            "team mailbox.",
     "It is there with the supplier, debtor, amount and status, and the counts at the "
     "top reflect it. If we have your mailbox, a “pending review” email has arrived "
     "for it — check it reads well and carries what you need."],
    ["4.2", "**Open it and check the detail.** As a Credit Officer (wmaumbe or "
            "cnyamadzawo), open the invoice.",
     "Everything the supplier submitted is there, including the documents, which you can "
     "open, the exact recourse wording they accepted, the pricing quoted at submission with "
     "the **Estimated Payout**, the facility account, and **who at the anchor confirmed it** "
     "and when."],
    ["4.3", "**Review it.** Choose Approve.",
     "A confirmation says this is the **first of two approvals** and what to check — there is "
     "no amount to change and no reason to give. It moves to **Partially approved** with your "
     "name as the reviewer (the supplier sees **Pending bank approval**)."],
    ["4.4", "**Try to approve your own review.** As the same officer, try to give the "
            "bank's final approval.",
     "You cannot — the approval must come from a different person."],
    ["4.5", "**Approve it as the supervisor.** Sign in as dmadya or lkuwaza and approve.",
     "The confirmation says this is the **second of two approvals** and that the payout then "
     "runs inside the window. It becomes **Approved \u2014 pending disbursement** for you and for the "
     "supplier, and **Approved by the bank** for the anchor. The record shows who reviewed and "
     "who approved. The supplier is emailed."],
    ["4.6", "**Put one on hold, then release it.** On another invoice, use Hold with a "
            "reason, then Release.",
     "On hold, the supplier is emailed your reason. Released, it returns to the review "
     "queue."],
    ["4.7", "**Check the supplier's side of a hold.** In the supplier's browser, look at "
            "that invoice.",
     "The supplier can see it is on hold and why."],
    ["4.8", "**Reject one, with a reason.** Reject an invoice with a written reason.",
     "The supplier sees **Rejected** and your reason, on the portal and by email. The "
     "facility figure goes back up (2.16)."],
    ["4.9", "**Try Resend to Debtor on a live confirmation.** On an invoice that is "
            "Awaiting Debtor and has NOT parked, press Resend to Debtor.",
     "It refuses — the anchor already has a live request. Resend is only for a request "
     "that could not be made (3.12, 3.13)."],
    ["4.10", "**Watch the money go out.** After an invoice is **Bank approved** inside the "
             "window (08:00–17:00, Monday to Friday, not an RTGS holiday), wait. The "
             "payout runs roughly **every five minutes**.",
     "The invoice moves to **Disbursed** and the supplier is emailed that the funds have "
     "landed. Both the supplier's page and yours show a **Payout** block: **Sanctioned** "
     "(the invoice amount), **Charge Deducted** and **Transferred**. If it has not moved "
     "within about fifteen minutes inside those hours, tell us — do not wait it out."],
    ["4.11", "**Check the payout by hand.** Take the Sanctioned, Charge Deducted and "
             "Transferred figures from 4.10.",
     "Charge % = (discount + fee) ÷ amount, rounded to two decimals. Charge deducted = "
     "amount × charge %. Transferred = amount − charge deducted, and it must equal "
     "what landed on the settlement account in Bankers Realm. For the 2.2 example: 223.63 "
     "÷ 5,000 = 4.47%, charge 223.50, **transferred USD 4,776.50** (13 cents more than "
     "the estimate, because the bank applies the rounded percentage). **Tick this only if the "
     "three figures reconcile and the bank statement agrees.**"],
    ["4.12", "**Approve one outside the window.** Give an invoice its final approval after "
             "17:00, or at a weekend.",
     "The supplier keeps seeing **Bank approved — pending disbursement** — nothing pays "
     "out overnight or at the weekend — and it moves to Disbursed within minutes of 08:00 "
     "on the next business morning."],
    ["4.13", "**Check the audit trail.** Open the client's Audit Trail tab.",
     "Every step is recorded — who submitted, who authorised, who at the anchor "
     "confirmed, who reviewed, who approved, and the payout — each with a name and a "
     "time."],
    ["4.14", "**Check the register the next morning.** At 07:00 on the next business day, "
             "check the register mailbox from A5.",
     "An email lists every payout of the previous business day (Monday's covers Friday to "
     "Sunday): date, supplier, invoice number, amount applied, charge deducted, amount paid, "
     "currency and status, as an attached spreadsheet. On a day with no payouts it still "
     "arrives, saying so."],
    ["4.15", "**Export the invoices.** As a Credit Supervisor, use Export on the invoices "
             "list with a date range; then try it as a Credit Officer.",
     "The supervisor gets a spreadsheet for the range (the range has a maximum length and "
     "says so). The officer is refused — export is a separate permission."],
])

# ---- I ---------------------------------------------------------------------
page_break()
heading("I.  Questions we have already been asked", space_before=0)
para("Answered here so you do not have to ask them. If an answer is not what you expect "
     "operationally, that itself is feedback — please say so in section J or K.",
     after=6)

qa = [
    ("Is this real money?",
     "It is a real Bankers Realm facility on a test environment, using test client IDs "
     "supplied by the Bankers Realm team. Treat the amounts as real for the purposes of "
     "the test."),
    ("How is the charge worked out, and who takes it?",
     "The supplier is quoted a discount (the rate, pro-rated over the days to the due date) "
     "and a fee (a flat percentage). At payout the bank applies the two together as one "
     "percentage of the invoice amount, deducts it, and the balance is transferred to the "
     "settlement account. The portal calls the quoted figure an estimate for that reason, "
     "and shows the bank's actual figures once it has paid."),
    ("What is the anchor's suggested rate for?",
     "A suggestion. When credit enables the supplier, the rate fields pre-fill from it; "
     "credit keeps or changes them, and what credit saves is what the supplier is charged."),
    ("How long between the bank approving and the money landing?",
     "Inside the payout window — 08:00 to 17:00, Monday to Friday, not on an RTGS "
     "holiday — within about five minutes. An invoice approved at 16:58 on a Friday pays "
     "out on Monday morning, a few minutes after 08:00."),
    ("What if the payout fails?",
     "The system retries automatically for a few attempts, picking up from whichever stage "
     "failed rather than starting again. If the bank refuses the sanction, returns no "
     "balance, or returns a balance that does not match what the supplier was quoted, it "
     "stops and does not transfer. The invoice moves to Error, every attempt is recorded, "
     "and the review mailbox is emailed. An invoice in Error needs us."),
    ("What does the supplier get told, and when?",
     "Their approvers are emailed when an invoice needs authorising. The supplier is emailed "
     "when the anchor confirms or declines it, when the bank approves, rejects, holds or "
     "releases it, and again when the funds land. The rejection and hold emails carry the "
     "reason."),
    ("Can a supplier fix a rejected invoice and resend it?",
     "No. A rejection — by the anchor or by the bank — is final and the supplier "
     "raises a fresh invoice, which goes through every approver again. If you only need "
     "something corrected or explained, use Hold rather than Reject."),
    ("What if the anchor never confirms?",
     "The invoice waits with the anchor. The supplier can cancel it and resubmit; the bank "
     "cannot confirm on the anchor's behalf. Tell us in section J if you want a reminder or "
     "an expiry."),
    ("What is the penalty rate, and where is it set?",
     "It is managed inside Bankers Realm on the facility. Nothing in the portal depends on "
     "it and it is not shown to the supplier."),
    ("Who chases the anchor on the due date?",
     "You do, outside this system. The portal does not yet track repayment, collection or "
     "recourse — that is a later phase."),
]
for q, a in qa:
    para(q, bold=True, after=2)
    para(a, after=8)

# ---- J ---------------------------------------------------------------------
heading("J.  Decisions we need from you")
para("Some of these came back blank in Round 1, and some are new to this model. They are "
     "running on provisional settings today, and we need your real ones before go-live.",
     after=6)
table(["#", "What we need", "Currently", "Your answer"],
      [["J1", "**The recourse terms wording**, exactly as the supplier and every approver "
              "should see it. This is the wording the system records as binding. Blank in "
              "Round 1.",
        "A provisional wording is in place — read it on the submission form and tell us "
        "what it should say.", ""],
       ["J2", "**Minimum tenor** — how many days out, at the least, may an invoice be "
              "due? Confirm 7, or give us the number.",
        "**7 days**", ""],
       ["J3", "**Maximum invoice age** — how old may an invoice be, counting from its "
              "issue date, and still be discountable? Round 1 said 90 days; confirm.",
        "**90 days**", ""],
       ["J4", "**Maximum single invoice amount.** Round 1 said USD 1,000,000; confirm, or "
              "tell us there should be no per-invoice ceiling beyond the facility.",
        "**USD 1,000,000**", ""],
       ["J5", "**Rates.** Round 1 said credit sets them per supplier, 1%–5%, default 3%. "
              "Confirm the range and whether the anchor's suggestion should be allowed to "
              "fall outside it.", "Per supplier, set by credit; no range enforced", ""],
       ["J6", "**Gross applied, net paid — confirm you are happy with it.** The bank "
              "applies for the **full invoice amount** on the facility, deducts one charge, "
              "and the supplier receives the balance. There is no advance percentage and no "
              "retention. Round 1 mentioned 90%; the model you returned in September does "
              "not. Confirm the September model.", "Full amount applied, charge deducted, "
        "balance paid", ""],
       ["J7", "**The two mailboxes** — asked for in A5 and configured during setup. "
              "Confirm here the addresses for **production**, for the pending-review "
              "notification and for the daily register.", "Whatever you sent us in A5", ""],
       ["J8", "**What should the supplier be told while they wait?** Between the bank "
              "approving and the money landing, the supplier sees **Bank approved** and gets "
              "no further message until the funds arrive. Is that enough? And if a payout "
              "fails and needs us, who should be told — the supplier, your team, or both?",
        "Nothing sent between approval and arrival; failures go to the review mailbox", ""],
       ["J9", "**Should an unconfirmed invoice expire?** Today it waits with the anchor "
              "indefinitely. Tell us if it should lapse after a number of days, or if the "
              "anchor should be reminded.", "Waits indefinitely", ""],
       ["J10", "**Who should hold which role** in production — who sizes facilities "
               "(limits, rates, facility account), who reviews, who approves, who may export, "
               "and whether every transaction approver at an anchor should confirm invoices "
               "or only named users (Confirm Invoice).", "", ""]],
      widths=[1.0, 8.0, 4.2, 3.8], answer_cols=(3,))

# ---- K ---------------------------------------------------------------------
page_break()
heading("K.  Anything else you noticed", space_before=0)
para("Anything that does not fit a scenario above — wording, layout, something missing, "
     "something that should work differently, something a supplier, an anchor or your team "
     "would trip over. Please be blunt; this is the most useful section in the document.",
     after=6)
answer_box(height_lines=12)

# ---- L ---------------------------------------------------------------------
heading("L.  Sign-off")
rich([("When you have been through the scenarios, send this document back with the ", False),
      ("OK?", True), (" and ", False), ("comments", True),
      (" columns filled in, and tell us plainly: ", False),
      ("“we are happy to go live”", True), (", or not yet and why.", False)])
para("Your returned copy of this document is the sign-off record for this round. Round 1 "
     "came back without this block filled in, which is why nothing could be closed off "
     "— please do not skip it.", after=8)
table(["", ""],
      [["Name", ""], ["Role", ""], ["Date", ""], ["Happy to go live?", ""],
       ["Scenarios not run, and why", ""]],
      widths=[5.0, 12.0], answer_cols=(1,))

doc.save(OUT_DOCX)
with open(OUT_MD, "w", encoding="utf-8", newline="\n") as fh:
    fh.write("\n".join(MD).rstrip() + "\n")
print("saved:", OUT_DOCX)
print("saved:", OUT_MD)
