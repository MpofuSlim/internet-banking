---
name: ui-critique
description: Structured multi-pass UI/UX critique for online-banking screens — five focused passes in a fixed order (accessibility, visual hierarchy, content, interaction states, paved-path/mobile conformance), each producing a ranked defect list that is fixed before the next pass runs. Use when reviewing or polishing any built UI, before UI sign-off, when a screen "works but feels off", or when asked for a design review of a page.
---

# UI critique — online-banking

One giant "review this design and tell me what's wrong" pass produces shallow, mixed-severity noise.
Run **focused passes in a fixed order** instead, and **fix each pass's defects before starting the
next** — later passes assume the earlier foundations hold (hierarchy changes must not break
contrast; copy changes must not break hierarchy; state additions must not break either).

## Ground rules

- **Load `frontend-design` FIRST, every time** — it is the attention-to-detail vocabulary every
  pass reads through (hierarchy, spacing, typography, states). Same house-style caveat as below:
  ignore its bold-new-aesthetic direction; keep its rigour.
- **Critique last, not first.** Never polish a screen that is not functionally complete — critique
  effort spent on a flow that still changes is wasted. Calibrate depth to the ship date: a screen
  going out today gets blockers only; a sign-off review gets all five passes.
- **Critique the RUNNING page, not the template.** Drive it with the Playwright browser tools per
  the `manual-qa` skill (local stack, `http://localhost:7095`, QA credentials, dev-log OTP).
  Screenshot at **375px, 414px, landscape, and desktop** — every pass looks at all four.
- **House style wins.** This is a quality lens, NEVER a licence for a new aesthetic. Fixes stay
  inside the existing design system (fonts, colours, `btn-soft-*` family, component idioms) and
  are modeled from the closest canonical page.
- **Fix the system, not the instance.** A defect that repeats across pages (spacing, toast
  position, card reflow) belongs in the shared layer (`custom.css`, helper.js), never patched
  per page.
- **Output of each pass is a defect list**, not prose: element → defect → why it matters →
  proposed fix, ranked **blocker / should-fix / polish**. Fix, re-screenshot, verify the fix
  didn't regress an earlier pass, then move on.
- **Least-privileged eyes.** Review with the role that will actually use the screen (see
  `qa-blind-spots` feedback) — an admin sees buttons a clerk never will.

## Pass 1 — Accessibility (the foundation)

*Frame: review this interface for accessibility only — contrast, touch targets, focus order,
semantic hierarchy, and reliance on colour. Ignore aesthetics.*

- Text contrast ≥ **4.5:1** (≥ 3:1 for large text and UI component boundaries) — WCAG 2.2 AA.
  Muted/secondary text and placeholder text are the usual offenders.
- Touch targets **~44px** on touch; adjacent targets not so close that a thumb hits both.
- Visible focus state on every interactive element; focus order follows visual order; modals trap
  focus and return it on close.
- Semantic hierarchy: one `h1` per view, headings nest without skipping; inputs have bound
  `<label>`s; icon-only buttons carry `aria-label`/`title`; data tables have real headers.
- **Never colour alone** for meaning — status badges, validation, and charts also carry text/shape.
- Field errors are associated with their field (not only a toast) and readable by a screen reader.

## Pass 2 — Visual hierarchy (function over looks)

*Frame: ignore whether the UI looks attractive. Evaluate whether the visual hierarchy correctly
reflects the importance of information and actions.*

- **5-second test** on the screenshot: what reads first, second, third? Does that order match what
  the user came to do (amount and status before metadata; the decision before the audit detail)?
- Exactly **one primary action** per view, visually dominant; secondary/destructive actions
  subordinate (`btn-soft-*` weights, not size anarchy).
- Size/weight/colour rank matches business rank — no decorative element outweighing the payload.
- Grouping by proximity: related fields share a card/section; unrelated content doesn't visually
  merge. Consistent alignment grid; no orphaned or floating controls.
- **Spacing is consistent, not just present** — gaps come from the existing spacing rhythm (no
  one-off 13px values); equivalent elements get equivalent padding across the page and its
  sibling pages. Icons align with adjacent text **optically**, not just geometrically.
- De-emphasise chrome: labels, timestamps, and IDs quieter than the values they describe.

## Pass 3 — Content & copy

*Frame: review the interface copy only. Identify labels that are ambiguous, overly technical,
unnecessarily long, or that don't clearly state the consequence of an action.*

- Buttons name their **consequence** — "Approve payment", not "Submit" / "OK".
- No raw enum values (`replaceAll('_', ' ')`), no internal jargon or raw response codes leaking to
  the user; back-office screens may be denser but still humanised.
- Dates `DD MMM YYYY HH:mm`; amounts carry currency and consistent formatting.
- Error copy says what happened AND what to do next; empty states say why empty and offer the next
  action — never a bare blank table.
- **A bank never overpromises what a figure means** — label estimates/indicative values as such
  (see the invoice-discounting indicative-pricing rule); never label a gross as a net.
- **Consistency across the screen and its siblings**: the same thing carries the same name
  everywhere (not "Recipient" here, "Beneficiary" there); capitalisation style and label
  punctuation are uniform (match the sibling pages, don't invent a convention).
- Labels in list tables read cleanly as mobile card-line labels (no abbreviations like "Src Acc").

## Pass 4 — Interaction & states

*Frame: evaluate only interactions and user states. Look for missing hover/pressed, focus, loading,
empty, error, success, and disabled states.*

- Every AJAX action: buttons disabled during flight (`disableFormSubmit` on submit AND cancel),
  re-enabled on completion; no double-submit path.
- Success: `displayToaster` BEFORE `reloadPage()`/redirect. Error: `getSafeErrorMessage(xhr, …)` +
  toast — never raw `xhr.responseText`, never a silent failure.
- Loading, empty, error, and success states all exist and were **seen in the browser**, not
  assumed; a disabled control communicates why (tooltip/helper text) or is hidden by the gate.
- Destructive/irreversible actions confirm first; validation appears at the field, at blur or
  submit, not only as a page-level banner.
- Hover/pressed feedback on desktop; pressed feedback on touch.
- **Extreme content survives**: a very long beneficiary name, narration, or reference wraps or
  truncates with a full-value affordance (title/tooltip) — it never breaks the card layout or
  forces horizontal scroll. Missing/null data renders as a deliberate placeholder, not
  `undefined`/blank.
- Any animation/transition respects `prefers-reduced-motion` and animates only
  transform/opacity (no layout-thrashing jank); no content jumps after load.

## Pass 5 — Paved path & mobile conformance

Run the project CLAUDE.md **"Adding Any Feature with UI" checklist verbatim** — it is the release
gate. Highlights this critique must re-verify even if earlier passes touched the code:

- Visibility via `toggleElementVisibility()` helpers only; user data through `escapeHtml()` before
  any `.html()`; local assets via Thymeleaf `@{}`.
- Zero horizontal scroll at 375px and landscape; list tables use `initServerSideDataTable` card
  reflow, never a sideways-scroll wrapper; OTP entry uses the shared `otp-input` fragment.
- New JS/HTML modeled from the closest canonical page (`transactions.js` /
  `transaction-details.js` families), not written from scratch.
- **The critique's own fixes left no debris**: no `console.log`s, commented-out code, or dead CSS
  introduced by the passes; browser console clean (zero errors/warnings) on the final
  walkthrough.

## Sources

Method adapted from Nick Babich, *"Claude Design Critique: A Better Way to Improve AI-Generated
UI"* (UX Planet, Aug 2026) — sequenced specialist passes with fixes between passes. Triage,
spacing-consistency, copy-consistency, extreme-content, reduced-motion, and fix-the-system checks
adapted from the *polish* skill (mohammedamineelgalai/impeccable, MCP Market) — its
aesthetic-direction advice (tinted neutrals, design-token enforcement) deliberately NOT adopted:
house style wins. Checks grounded in WCAG 2.2 AA, Nielsen Norman Group usability heuristics and
visual-hierarchy guidance, and this project's paved-path frontend conventions.
