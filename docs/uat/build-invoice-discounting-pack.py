"""Build the Invoice Discounting UAT pack .docx.

Mirrors the telegraphic-transfer pack's look: title block, lettered sections,
bordered tables with a shaded header row, and shaded answer cells so the
recipient can see exactly where to type.
"""
import copy
from docx import Document
from docx.enum.table import WD_TABLE_ALIGNMENT
from docx.enum.text import WD_ALIGN_PARAGRAPH
from docx.oxml import OxmlElement
from docx.oxml.ns import qn
from docx.shared import Pt, RGBColor, Cm

ACCENT = RGBColor(0x1F, 0x497D)  if False else RGBColor(0x1F, 0x49, 0x7D)
GREY = "F2F2F2"
ANSWER = "FFFDF0"
WARN = "FFF4E5"

doc = Document()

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
    tbl = table._tbl
    tblPr = tbl.tblPr
    borders = OxmlElement("w:tblBorders")
    for edge in ("top", "left", "bottom", "right", "insideH", "insideV"):
        el = OxmlElement(f"w:{edge}")
        el.set(qn("w:val"), "single")
        el.set(qn("w:sz"), "4")
        el.set(qn("w:color"), "BFBFBF")
        borders.append(el)
    tblPr.append(borders)


def para(text="", size=10.5, bold=False, italic=False, after=6, colour=None):
    p = doc.add_paragraph()
    p.paragraph_format.space_after = Pt(after)
    if text:
        r = p.add_run(text)
        r.font.size = Pt(size)
        r.bold = bold
        r.italic = italic
        if colour:
            r.font.color.rgb = colour
    return p


def rich(parts, after=6):
    """parts: list of (text, bold) tuples."""
    p = doc.add_paragraph()
    p.paragraph_format.space_after = Pt(after)
    for text, bold in parts:
        r = p.add_run(text)
        r.font.size = Pt(10.5)
        r.bold = bold
    return p


def heading(text, size=14, space_before=16):
    p = doc.add_paragraph()
    p.paragraph_format.space_before = Pt(space_before)
    p.paragraph_format.space_after = Pt(6)
    r = p.add_run(text)
    r.bold = True
    r.font.size = Pt(size)
    r.font.color.rgb = ACCENT
    return p


def bullet(text, bold_prefix=None):
    p = doc.add_paragraph(style="List Bullet")
    p.paragraph_format.space_after = Pt(3)
    if bold_prefix:
        r = p.add_run(bold_prefix)
        r.bold = True
        r.font.size = Pt(10.5)
    r = p.add_run(text)
    r.font.size = Pt(10.5)
    return p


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
            # **bold** segments
            for j, seg in enumerate(str(val).split("**")):
                if seg:
                    r = p.add_run(seg)
                    r.bold = (j % 2 == 1)
                    r.font.size = Pt(9.5)
            if i in answer_cols:
                shade(cells[i], ANSWER)
    if widths:
        for r_ in t.rows:
            for i, w in enumerate(widths):
                r_.cells[i].width = Cm(w)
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
        for j, seg in enumerate(text.split("**")):
            if seg:
                r = p.add_run(seg)
                r.bold = bold or (j % 2 == 1)
                r.font.size = Pt(10)
    doc.add_paragraph().paragraph_format.space_after = Pt(2)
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
    return t


# ---- title -----------------------------------------------------------------
p = doc.add_paragraph()
p.paragraph_format.space_after = Pt(0)
r = p.add_run("Invoice Discounting")
r.bold = True
r.font.size = Pt(24)
r.font.color.rgb = ACCENT

p = doc.add_paragraph()
p.paragraph_format.space_after = Pt(2)
r = p.add_run("UAT pack \u2014 from setup to the money landing")
r.font.size = Pt(13)
r.font.color.rgb = RGBColor(0x59, 0x59, 0x59)

p = doc.add_paragraph()
p.paragraph_format.space_after = Pt(10)
r = p.add_run("InnBucks MicroBank \u00b7 Online Banking     |     Test environment: "
              "http://13.247.249.182:7095     |     For Credit and Operations")
r.font.size = Pt(9.5)
r.font.color.rgb = RGBColor(0x59, 0x59, 0x59)

para("This pack replaces the short version shared on 19 August. Everything you need is now "
     "in this one document \u2014 the logins, the setup values, the test script and the "
     "questions we need answered. You should not need to go hunting through Slack for "
     "anything.", after=10)

# ---- A ---------------------------------------------------------------------
heading("A.  Before you start", space_before=6)

para("What this feature does", bold=True, after=3)
para("Invoice discounting lets a corporate supplier turn an unpaid invoice into cash before "
     "the due date. The supplier submits the invoice on the portal, their own approvers "
     "authorise it, our credit team reviews and confirms it, and the payout then runs "
     "automatically through the supplier's overdraft facility in Bankers Realm.")
para("The supplier is the borrower. The advance sits as an overdraft on their facility, the "
     "recourse terms make them liable if the debtor never pays, and the debtor's payment at "
     "maturity is what clears the overdraft.")
rich([("Not in this system: ", True),
      ("collecting from the debtor on the due date, and acting on recourse against the "
       "supplier. Both stay with the credit team, outside the portal.", False)], after=10)

para("Getting in", bold=True, after=3)
rich([("The site is ", False), ("http://13.247.249.182:7095", True),
      (". If it does not open from your network, say so in the channel ", False),
      ("before anything else", True),
      (" \u2014 nothing in this pack works until everyone can reach the site.", False)])
rich([("To be signed in as two people at once (you will need to), use ", False),
      ("two different browsers", True),
      (", or one normal window and one private/incognito window. Signing in as a second "
       "person in the same window signs the first one out.", False)])
rich([("If a password does not work, ask in the channel and we will reset it. ", False),
      ("A reset email comes from the system, not from a person \u2014 it is not phishing. "
       "Please do not delete it.", True)], after=10)

para("Who does what", bold=True, after=3)
para("Invoice discounting is deliberately a four-hands process on both sides. The person who "
     "raises something never approves it.", after=6)
table(["Stage", "Who", "Logins"],
      [["**Set the limits** (Part 1)", "Credit \u2014 anchor limits",
        "beatrice.InnBucks, malcom.InnBucks"],
       ["**Submit the invoice** (Part 2)", "The customer, ABC Holdings", "tim.ABC"],
       ["**Authorise the submission** (Part 2)", "The customer's own approver", "pBanda.ABC"],
       ["**Review the invoice** (Part 3)", "Credit Officer",
        "wmaumbe (Wadzanai), cnyamadzawo (Crispen)"],
       ["**Confirm \u2014 the bank's final approval** (Part 3)", "Credit Supervisor",
        "dmadya (Denzel), lkuwaza (Luckmore)"]],
      widths=[5.4, 5.0, 6.6])
doc.add_paragraph().paragraph_format.space_after = Pt(2)
rich([("Wadzanai, Crispen, Denzel and Luckmore are newly created and ", False),
      ("have not signed in yet", True),
      (" \u2014 please sign in early, before the session, so we can sort out any access "
       "problem in advance rather than in the middle of the run.", False)])
rich([("A Credit Officer reviews. A Credit Supervisor confirms. ", False),
      ("They must be different people", True),
      (" \u2014 one scenario has you prove the system refuses it.", False)], after=10)

para("One thing we need from you before we start", bold=True, after=3)
callout([("Which mailbox should receive the “pending review” notification?", True),
         ("Each time an invoice reaches your review queue, the system can email your team "
          "so nobody has to watch the screen. We do not yet know which address that should "
          "be, so it is not switched on.", False),
         ("**Please send it to us in the channel now, before the session** — a shared "
          "team mailbox is usually better than named people, so it survives leave and staff "
          "changes, and tell us any addresses to copy in. We will configure it as part of "
          "setup so you test with the notification live, rather than discovering it missing "
          "and waiting a round to see it work.", False),
         ("If it has not reached us by the time you start, say so in the channel and we "
          "will switch it on within minutes — you do not need to finish the run "
          "without it.", False)])

para("Reporting something", bold=True, after=3)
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
        "One-time setup: enable the corporate as a supplier with a limit and an expiry "
        "date, and enable its debtors, each with a limit. Nothing works before this."],
       ["2", "Supplier",
        "Submits an unpaid invoice against an approved debtor: amount, dates, supporting "
        "documents, and accepts the recourse terms. Sees the facility still available "
        "before submitting."],
       ["3", "Supplier's approver",
        "Authorises the submission \u2014 the same maker-checker as other transfers. The "
        "initiator can never authorise their own."],
       ["4", "Credit Officer",
        "Reviews the invoice and its documents. Can approve (including at a lower amount, "
        "with a reason), put it on hold, or reject it with a reason."],
       ["5", "Credit Supervisor",
        "Confirms the officer's review. This is the bank's final approval, and it must be "
        "a different person."],
       ["6", "The system",
        "Pays out automatically through the facility in Bankers Realm. Nobody pushes the "
        "money by hand."],
       ["7", "Supplier",
        "Is emailed that the funds have landed on the settlement account. The invoice "
        "shows **Disbursed**."]],
      widths=[1.3, 3.5, 12.2])

# ---- C ---------------------------------------------------------------------
heading("C.  The words you will see")
para("Statuses matter here, because an invoice passes through two separate approval chains "
     "\u2014 the customer's, then the bank's. This is the vocabulary:", after=6)
table(["What you see", "What it means", "Who has it"],
      [["**Initiated**", "Submitted, waiting for the customer's own approvers", "The customer"],
       ["**Partially approved**",
        "One of the customer's approvers has authorised it, and it still needs another. "
        "**It is not yet with the bank.**", "The customer"],
       ["**Approved \u2014 pending bank review**",
        "The customer's side is finished. It is now in the credit team's queue",
        "Credit Officer"],
       ["**On hold**",
        "An officer has paused it and asked a question. The customer has been emailed the "
        "reason", "The customer"],
       ["**Pending bank approval**",
        "An officer has reviewed it. Waiting for a supervisor to confirm", "Credit Supervisor"],
       ["**Bank approved**",
        "The bank has approved it. The payout is queued and will run automatically",
        "The system"],
       ["**Disbursed**",
        "The money has landed on the customer's settlement account", "Done"],
       ["**Rejected**",
        "Turned down, with a reason the customer can see. Final \u2014 the customer raises a "
        "fresh invoice if they want to try again", "Final"],
       ["**Cancelled**",
        "The customer withdrew it before it was decided. They can resubmit it pre-filled",
        "Final"],
       ["**Error**",
        "The payout was attempted and could not complete. Tell us \u2014 these need looking at",
        "Needs us"]],
      widths=[4.4, 9.6, 3.0])

# ---- D ---------------------------------------------------------------------
heading("D.  Setup values for Part 1")
rich([("These are the real Bankers Realm details for this environment. ", False),
      ("USD only this round.", True)], after=6)
table(["What you need", "Value"],
      [["Bankers Realm client ID for ABC Holdings (the supplier)", "**002624**"],
       ["Settlement account (where the money lands)", "**010060026240001**  (USD)"],
       ["Debtor to enable", "client **008350** \u2014 account **010060083500001** (USD)"],
       ["Supplier limit, expiry date, debtor limit",
        "**Your call** \u2014 choosing them is part of what you are testing"],
       ["Spare client, if a second supplier or debtor is needed",
        "**021205** \u2014 accounts 010060212050001 / 010060212050003 (both USD)"]],
      widths=[8.0, 9.0])
doc.add_paragraph().paragraph_format.space_after = Pt(2)
para("Two things to keep in mind when you choose the limits:", after=3)
bullet("above the invoices you plan to submit in Part 2 \u2014 except for scenario 2.6, where "
       "you will deliberately breach it.", bold_prefix="Keep the supplier limit comfortably ")
bullet(", so set the expiry well out.",
       bold_prefix="An invoice cannot be due after the supplier limit's expiry date")

# ---- E ---------------------------------------------------------------------
doc.add_page_break()
heading("E.  Part 1 \u2014 set ABC Holdings up (credit team)", space_before=0)
rich([("Sign in to the back office, open ", False), ("Corporates", True), (", find ", False),
      ("ABC Holdings", True), (", and go to its ", False), ("Invoice Discounting", True),
      (" tab. This is where the bank decides who may discount invoices and up to how much.",
       False)], after=6)
table(["#", "Try this", "What you should see", "OK?", "Your comments"],
      [["1.1", "**Look before you set up.** In a second browser, sign in to the customer "
               "portal as tim.ABC and try to open Invoice Discounting.",
        "The customer gets nowhere. A corporate that is not enabled as a supplier has no "
        "access to the feature at all.", "", ""],
       ["1.2", "**Try a limit with no bank client ID.** On the Invoice Discounting tab, "
               "enter a supplier limit but leave Bank Client ID empty, and save.",
        "It refuses. The bank client ID is what ties the limit to the facility in Bankers "
        "Realm, so it is required before a limit can be set.", "", ""],
       ["1.3", "**Try to skip the expiry date.** Enter the bank client ID and a supplier "
               "limit, but no expiry date, and save.",
        "It refuses \u2014 a supplier limit must carry an expiry date.", "", ""],
       ["1.4", "**Enable ABC Holdings as a supplier.** Enter bank client ID 002624, a "
               "supplier limit and an expiry date, and save.",
        "It saves and shows the limit and expiry. The facility is created **at the bank "
        "first** \u2014 if the Bankers Realm side fails, nothing is saved here either.", "", ""],
       ["1.5", "**Change the limit.** Come back and increase (or decrease) the supplier "
               "limit, and save.",
        "It saves, and updates the same facility at the bank rather than creating a second "
        "one.", "", ""],
       ["1.6", "**Enable the debtor.** Find the debtor corporate and enable it as a debtor, "
               "with its own limit.",
        "The debtor becomes selectable when a supplier raises an invoice. Invoices can only "
        "be raised against a debtor on this list.", "", ""],
       ["1.7", "**Look again as the customer.** Back in the customer's browser, refresh "
               "Invoice Discounting.",
        "It is now reachable \u2014 no need to sign out and back in. The customer can see the "
        "facility you just gave them.", "", ""]],
      widths=[1.0, 5.6, 6.4, 1.3, 2.7], answer_cols=(3, 4))

# ---- F ---------------------------------------------------------------------
doc.add_page_break()
heading("F.  Part 2 \u2014 as the supplier (ABC Holdings)", space_before=0)
rich([("Sign in to the customer portal as ", False), ("tim.ABC", True),
      (". One-time authorisation codes are switched off for this round, so authorising is "
       "just a click.", False)])
rich([("Statuses in order: ", False), ("Initiated", True),
      (" (waiting for ABC's own approver) \u2192 ", False),
      ("Approved \u2014 pending bank review", True), (" (with the credit team) \u2192 ", False),
      ("Bank approved", True), (" (payout on its way) \u2192 ", False), ("Disbursed", True),
      (" (money landed).", False)], after=6)
table(["#", "Try this", "What you should see", "OK?", "Your comments"],
      [["2.1", "**Submit an invoice, end to end.** Pick the debtor, the settlement account, "
               "an invoice number and amount, the dates, attach a PDF, tick the recourse "
               "terms, and authorise.",
        "A guided four-step form, with the facility still available shown at the top. You "
        "reach a success message, the invoice shows as awaiting authorisation, and the "
        "approver is emailed.", "", ""],
       ["2.2", "**Check the facility figure moved.** Look at the available facility on the "
               "form again.",
        "It has come down by the amount you just submitted \u2014 the facility reflects "
        "invoices in flight, not just those already paid out.", "", ""],
       ["2.3", "**Try to submit without a document.** Leave the supporting document off and "
               "try to continue.",
        "The form stops you \u2014 at least one supporting document is required. You may "
        "attach up to five.", "", ""],
       ["2.4", "**Try to skip the recourse terms.** Leave the recourse terms box unticked "
               "and try to submit.",
        "It refuses. You must accept the terms, and every approver confirms the same terms "
        "again when they authorise.", "", ""],
       ["2.5", "**Submit the same invoice twice.** Try another invoice with the same invoice "
               "number against the same debtor while the first is still in flight.",
        "The second is refused. (An invoice number can be reused once the first one is "
        "finished with \u2014 rejected or cancelled.)", "", ""],
       ["2.6", "**Try an amount above the facility.** Submit an invoice for more than the "
               "supplier limit you set in Part 1.",
        "It refuses, and tells you the outstanding invoices plus this amount exceed the "
        "approved limit.", "", ""],
       ["2.7", "**Try a due date too close.** Submit with a due date only a day or two away.",
        "It refuses \u2014 there is a minimum number of days between today and the due date. "
        "Note the number it quotes; section I asks whether it is the right one.", "", ""],
       ["2.8", "**Try an issue date in the future.** Set the invoice's issue date to "
               "tomorrow.",
        "It refuses \u2014 an invoice cannot be issued in the future.", "", ""],
       ["2.9", "**Approve it as the second person.** In the other browser, sign in as "
               "pBanda.ABC, open the invoice and approve it.",
        "You confirm the recourse terms again. The invoice then shows **Approved \u2014 "
        "pending bank review**; it is now with the credit team.", "", ""],
       ["2.10", "**Try to approve your own submission.** As tim.ABC, the person who "
                "submitted, try to approve it.",
        "You cannot. The initiator is never allowed to be the approver.", "", ""],
       ["2.11", "**Cancel one, then resubmit it.** Submit another invoice, cancel it while "
                "it is still awaiting authorisation, then choose to resubmit.",
        "It moves to **Cancelled**, and the resubmit form opens pre-filled \u2014 only the "
        "settlement account and the documents need choosing again.", "", ""]],
      widths=[1.0, 5.6, 6.4, 1.3, 2.7], answer_cols=(3, 4))

# ---- G ---------------------------------------------------------------------
doc.add_page_break()
heading("G.  Part 3 \u2014 as the credit team", space_before=0)
rich([("Back in the back office, open ", False), ("Invoice Discounting \u2192 Invoices", True),
      (". Invoices the customer's approvers have authorised land in this queue, and the "
       "counts at the top show what is waiting.", False)])
rich([("Two of you are needed for this part", True),
      (" \u2014 one to review, a different one to confirm.", False)], after=6)

callout([("The \u201cpending review\u201d email depends on the mailbox we asked for in A4.",
          True),
         ("If you have given it to us, you should receive an email as each invoice lands in "
          "the queue \u2014 please check it arrived and reads well, and note it in 3.1. If we "
          "do not have the address yet, nothing is being sent: **that is not a fault, "
          "please do not report it as one** \u2014 post the address in the channel and we "
          "will switch it on while you carry on.", False)])

table(["#", "Try this", "What you should see", "OK?", "Your comments"],
      [["3.1", "**Find the invoice.** Open the Invoices queue after Part 2, and check your "
               "team mailbox.",
        "It is there with the supplier, debtor, amount and status, and the counts at the "
        "top reflect it. If we have your mailbox (A4), a “pending review” email "
        "has arrived for it — check it reads well and carries what you need.", "", ""],
       ["3.2", "**Open it and check the detail.** As a Credit Officer (wmaumbe or "
               "cnyamadzawo), open the invoice.",
        "Everything the customer submitted is there, including the supporting documents, "
        "which you can open, and the exact recourse wording they accepted.", "", ""],
       ["3.3", "**Review it, approving a lower amount \u2014 first with no reason.** Change "
               "the amount down and submit without a reason.",
        "It stops you. Lowering what the bank will fund needs a reason on the record.",
        "", ""],
       ["3.4", "**Now review it properly.** Same again, with a reason.",
        "It moves to **Pending bank approval**, showing both figures, marked as adjusted, "
        "with your name as the reviewer.", "", ""],
       ["3.5", "**Try to confirm your own review.** As the same officer, try to give the "
               "bank's final approval.",
        "You cannot \u2014 the confirmation must come from a different person.", "", ""],
       ["3.6", "**Confirm it as the supervisor.** Sign in as dmadya or lkuwaza and confirm.",
        "It becomes **Bank approved**, and the record shows who reviewed and who confirmed.",
        "", ""],
       ["3.7", "**Put one on hold, then release it.** On another invoice, use Hold with a "
               "reason, then Release.",
        "On hold, the customer is emailed your reason. Released, it returns to the review "
        "queue.", "", ""],
       ["3.8", "**Check the customer's side of a hold.** In the customer browser, look at "
               "that invoice.",
        "The customer can see it is on hold and why.", "", ""],
       ["3.9", "**Reject one, with a reason.** Reject an invoice with a written reason.",
        "The customer sees **Rejected** and your reason, on the portal and by email.",
        "", ""],
       ["3.10", "**Watch the money go out.** After an invoice is **Bank approved**, wait. "
                "The payout runs on a timer \u2014 roughly **every five minutes, between "
                "08:00 and 17:00, Monday to Friday**.",
        "The payout runs by itself through the Bankers Realm facility. The invoice moves to "
        "**Disbursed** and the customer is emailed that the funds have landed. If it has "
        "not moved within about fifteen minutes inside those hours, tell us \u2014 do not "
        "wait it out.", "", ""],
       ["3.11", "**Check the audit trail.** Open the client's Audit Trail tab.",
        "Every step is recorded \u2014 who submitted, who authorised, who reviewed, who "
        "confirmed, and the payout \u2014 each with a name and a time.", "", ""]],
      widths=[1.0, 5.6, 6.4, 1.3, 2.7], answer_cols=(3, 4))

# ---- H ---------------------------------------------------------------------
doc.add_page_break()
heading("H.  Questions we have already been asked", space_before=0)
para("Answered here so you do not have to ask them. If an answer is not what you expect "
     "operationally, that itself is feedback \u2014 please say so in section I or J.",
     after=6)

qa = [
    ("Is this real money?",
     "It is a real Bankers Realm facility on a test environment, using test client IDs "
     "supplied by the Bankers Realm team. Treat the amounts as real for the purposes of "
     "the test."),
    ("How long between the bank approving and the money landing?",
     "The payout runs on a timer, roughly every five minutes during business hours "
     "(08:00\u201317:00, Monday to Friday). An invoice confirmed at 16:58 on a Friday will "
     "not pay out until Monday morning. If that window is wrong for how the desk works, "
     "tell us in section I."),
    ("What if the payout fails?",
     "The system retries automatically for a few attempts, picking up from whichever stage "
     "failed rather than starting again. If it still cannot complete, the invoice moves to "
     "Error and stops. Every attempt is recorded. An invoice in Error needs us."),
    ("What does the customer get told, and when?",
     "The customer's approvers are emailed when an invoice needs authorising. The customer "
     "is emailed when the bank approves, rejects, holds or releases it, and again when the "
     "funds land. The rejection and hold emails carry your reason."),
    ("Can a customer fix a rejected invoice and resend it?",
     "No. A rejection is final and the customer raises a fresh invoice, which goes through "
     "their approvers again. If you only need something corrected or explained, use Hold "
     "rather than Reject \u2014 that keeps the invoice alive and tells the customer why."),
    ("Who chases the debtor on the due date?",
     "You do, outside this system. The portal does not yet track repayment, collection or "
     "recourse \u2014 that is a later phase."),
    ("How do we tell a portal invoice from one raised another way?",
     "Every invoice gets a system reference on submission, shown to both the customer and "
     "you. If you need a different or more distinctive format, say so in section I."),
]
for q, a in qa:
    para(q, bold=True, after=2)
    para(a, after=8)

# ---- I ---------------------------------------------------------------------
heading("I.  Decisions we need from you")
para("These are configured values. They are running on provisional settings today, and we "
     "need your real ones before go-live. Please fill in what you can.", after=6)
table(["#", "What we need", "Currently", "Your answer"],
      [["I1", "**The recourse terms wording**, exactly as the customer and every approver "
              "should see it. This is the wording the system records as binding.",
        "A provisional wording is in place \u2014 read it on the submission form and tell us "
        "what it should say.", ""],
       ["I2", "**Minimum tenor** \u2014 how many days out, at the least, may an invoice be "
              "due? Nothing is configured, so the system is falling back to its built-in "
              "**7 days**. Confirm 7, or give us the number.",
        "**7 days** (built-in fallback \u2014 nothing configured)", ""],
       ["I3", "**Maximum invoice age** \u2014 how old may an invoice be, counting from its "
              "issue date, and still be discountable? Currently **30 days**. Note it is "
              "enforced when the invoice is submitted, not while the form is being filled "
              "in, so a customer with an older invoice reaches the last step before being "
              "told. Tell us if that should be caught earlier.",
        "**30 days**", ""],
       ["I4", "**Maximum single invoice amount** \u2014 the ceiling per invoice, on top of the "
              "facility limit. It is currently **USD 1,000**, which is almost certainly a "
              "test value rather than a policy: an invoice above it is refused no matter how "
              "much facility is free. Tell us the real figure, or that there should be no "
              "per-invoice ceiling at all.", "**USD 1,000**", ""],
       ["I5", "**Discount rate and fee rate.** The submission form shows the customer an "
              "indicative cost before they commit \u2014 currently a **12.0% p.a.** discount "
              "(pro-rated over the tenor) and a **2.5%** processing fee. On a USD 5,000 "
              "invoice over 60 days that reads as USD 98.63 discount + USD 125.00 fee, so "
              "the customer is shown \u201cyou\u2019ll receive USD 4,776.37\u201d. Confirm both rates, and "
              "tell us whether these are indicative only or the figures the bank will "
              "actually charge.", "12.0% p.a. discount / 2.5% fee", ""],
       ["I6", "**The mailbox for \u201cpending review\u201d notifications** \u2014 asked for "
              "in A4 and configured during setup. Confirm here that the address we used is "
              "the right one for **production**, and whether it should differ from the test "
              "one.",
        "Whatever you sent us in A4", ""],
       ["I7", "**When should the money actually go out?** Today the payout runs "
              "automatically every five minutes between 08:00 and 17:00, Monday to Friday, "
              "so an invoice confirmed at 16:58 on a Friday pays out on Monday morning. "
              "Please confirm, or tell us what it should be: (a) are those the right hours "
              "and days? (b) should there be a **daily cut-off** after which a confirmed "
              "invoice waits for the next working day? (c) should a payout ever run at a "
              "weekend or on a public holiday? (d) is \u201cwithin five minutes\u201d the right "
              "expectation to set with the customer, or should we promise something else?",
        "Every 5 min, 08:00\u201317:00, Mon\u2013Fri", ""],
       ["I8", "**What should the customer be told while they wait?** Between the bank "
              "approving and the money landing, the customer sees **Bank approved** and gets "
              "no further message until the funds arrive. Is that enough, or should we tell "
              "them a payout is on its way and by when? And if a payout fails and needs us, "
              "who should be told \u2014 the customer, your team, or both?",
        "Nothing sent between approval and arrival", ""],
       ["I9", "**Who should hold which role** in production \u2014 who reviews, who confirms, "
              "and who may set limits.", "", ""]],
      widths=[1.0, 8.0, 4.2, 3.8], answer_cols=(3,))

# ---- J ---------------------------------------------------------------------
doc.add_page_break()
heading("J.  Anything else you noticed", space_before=0)
para("Anything that does not fit a scenario above \u2014 wording, layout, something missing, "
     "something that should work differently, something a customer or your team would trip "
     "over. Please be blunt; this is the most useful section in the document.", after=6)
answer_box(height_lines=12)

# ---- K ---------------------------------------------------------------------
heading("K.  Sign-off")
rich([("When you have been through the scenarios, send this document back with the ", False),
      ("OK?", True), (" and ", False), ("comments", True),
      (" columns filled in, and tell us plainly: ", False),
      ("\u201cwe are happy to go live\u201d", True), (", or not yet and why.", False)])
para("Your returned copy of this document is the sign-off record for this round. Whatever "
     "comes out of it becomes Round 2, the same way we ran telegraphic transfers.", after=8)
table(["", ""],
      [["Name", ""], ["Role", ""], ["Date", ""], ["Happy to go live?", ""]],
      widths=[5.0, 12.0], answer_cols=(1,))

out = (r"C:\Users\Perrence Muzavazi\Documents\Work\InnBucks\projects\api-gateway"
       r"\online-banking\docs\uat\invoice-discounting-uat-pack.docx")
doc.save(out)
print("saved:", out)
