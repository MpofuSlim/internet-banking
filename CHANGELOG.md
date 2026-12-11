# Changelog

All notable changes to the Online Banking project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).




## [Unreleased]

### Added
- A separate customer frontend can now use online banking too, the same way the admin frontend does
  - Every customer screen's data can now be read as JSON from the screen's own address, under the same sign-in and the same rules as the screen. Every action already had its own address
  - As for staff screens, records straight from the database are left out and named, and are read through their own addresses instead
  - Nothing about how a customer signs in, pays or approves changes
- Clients are now emailed when a change to their online banking profile is approved and applied
  - A new client, or a new corporate user, still gets their Welcome email with the link to set a password; that is their notice
  - For every other change the client is told what changed: their details, their profile being deactivated or reactivated, an account linked or removed (named by its last four digits only), approval tiers, a user added or removed, a user's details, permissions or access, access to another profile, or the profile being closed
  - A changed email address is told at the old address as well as the new one, so a client learns if their profile was pointed somewhere else
  - A company onboarded from a file is told it has been registered and which accounts were linked
  - The email goes out only once the change has been saved. A change that is rejected, or approved but not applied, tells the client nothing
  - The same happens with the second-person check switched off
- Back office can now onboard many clients at once from a CSV or Excel (.xlsx) file, for individuals and for corporates
  - Download the template, fill in one client per row with their account numbers, and upload it. Every row is checked first, by the same rules as onboarding one client, and each account is looked up at the bank
  - An account is only accepted from a file if the bank's holder matches the client (for a person, the same mobile number or the same name; for a company, the same company name) and it is not linked to any client yet. Anything else is refused with the bank's holder name, and can still be linked by hand on the client's Accounts screen
  - If any row has a problem, nothing is submitted, and the answer lists every problem on every row, so the file can be fixed in one go
  - A file that passes becomes one request in Client approvals. A second officer sees each client and each account holder's name as the bank gave it, and approves the whole file with one code
  - Each client is then onboarded with their accounts, and the first account is the default. The request shows what happened to every row. In the rare case a row cannot be applied, the others still are, and the request names that row
  - At most 200 rows and 300 accounts per file. Corporate users are still added on the company's Users screen
- A separate admin frontend can now use everything the back office does, without any change to how it works
  - Its server signs in exactly as the back office does (password, then the one-time code), and can now ask where the sign-in stands: whether a code is due, and once it is passed, who is signed in and what they may do
  - Every back-office screen's data can now be read as JSON from the screen's own address, so the new frontend shows exactly what the back office shows, under the same permissions. Every action already had its own address
  - Nothing a screen keeps hidden is sent: records straight from the database are left out and named, and are read through their own addresses instead
- Back office can now run as its own site, for staff only
  - A new setting, service-config.staff-only, turns a copy of online banking into the admin portal: staff sign in as usual, and customers cannot
  - A customer who signs in there with the right password is told the same as for a wrong password. The attempt is recorded in the audit trail, and it does not count towards locking their account
  - None of the customer screens open there, for anyone
  - Off by default, so nothing changes until a deployment turns it on. It should only be turned on for a copy that is reachable from the bank's own network
- Back office: finance can now register the bank's own ZIMRA tax accounts and pay the bank's domestic tax, without a separate corporate login
  - **Payments → ZIMRA Tax Accounts**: enter the bank's TIN, then add each account that will pay the bank's tax by its account number. The account's name, currency, type and branch are looked up and shown before it joins the list, and again before you confirm
  - A general-ledger account can be registered too, with the branch it should post in. Leave the branch off and its payments post in head office
  - You confirm the registration yourself, with your one-time code when two-step verification is on. Nothing changes until ZIMRA accepts it, and each save replaces the whole list of accounts
  - **Payments → ZIMRA Domestic Tax**: choose one of the registered accounts and enter the amount. The TIN is the bank's registered one and cannot be changed
  - Every payment needs a second person to approve it before it is sent to ZIMRA. The person who captured a payment cannot approve it
  - Payments still waiting for approval, or for ZIMRA's answer, are listed above the form so the same payment is not captured twice
  - If an account is removed from the registration while a payment from it is waiting, that payment is refused when it is approved and no money moves. Capture it again from a registered account
  - Two new permissions control this and no existing role has them: one to register and capture, one to approve. An administrator grants them to named finance staff under Admin → Roles, and should never give both to the same person
  - The screens carry the same names and steps as the ones corporate customers use, under a new **Payments** menu in back office
  - The bank's tax payments are listed on the back-office **Transactions** page, now titled Transaction History, alongside back-office transfers. Each person sees only what they are allowed to: finance staff see the tax payments, tellers see the transfers, and someone with both sees both
  - Every registration, payment, approval and refused attempt is recorded in the audit trail
- Audit trail: what becomes of the money a failed payment had already taken is now recorded against the payment
  - Some payments take money before they fail: a transfer between a bank account and a wallet whose second step fails, and an entry of a batch that was debited in one go. Until now, whether that money was on its way back, had come back, or had to be refunded by hand was written only to the system log
  - Four new records can now follow a failed payment under Admin → Audit Trail: **TRANSACTION REFUND QUEUED** (the system will return the money itself), **TRANSACTION REFUND COMPLETED** (it has been returned, with the bank's or the wallet platform's reference), **TRANSACTION REFUND FAILED** (the refund ended and the system did not see the money go back) and **TRANSACTION REFUND NOT AUTOMATIC** (nothing returns it without a person)
  - The last two carry a reason that says what to check before refunding by hand. A record says the customer is owed a refund only where the second step is known not to have happened: the other side answered with a code listed as meaning so, back office established it, or the second step was never sent. Otherwise it names the records to check first, because a refund made on top of a payment that did arrive pays the customer twice
  - If a refund cannot be written down at the moment it is decided, TRANSACTION REFUND QUEUED appears with the result FAILURE, and its reason says whether the system will try again by itself and when the refund is owed by hand
  - Search the audit trail for the payment's id to read its story in order: started, approved, failed, and what became of its money
  - These records are the system's own decisions and say so. They show a user only when that person's action led to them, such as an officer settling a payment on the Unconfirmed Payments screen; otherwise they show the client and no user
  - Batches are covered whether batch refunds are switched on or off: an entry of a batch debited in one go from a bank account that the bank or the wallet platform refuses, or that is turned away before it is sent, now gets one of these records. Before, with batch refunds off, nothing anywhere said that such an entry's money was still with the bank
  - Not recorded: a batch entry that ended in an error with no answer at all, and entries of RTGS and ZIPIT batches. Those are in the batch's Failed Payments file, as before
- Back office: a new **Unconfirmed Payments** screen to settle wallet transfers and bill payments whose outcome was never confirmed
  - It lists every transfer between a bank account and a wallet, and every bill payment (ZIMRA, airtime) that is still waiting for an answer, across all clients, oldest first, with the client, reference, amount and what is still unknown: whether the wallet was credited, whether the wallet was debited, whether the bank account was credited, or whether the provider received the bill payment
  - For each one, back office checks the wallet platform (for a bank credit, the bank's own records; for a bill payment, the provider), chooses what happened, gives a reason and confirms they checked. The screen says beforehand what each choice will do — for example, that the bank debit will be refunded, or that the customer is owed a refund to be made by hand
  - A payment cannot be settled without that confirmation, and if someone else settles it first the screen says so instead of settling it twice
  - A payment that online banking is still checking automatically shows "Checking automatically" and cannot be settled by hand until those checks stop — a "not received" today can still turn into a payment that went through
  - If a payment changes while it is open (for example, the wallet debit is confirmed and the bank credit becomes the question), settling is refused and back office is asked to reload and check it again
  - When back office confirms a wallet debit and the bank then declines the credit, the screen warns that the payment failed, instead of saying it was settled. It says the customer is owed a refund by hand only when the bank's answer shows the account was not credited. After any other answer it says to check the bank's records first, and to refund only if the account was not credited
  - Every settlement, and every refused attempt, is recorded in the audit trail with who decided and why. The reason stays internal; the customer never sees it
  - A wallet transfer keeps its batch open until it is settled, and the back-office dashboard shows a red alert with the number of payments waiting
  - Only the Operations Supervisor role can see and use the screen. Existing environments: run docs/db/wallet-outcome-process-role-grant.sql once after the upgrade has started, or the screen stays hidden from that role

### Changed
- Online banking now uses the same version of the bank's shared core library as IT's own online banking (1.5.3), in place of a copy built only for this project
  - Back office: the search on the STP Messages screen now asks the RTGS messaging service at its search address, with the amount range named the way that version names it
  - Nothing else changes for staff or customers
- ZIMRA: you are now told, on the ZIMRA Tax Accounts page, after registering and under the TIN on the ZIMRA Domestic Tax payment form, that you must first select InnBucks as your tax bank on the ZIMRA portal (website) before a tax payment through InnBucks can be made
- Approving a tax or bill payment now confirms "Your payment was successful", where it used to say "Your transfer was successful"
- Back office can no longer capture airtime or ZIMRA customs duty payments in the bank's own name. No screen offered this, but a direct request was accepted; it is now refused and recorded. The bank's domestic tax is paid from the new Payments → ZIMRA Domestic Tax screen
- A ZIMRA registration that ZIMRA accepted but online banking could not finish recording is now shown as "could not confirm", not as declined, so nobody assumes the old registration still applies
- A transfer to or from a wallet is now shown as still being processed, not as failed, when the wallet platform cannot yet confirm what happened
  - Before, such a transfer was reported as failed even though the money might already have moved — inviting the client to send it again and pay twice
  - The client sees it as being processed until back office settles it on the new Unconfirmed Payments screen
  - An approver who approves such a transfer is told it is being processed and not to send it again, instead of "Request failed"
  - A transfer from a wallet to a bank account whose bank credit got no answer, after the wallet was already debited, is now also held as being processed instead of failed. Back office checks the bank's records and settles it; it is never sent again
  - Requires the wallet platform release that answers "still being processed" with its own new code and no longer uses that code for a setup problem. Deploy that release first
  - A payment receipt settled by back office now names the client, and no longer copies the back-office officer
  - The daily transactions report for reconciliation now also lists transfers still waiting for an outcome on the day they were sent, and lists them again with their final result on the day they are settled
- A bill payment (ZIMRA, airtime) that the provider has not yet confirmed is now shown as being processed, not as failed
  - Before, it showed "Request failed" even though the customer's account may already have been debited — and customers paid again and were charged twice
  - This also covers an airtime or bill payment that the payment service answered with "system error": that answer means it does not know what happened, so the payment is no longer shown as failed
  - You are now told the payment is still being processed, that there is no need to pay again, and that its status will be updated once it is complete. The transaction page says the same, as its Response Description, until then
  - Online banking now checks with the provider every few minutes and records the result on the transaction by itself: paid (with the provider's receipt, and the usual confirmation email), or failed
  - It keeps checking for about a day and a half, because ZIMRA confirms some payments only just after midnight. One it still cannot confirm goes to back office on the Unconfirmed Payments screen
  - The bill payment is never sent a second time; online banking only asks what became of it
  - Requires the bill payment service release that answers "not found" and "not yet confirmed" with its new codes, and reports success only for a payment the provider accepted. Deploy that release first: an older one reports success for some payments the provider refused, and online banking cannot tell
  - If the page loses its connection while you approve a payment, it now asks you to check your transactions before paying again, instead of telling you to try again
- A ZIPIT transfer that the switch says it never received is now recognised by the switch's new "not found" answer
  - It is shown as failed, as before. Transfers recorded as failed this way earlier still show as failed
  - Deploy the ZIPIT switch service's matching release first or at the same time: until it is live, a transfer the switch never received keeps being checked for about two days and then goes to back office, instead of failing
- Online banking now waits up to 90 seconds, instead of 60, for an answer from the wallet platform and from core banking
  - Both can take longer than a minute on a busy day; giving up first left the payment with no answer at all
  - A transfer between a bank account and a wallet can now take up to three minutes. The server's shutdown grace period should be longer than that, or a restart during a deployment can interrupt one halfway
- A transfer from a wallet to a bank account whose bank credit does not happen can now have the wallet debit returned automatically
  - Before, such a transfer was marked failed and the wallet stayed debited until back office refunded the customer by hand. When the bank refused the credit outright, nothing told back office that a refund was owed
  - The wallet debit is now returned when the bank refuses the credit with an answer it is known to give only when it has not credited the account, or when back office confirms on the Unconfirmed Payments screen that the bank account was not credited
  - The transfer is still shown as failed. The refund is a separate movement that normally follows within two minutes
  - A refusal that is not on the list of trusted answers is not refunded automatically, because the bank may still have credited the account. Back office checks the bank's records and refunds by hand only if the account was not credited; the system log and the audit trail say so at the moment the bank refuses
  - A transfer paid from a batch's single debit is never refunded automatically
  - On the Unconfirmed Payments screen, the choice "The bank account was not credited" now says whether the wallet debit will be refunded automatically or must be refunded by hand, before you confirm
  - Ships switched off, so nothing changes until it is turned on. Requires a wallet platform release that accepts a reversal of a wallet debit. Existing environments: once that release is live, set service-config.wallet-debit-reversal-enabled and list the bank's "not credited" answers under service-config.reverse-wallet-debit-response-codes
- A transfer the bank was sent but never answered is now shown as still being processed, not as failed
  - Before, an internal, own-account or RTGS transfer whose reply was lost was reported as failed even though the bank might already have carried it out — inviting the client to send it again and pay twice, a failed-payments file to be uploaded again, or a standing order to retry a payment that had gone through
  - The same now applies to the first step of a transfer from a bank account to a wallet. When the bank does not answer the debit, the transfer is held and the wallet is not credited until the debit is confirmed. Before, it was reported as failed, and if the bank had debited the account nothing gave the money back
  - The client sees the transfer as being processed and is told there is no need to send it again. It is never sent a second time
  - Back office settles it on the Unconfirmed Payments screen, which now lists these transfers too, after checking the bank's own records (the wallet platform, for a transfer paid from a wallet)
  - "The bank carried out the transfer" marks it successful and sends the usual confirmation; for an RTGS the receiving bank is then notified as for any RTGS payment. "The bank did not carry out the transfer" marks it failed. Nothing moved, so nothing is refunded
  - For a transfer from a bank account to a wallet, "The bank account was debited" sends the wallet credit at once, and only once. If the wallet platform then refuses the credit, the transfer is marked failed and the screen says whether the bank debit will be refunded automatically. If it will not, the screen says to check the wallet platform's records and to refund by hand only if the wallet was not credited. "The bank account was not debited" marks the transfer failed
  - A transfer in a batch that is held this way keeps its batch open until it is settled, and is left out of the Failed Payments file
  - Only a request that may have reached the bank is held. One that could not be sent at all — the bank's service was not running, or no connection to it could be opened — is still reported as failed straight away
  - A transfer in a batch paid from the batch's single debit was already paid for when the batch was debited. If back office settles such a line as not carried out, the screen now says the customer is owed a refund of that line, to be made by hand, and the settlement is recorded that way
  - A standing order does not retry a payment that was held, because a retry could pay twice. If back office later settles that payment as not paid, nothing pays it again: the screen says so before you confirm, and the record names the standing order, so that the customer can be told
  - Online banking does not ask the bank what became of such a transfer; a person has to look. Expect one entry on the Unconfirmed Payments screen for each transfer the bank does not answer, which can be many while the bank is timing out
  - On by default. Setting service-config.unanswered-transfer-hold-enabled to false restores the old behaviour for new transfers; transfers already held stay on the screen until they are settled
- A batch payment that fails after the batch was debited can now have its money returned to the paying account automatically
  - A batch debited in one go pays for every entry up front. Before, an entry that then failed — the bank refused to pay it, the account was no longer there, the wallet declined the credit — left its money with the bank until back office moved it back by hand, and nothing told back office that it was owed
  - That entry's money is now returned to the account the batch was debited from, normally within two minutes, or once a batch that is being paid out at that moment has finished. The entry is still shown as failed, and is still listed in the Failed Payments file so that it can be corrected and uploaded again
  - Only that entry's amount is returned. The batch's debit is never reversed, so the entries that were paid are not affected
  - Returned automatically: an internal transfer the bank refuses with an answer known to mean it was not paid; an entry turned away because its beneficiary account could not be found, in a batch whose entries are only checked when they are paid; a transfer to a wallet that the wallet platform declines; and an entry that back office settles as not paid on the Unconfirmed Payments screen, which now says beforehand whether the refund is automatic or must be made by hand
  - Not returned automatically: entries of RTGS and ZIPIT batches, and an entry that failed in a way that does not show whether it was paid. Those stay with back office, as before
  - When the bank refuses an entry with an answer that does not show whether it was paid, the system log and the audit trail now name the entry and say that the bank's records must be checked before any refund is made by hand. Before, nothing said so
  - A refund is sent to the bank once only. If the bank refuses it or does not confirm it, it is not sent again: the system log records it, and back office checks the bank's records and refunds by hand
  - An entry is refunded once at most. If two refunds are ever found on record for the same entry, neither is sent and the entry is left to back office
  - If the bank stops answering, the refunds still waiting are held back until it answers again, rather than each being sent and left unconfirmed
  - Ships switched off, so nothing changes until it is turned on. Requires a bank service that accepts a payment from the batch pool back to the account that paid for the batch. Existing environments: once that is in place, set service-config.bulk-entry-refund-enabled and list the bank's "not paid" answers in service-config.bulk-entry-refund-response-codes. Entries that failed before it was turned on are not picked up afterwards; they stay with back office
- Unconfirmed Payments: "it did not go through" can no longer be answered in the first few minutes after a payment was last sent
  - Straight after a payment is sent, finding nothing at the bank or the wallet platform proves nothing: the money may still be on its way. Answered too early, a transfer could be refunded and then arrive as well
  - This matters most when one officer confirms the first step of a transfer and its second step is sent at once: for a moment the payment is back on the screen asking about that second step, while it is still being sent
  - The screen now refuses that answer until three minutes have passed since the payment last changed, and asks you to check again. "It went through" is never held back, because it is something you have seen
  - An answer is also applied only to the question you were shown. If the payment has moved on to its next step since you opened it, you are asked to reload and check again, instead of your answer being applied to the new question
  - The waiting time is service-config.held-decline-grace-seconds (180 by default). It must stay longer than the time online banking waits for the bank and the wallet platform to answer

### Fixed
- A transfer between a bank account and a wallet no longer leaves the customer out of pocket when its second half could not be sent
  - These transfers happen in two steps: the money is taken from one side, then given to the other. If the second service could not be reached at all — it was restarting, or down — the transfer was marked failed with the money already taken. Nothing gave it back, and nothing told back office
  - The money the first step took is now returned automatically, normally within two minutes. A bank account is refunded by the bank. A wallet is refunded where wallet refunds have been switched on; where they have not, the system log now names the transfer and says the customer is owed a refund by hand
  - A row of a batch that is paid from one debit is covered the same way where batch refunds have been switched on, and is logged as owed where they have not
  - This only applies when the second step was never sent, so it cannot have happened. A second step that was sent and not answered is still held on the Unconfirmed Payments screen, as before
  - An answer from the wallet platform or the bank that is empty, or carries no result code, is now treated as no answer at all: the transfer is held for back office to check. Before, such a transfer could finish with no result at all, and in one case a wallet could be refunded although the bank had paid. This also covers a second step that is sent after back office has confirmed the first
  - A refund that was arranged and then could not be carried out, or was closed by the bank or the wallet platform without paying, is now reported in the system log. Before, it was dropped without a word
  - On by default. It can be switched off with service-config.unsent-second-leg-give-back-enabled; switched off, nothing is refunded and each refund owed is written to the system log
  - It switches itself off, and says so in the system log at start-up, if the system has been set up to send a request to the bank or the wallet platform more than once: a second step that seems never to have been sent could then have gone through on an earlier attempt. While it is off for that reason, the log and the audit trail say to check the other side's records, not that a refund is owed
- A transfer from a bank account to a wallet that the wallet declines now has its bank debit returned however long it waited for approval
  - Before, the debit was only returned automatically if the transfer had been captured less than two hours before it was paid. One that waited longer for its approver, and every such row of a batch that is debited row by row and was approved later than that, was debited, declined by the wallet and never refunded, and nothing told back office
  - The refund is now arranged the moment the wallet declines, and reaches the account within about two minutes, as it always did for a transfer paid straight away
  - Which wallet answers are refunded automatically has not changed: only those listed in service-config.reverse-debit-only-response-codes. When the wallet gives any other answer, the system log now says that the money has left the account and that the wallet platform's records should be checked before any refund is made by hand; before, it said nothing
  - A transfer the wallet is still processing is never refunded on that answer, even if that answer has been listed by mistake. It waits on the Unconfirmed Payments screen as before
  - A refund is never sent for a payment that shows as paid. If one is ever found waiting, it is stopped and the system log says so
  - Existing environments: transfers already left without a refund are not picked up by this change. docs/db/declined-bank-to-wallet-without-reversal.sql lists them (it only reads; set your own list of answers in it first), so that each can be checked against the wallet platform and refunded by hand
- The Failed Payments file for a batch no longer lists payments that are still being processed
  - Re-uploading that file used to pay those beneficiaries a second time
- A standing order no longer pays again when its payment is still being processed
  - Before, it was treated as failed and retried, which could pay the beneficiary twice
- Setting a password from the emailed link no longer fails with "Access denied"
  - This happened to new users who left the Change Password page open for a while, opened the link in a second tab, or signed in elsewhere in the same browser before clicking Change Password
  - The emailed link still works only once and still expires as before
- Bulk salary payments should now see far fewer lines rejected as "Do not honor" while the batch pays out
  - Lines paid from a single bulk debit were sent to the bank all at once, and the bank refused some of them when they collided — 90 to 250 lines on a busy payroll day, plus card and teller payments made at the same time
  - These lines now go to the bank one after the other, so a large batch takes longer to finish
  - While a large salary batch is paying out, other clients' batch payments may wait up to a minute or two longer to start
- Buttons now show a clear blue outline when you move to them with the keyboard
  - Before, there was no visible sign of which button was selected, so you could not tell whether pressing Enter would continue, approve or cancel
  - This applies to every button on every screen, in light and dark mode. Clicking with the mouse looks the same as before
  - On the sign-in pages, the buttons show a white outline instead
- Bank-to-wallet transfers: where an environment had not been given its reversal response codes, the background job that returns the bank debit of a failed transfer stopped with an error on every such transfer and returned nothing. It now runs, and when no codes are set the system log says so at start-up in plain words, because without them nothing is returned automatically
  - Existing environments: nothing to do where the three reversal settings are already in place. A new environment must list the wallet's "definitely failed" codes under service-config.reverse-debit-only-response-codes
- Bank-to-wallet transfers: when the bank debit of a failed transfer is returned, the transfer's own record is now marked as reversed. Until now only the separate reversal entry said so, and the transfer itself still read as not reversed to anyone looking it up. Nothing changes on screen
  - Existing environments: transfers returned before this upgrade keep the old marking; their reversal entries remain the record
- RTGS and ZIPIT: a payment that names a bank which is not on the list for that payment type is now refused when it is submitted, with a message saying the bank is not available. The transfer screens only ever offered listed banks, but a request made outside them was accepted — the customer was debited, and for an RTGS the instruction to the other bank went out without that bank's SWIFT code
  - A payment that names no bank at all is refused the same way, and so is a ZIPIT to a bank that only takes RTGS
  - Existing environments: nothing to do

## [1.3.2] - 2026-10-01

### Added
- Invoice discounting: each debtor now keeps an approved supplier list, and a supplier can only submit invoices against a debtor that lists them
  - Back office (Invoice Discounting → Limits Manage) captures the list on the debtor's Invoice Discounting tab from what the debtor hands the bank: the supplier, and optionally the discount and fee rate the debtor suggested for them. Anybody who can view the tab can read the list
  - A supplier need not be set up yet when it is listed — the list is captured first and the supplier's own setup comes after. Each entry says whether that setup has happened, so "listed but cannot submit yet" is never a mystery
  - When credit later sets the supplier up, its rate fields come pre-filled with the debtor's suggestion and say which debtor it came from. Nothing is saved until credit clicks Save, and credit can price the supplier differently
  - On the submission form the supplier now only sees the debtors that list them; an invoice submitted against any other debtor is refused
  - Removing a supplier stops new submissions against that debtor only — invoices already in flight carry on — and the supplier can be listed again later
  - Every addition and removal is recorded in the audit trail
  - Existing environments: any supplier already set up cannot submit until its debtors' lists are captured, and the accompanying script docs/db/idc-schema-indexes.sql must run once after the upgrade has started
- Invoice discounting: the debtor now confirms each invoice before the bank reviews it
  - Once a supplier's own approvers have approved an invoice, it goes to the debtor named on it rather than straight to the bank. The debtor's users see it under a new **Invoices to Confirm** page, with the invoice number, amount, due date and the supplier's supporting documents, and confirm or decline it with a verification code under the debtor's own approval rules — the same single, dual or tiered approval the debtor uses for its own payments
  - Confirming needs a new **Confirm Invoice** permission on the debtor's users, granted from the user's mandate like any other; it is separate from Approve Transaction, so the people who vouch for suppliers' invoices need not be the people who sign the company's own payments
  - Declining closes the invoice with the debtor's reason; the supplier is emailed either way, and the debtor's confirmation shows on the supplier's and the bank's invoice pages
  - The supplier's initiator can still withdraw an invoice while the debtor has it, and the debtor never sees the supplier's pricing, settlement account or recourse terms
  - Where the debtor's approval rules cannot accept an invoice (a tiered debtor whose tiers do not cover the amount), the invoice waits for the bank rather than failing: the credit team and the supplier are emailed, and once the debtor's tiers are fixed the bank resends it from the invoice page with one click. The bank's list gains an **Awaiting Debtor** filter for these
  - Existing environments: the new permission seeds itself on start-up; nothing to run
- Invoice discounting: the anchor and the bank only see an invoice once the supplier's own approvers have finished with it
  - An invoice still waiting for the supplier's own approval no longer appears on the anchor's Invoices to Confirm list or in the bank's Invoices queue, and cannot be opened by either
  - Anyone at the anchor who can approve transactions can confirm invoices; the separate Confirm Invoice permission remains for a user who should confirm invoices without authority over payments
  - A corporate can be enabled as a supplier only after an anchor has listed it as an approved supplier; the Invoice Discounting tab says whether it is listed
  - Status wording: the supplier sees "Bank approved - pending disbursement" from the bank's approval until the money lands (replacing "Bank approved", "Submitted for discounting" and "Processing payout"); the bank's queue calls the same stretch "Approved - pending disbursement" and the state between its two approvals "Partially approved", as it does for wires; the anchor sees "Pending bank review" while the bank has it (was "With the bank")
  - The anchor's menu is "Supplier Invoices" (grouped under Invoice Discounting when the company is also a supplier) and is shown only to users who can confirm — anyone else at the anchor has nothing to do there; the bank's two approval prompts now use the same "first of two / second of two approvals" wording as telegraphic transfers
  - On the Invoice Discounting tab the supplier and debtor settings appear only once the matching toggle is on, "Bank Client ID" is now "Client ID" and "Bank Overdraft ID" is "Facility ID", each with a note that it is the core-banking identifier, and the client ID and facility account fields accept digits only
- Invoice discounting: payouts now follow the bank's charge and window, and credit captures the facility account at setup
  - The bank deducts the discount and fee when it pays out and transfers the balance to the supplier's settlement account; the invoice pages now show the figure as an estimated payout, and once the bank has paid, what it sanctioned, what it deducted and what was transferred — the deducted and transferred figures are the bank's own, as returned with the sanction
  - Payouts run on weekdays between 08:00 and 17:00 and never on an RTGS holiday — an invoice approved after hours pays first thing the next business morning
  - Credit captures the supplier's overdraft (facility) account beside the bank client ID on the Invoice Discounting tab; it is required to enable a supplier, and an invoice can no longer name it as the settlement account. Suppliers set up before this change need it captured before their invoices can pay out
  - The reviewer's first look is now approve, hold or reject as raised — approving at a lower amount has been removed, since the debtor has confirmed the invoice and the bank's charge is applied at payout
  - The credit team receives a daily register email at 07:00 on business days listing the previous day's payouts (Monday covers the weekend) — date, supplier, invoice number, amount applied, charge deducted, amount paid, status — sent even when there were none. Recipients are set under System Settings (Invoice Disbursement Register)
  - Existing environments: set the register recipients, and capture facility accounts for every enabled supplier (see the storage move below for the scripts)
- Invoice discounting: the client and the bank are emailed whenever credit changes a company's set-up
  - When a company is enabled or disabled as a supplier or as an anchor, or its limit, expiry or rates change, the company's transaction approvers get one email per save showing what is now in force — limit, expiry, discount rate and processing fee for a supplier, the anchor limit for an anchor — with the previous value beside anything that changed. An anchor's users who hold Confirm Invoice are included
  - When a supplier is added to or removed from an anchor's approved list, both companies are told. The anchor's email repeats the rates it suggested; the supplier's never shows them. The supplier is told whether it can submit now or once its facility is set up; on removal, both are told invoices already submitted carry on
  - The bank gets a copy of every one of these, naming the officer who made the change, on a new recipient list under System Settings (Invoice Facility Notification)
  - Nothing is sent to a company while invoice discounting is switched off for it on the Client Features screen (the bank's copy still goes), and nothing is sent if the save is refused or the core banking system rejects the limit
  - Existing environments: set the Invoice Facility Notification recipients under System Settings; until then only the client emails go out
- Invoice discounting: invoices, approved-supplier lists and each company's facility settings now have their own storage
  - Nothing changes on screen. Each company's discounting settings (enabled flags, limits, expiry, rates, client ID, facility account) are kept together in one place instead of on the company record
  - Existing environments: nothing is carried over from the old storage, so run docs/db/idc-schema-precheck.sql BEFORE the upgrade — on production every "must be 0" row must read 0, or stop; start the upgrade, then run docs/db/idc-schema-indexes.sql; run docs/db/idc-schema-drop-legacy.sql only once a rollback is off the table. On test environments credit re-captures every facility afterwards (docs/db/idc-carry-bank-limit-ids.sql first keeps the bank's limit IDs, so the re-capture is not refused as a duplicate limit)
- Invoice discounting: a retried payout now pays the net the bank sanctioned, and the charge is quoted to four decimals
  - A payout that failed after the bank had sanctioned it used to be refused on every retry; it now sends the sanctioned net and pays
  - The charge percentage sent to the bank carries four decimals, so the amount paid matches the estimate on the invoice
- Invoice discounting: the supplier sees the debtor as a company, never the individual who confirmed; the invoice pages show the payout as the bank sanctioned it
- Invoice discounting screens: validation messages sit inside their fields, the approved-suppliers table fits on a phone, the due-date hint quotes the minimum tenor, the summary lists the amount last, and document links are announced to screen readers
  - Going back a step in a wizard now clears the confirmation tick and authorisation panel, so an edited form is always re-confirmed
- Invoice discounting emails now match what the invoice pages show
  - The bank-approval email shows the invoice amount once (it used to show a blank "Approved Amount") and says the payout is made on business days between 08:00 and 17:00
  - The payout email shows what the bank sanctioned, the charge it deducted and what was transferred to the settlement account
  - When a supplier withdraws an invoice the anchor was asked to confirm, the anchor's confirmers are told it is withdrawn
  - Due dates in the approval and bank-review emails read like "29 Nov 2026"

### Fixed
- Invoice discounting set-up: a save the screen refuses (for example a supplier switched on without its facility account) no longer partly takes effect — nothing is saved until every check passes

## [1.3.1] - 2026-09-29

### Added
- ZIMRA: corporate customers now register their own tax accounts, under Payments → ZIMRA Tax Accounts
  - A user who can initiate payments enters the company's TIN, which is checked with ZIMRA, then nominates the bank accounts that will pay its domestic tax. Wallets and read-only accounts cannot be nominated
  - The registration is confirmed by the same user straight away, with a verification code when the company uses two-step verification — no second approver is involved, whatever the company's approval rules
  - The TIN can be changed at any time (it is verified again), and accounts can be added or removed; each save replaces the whole registered set, and the summary step shows exactly what is being added, removed and kept
  - Domestic tax can only be paid from a nominated account and to the registered TIN. A payment captured before the registration changed fails rather than paying from an account that is no longer nominated
  - If ZIMRA declines the change, or does not answer, nothing is changed and the page says which of the two happened
  - Every capture, confirmation, cancellation and outcome is recorded in the audit trail

### Changed
- ZIMRA domestic tax: when no accounts are nominated, the payment page now links to the registration page instead of asking you to contact the bank
- Payments menu: Buy Airtime, ZIMRA Domestic Tax, ZIMRA Customs Duty and ZIMRA Tax Accounts now sit in one Payments group, each shown only when it is switched on for the company

### Removed
- Back office no longer registers a corporate's ZIMRA accounts: the ZIMRA Registration tab is gone
  - The corporate's Details tab now shows the registered TIN and taxpayer name (read-only), and the Accounts tab shows which accounts are nominated for ZIMRA tax
  - The permission that opened the old tab is retired. Existing environments: run docs/db/retire-corporate-zimra-view-permission.sql BEFORE the new build starts, or the application will not start

### Fixed
- Pop-up forms no longer lose their buttons on short or zoomed screens
  - On a laptop with the browser zoomed in, or a phone turned sideways, a form such as Upload New Batch could be cut off below the last field, hiding the Cancel and Upload buttons. The form now scrolls inside the pop-up and the buttons always stay on screen
  - Applies to every pop-up form in online banking and back office, including adding users, beneficiaries, service requests and new clients
  - Back office's New Individual Client form could lose its Save button on an ordinary laptop screen; it now scrolls the same way
  - Pop-ups on short screens also no longer run slightly past the bottom of the window

## [1.3.0] - 2026-09-21

### Fixed
- Account numbers damaged by a spreadsheet are repaired where possible and refused otherwise, before anything is approved or paid
  - A file whose account column was saved as a number arrives with the accounts rewritten: "11992257670.00", or "9.14E+12" with the digits lost. Until now such a file uploaded, was approved and debited, and the receiving bank rejected the credit days later
  - A trailing ".00", stray spaces and a leading quote mark are cleaned off on upload, so the batch goes through and the approver sees the clean number. Nothing is changed after approval
  - An account whose digits are already lost ("9.14E+12") or that is plainly not an account (an amount, a name) stops the upload, naming the row and what to do ("format the account column as Text, enter the account again and save the file"); the message stays under the file field until a new file is chosen, and nothing is submitted for approval. The same applies to the source account column on a multi-source file
  - The transfer form, the Beneficiaries page and standing-order setup clean and refuse account numbers the same way, so a damaged one cannot be saved for reuse or paid to every month. On those screens the message says to enter the account again — it does not send the person looking for a file
  - A name in the account column (a file whose columns are in the wrong order) is refused too, naming the row and pointing at the template's column order
  - A standing order set up before this change with a damaged account is paused, with an email to the person who set it up, the next time it is due — before anything is paid — rather than paying the damaged account every month. Set the order up again with the correct account
- The monitoring portal (Spring Boot Admin) shows Online Banking's health again
  - Since 1.1.4 the health check was sent to the login page, so every instance showed as "Unauthorized" and nobody could tell a healthy node from a dead one
  - Only the health and info checks are open; every other diagnostic page stays closed to everyone, exactly as the earlier security tightening intended
  - Existing environments: the accompanying configuration change (online-banking in config-vault) narrows what is published to those two checks and reports health as up/down only — switch the detail back on temporarily when an environment needs debugging

## [1.2.9] - 2026-09-07

### Added
- Onboarding a client and changing their profile now need a second officer's approval
  - One person used to be able to complete an entire onboarding on their own, including sending a brand new user their login details. Now the officer who captures the work and the officer who approves it must be two different people, and nothing reaches the client until the second one has agreed
  - **A new user's login details are emailed only once their request is approved** — capturing the user sends nothing at all, so a mistake or an unauthorised addition can be rejected before that person ever has a way in
  - Captured for approval: adding a client user, linking and unlinking accounts, setting approval tiers, editing company details and status, editing a user's details, mandate or status, deleting a user, granting, changing, suspending and removing access to another profile, converting a corporate to an individual, and onboarding or deleting an individual profile
  - Still immediate, and deliberately so: creating the empty company record (it has no users and issues nothing), and password resets (holding one for approval would lock a client out of their own account)
  - A new **Client Approvals** page lists everything waiting, shows the captured details — for an edit, side by side with what the record holds today, with the fields that actually change highlighted — and lets the checker approve with a verification code or reject with a reason. Rejecting requires that reason, and the officer who captured the request is emailed it
  - The officer who captured a request can withdraw it while it waits, but can never approve it themselves
  - If somebody else changes the same record while a request is waiting, approving it is refused rather than quietly undoing their change; two officers also cannot queue conflicting changes to the same record at the same time, and a new user's username cannot be captured twice while the first request is still waiting
  - Withdrawing a request asks for confirmation first, since a withdrawn request cannot be reopened
  - Approvers are emailed when something needs them, and the officer who captured a change is told the outcome either way
  - An approved change that then cannot be applied is not left to be noticed by chance: it is counted at the top of the Client Approvals page and on the back-office dashboard, and named on the client's own record, so nobody reads a profile as current when it is not. Each of those says the same thing over the same two days, and every failure stays reachable from the page's own status filter afterwards
  - Existing environments: the officers who do this work need the new capture permissions, and somebody needs the approval permissions, before the upgrade goes live — otherwise the screens they use every day stop answering. Run the accompanying database scripts in the same window as the upgrade (docs/db/client-dual-control-role-grants.sql and docs/db/back-office-change-request-pending-unique.sql)
  - **The approval step ships switched off** and is turned on per environment in configuration once the team has named its approvers — until then every screen applies changes immediately, exactly as today. The same switch is the rollback: should the approval step ever get in the way, switching it off restores the previous behaviour with a restart, no new version needed
  - The new permissions apply from the moment the new version starts, whether or not the approval step is switched on — so the database script below is needed at the upgrade regardless
- Business limits can now be changed from Admin → System Settings, with no restart
  - The beneficiary limit per client, the widest statement window, how many approval requests one user may have pending, the longest standing-order mandate and its maximum number of occurrences, the airtime product catalogue and prices, and four switches: department segregation for back-office approvals, RTGS and telegraphic transfer notifications, and whether an initiator is shown the names of pending approvers
  - Until now each of these needed a configuration change and an application restart; the department segregation switch in particular is the emergency control that lets any approver decide across departments, and an emergency control that needs a restart is not much of one
  - Nothing changes on upgrade: where no setting has been created, every value stays exactly what it is today, including any environment-specific override already in place
  - Every report and notification recipient list can be maintained there too: who receives the payroll, transactions, RTGS, private banking and transaction summary reports, the service request confirmations, the RTGS review and invoice review alerts, and the telegraphic transfer emails, each with its own To and Cc list of comma-separated addresses
  - Values are checked as you save them — a limit that is not a whole number, a zero, a switch that is not true or false, or a product without a name or price is refused straight away with a message naming the setting, rather than accepted and quietly ignored
  - Email addresses are checked one by one as you save a recipient list: a typo is refused on the spot naming the bad address, so the person editing the list finds out immediately rather than when someone notices a report has stopped arriving
  - A refused save now says exactly what is wrong, both in the notification and under the Value box with the cursor placed there, instead of a generic server error
  - The System Settings screen now works on a phone: the list reflows into cards instead of scrolling sideways, and people who can only view settings no longer see Add and Edit buttons that would only refuse them
  - The standing order form now shows the configured maximum number of payments and mandate length, so raising either limit is reflected on the form rather than silently capped at the old value
  - Which setting to create for each limit, the value it takes and what it falls back to are listed in the configuration guide (docs/guides/configuration.md, "Runtime business rules")
- Credit now sets each supplier's discounting rates when it sets their limit
  - The discount rate (% a year) and the processing fee (%) sit on the corporate's Invoice Discounting tab beside the limit and expiry date, and are required whenever a corporate is enabled as a supplier
  - They replace the two bank-wide rate settings completely: there is no longer one rate applied to every supplier, and no hidden fallback when a supplier has not been priced — a supplier without rates is simply shown no pricing rather than someone else's
  - Changing a supplier's rates re-prices new invoices only; invoices already submitted keep the figures they were quoted
  - Existing environments need the accompanying database script, which carries the old bank-wide rates onto every existing supplier so that nobody's pricing changes on the day of the upgrade (docs/db/invoice-discounting-per-supplier-rates.sql)
- Setting a customer's discounting limit is now a separate permission from reviewing their invoices
  - The credit team asked for this during testing: the people who decide how much a customer may borrow are not the people who review the individual invoices drawn against that limit, and until now one permission covered both
  - Setting limits, facility expiry dates and the bank client ID now needs the new **Invoice Discounting Limits Manage** permission; reviewing and approving invoices does not carry it
  - Credit Officer and Credit Supervisor keep everything they had apart from limit setting; that separation is the point of the change
  - The permission is deliberately not part of any ready-made role — it is granted from Admin → Roles to whoever the credit team confirms does this job, rather than being handed to everyone who happens to hold a role name
  - For everyone else the Invoice Discounting settings on a corporate's record now open read-only, with the fields locked and the Save button removed, rather than accepting an edit and refusing it on save
  - Existing environments: from the moment this version starts, nobody but a system administrator can set a limit until the permission is granted — do it from Admin → Roles straight after the upgrade, or use the accompanying database script (docs/db/invoice-discounting-limits-role-grant.sql)
- Back office can now see, understand and recover an invoice whose payout did not complete
  - Invoices whose payout stopped are now counted and reachable in one click from three places: a red **needing attention** chip at the top of the Invoices list, a matching card on the back-office dashboard, and a **Needs Attention** entry in the list's status filter — these used to be visible only to someone reading the server logs
  - The chip and the card appear only when something is actually wrong, and all three read from the same count, so they can never disagree about how much is outstanding
  - The invoice page now shows a Disbursement panel: how many attempts were made out of how many allowed, what Bankers Realm last said, the loan account, and the payout reference and date
  - Credit staff can retry a failed payout from the invoice page with a reason, instead of raising it with engineering; the invoice rejoins the payout queue and is re-attempted within a few minutes
  - Where the bank never got an answer and the supplier may already have been paid, retrying additionally requires the officer to confirm they have checked at Bankers Realm that no money moved — this is refused outright otherwise
  - The credit team is emailed the moment a payout finally fails, quoting the invoice reference and where to find it in the portal; ordinary attempts that will be retried automatically stay quiet
  - Only an invoice the bank approved can be retried: an invoice that failed at submission (before any approval) sits in the same needing-attention state but has nothing to pay out, so the Retry button is not offered and a retry is refused — the supplier submits it again
- A Review Timeline on the invoice page shows the bank's side of the request over time
  - Submitted, reviewed, approved, rejected, held, released, every failed payout attempt, each retry and the successful payout, each with who did it and when
  - Invoices raised before this change have no history to show and say so
- The Invoices list can now be filtered by date and downloaded
  - The status filter, the search box and the date range work together, and the download is exactly the list on screen
  - Downloading needs its own permission (Credit Supervisor) because the file carries customer names and settlement accounts out of the bank; existing environments need the accompanying database script before the button works (docs/db/invoice-discounting-export-role-grant.sql)
  - The date range is required for a download and is capped — 31 days by default, adjustable in System Settings
- Invoice discounting payouts now run at any hour, any day
  - The payout used to run only between 08:00 and 17:00 Monday to Friday, so an invoice approved at 16:58 on a Friday sat until Monday morning; the credit team asked during testing that money go out "anytime upon approval"
  - An approved invoice is now paid within about five minutes whatever the time, including nights, weekends and public holidays
  - The number of attempts before a payout is given up on is unchanged, which does mean a payout can now run out of attempts overnight — so make sure the invoice notification recipients are set for each environment, otherwise nobody is emailed until someone next opens the Invoices screen
  - Existing environments: the old `app.job.schedule.invoice-disbursement` setting is no longer read and should be removed from configuration; the timer is now `app.job.schedule.invoice-disbursement-delay`, a number of milliseconds — do not carry the old schedule text across onto the new setting, as a schedule where a number is expected stops the application starting
- Customers approved for invoice discounting now have it in their menu
  - A supplier could reach the feature only by being sent the web address; there was no way to navigate to it from the portal
  - The entry appears only for customers enabled as a discounting supplier, and only where the feature is switched on for their customer type — everyone else sees no change

### Changed
- Wallet-to-wallet transfers are now sent to the wallet service in its standard shape
  - The transfer is sent as an internal transfer rather than disguised as a payment, so the wallet service can route it without a special case
  - **Existing environments: veengu-integration 1.1.9 (or later) must be live BEFORE this version goes out**, or every wallet-to-wallet transfer, including standing-order occurrences and batch entries paid from a wallet, is refused with "Transfer failed" until it is. veengu 1.1.9 accepts both the old and the new shape, so it can go out any time ahead of this release
- Back-office emails no longer ask staff to click a link
  - The STP message approval and rejection emails carried a clickable link to the message. Staff are trained never to follow a link in an email that asks them to sign in, so the emails now say where to look in the portal (RTGS → STP Messages, by payment reference) and show the site address as plain text, like every other notification

### Fixed
- A batch payment can no longer sit at Auth Approved forever because of one entry the counters could not see
  - A 6,000-entry payroll batch stuck on 28 August with 4,952 successful and 1,047 failed entries — one short of the total. That entry had been answered by the bank ("invalid account") but was left showing as still processing, so it counted as neither successful nor failed, and the batch could never close
  - Cause: a background job that looks for failed wallet payments every 30 seconds had taken a copy of the entry mid-payment and saved that copy back 14 seconds later, over the top of the real outcome. The job now records only what it needs to (the reversal entry) and never rewrites the payment itself
  - Every queued background save of a payment now first checks the payment is still in the state the job last saw it in, and drops the save with a loud log entry if it has since moved on — the same check also stops a verification result being written back over an entry the initiator has just cancelled
  - The batch page's Successful / Failed / Pending counts now account for every entry: an entry still in flight shows under Pending instead of disappearing from all three, and a failed entry with no response code is counted as failed
  - If an entry's bank answer has been recorded but its final status was lost, the batch reporter now settles it on its next pass so the batch can complete on its own
- The pricing a customer is quoted is now kept on their invoice
  - Tenor, discount rate, discount, fee and net figures were worked out while the form was being filled in and then thrown away, so the pricing section of the invoice page has never shown anything for any invoice ever submitted
  - The figures are now saved with the invoice as it is submitted, so a later change to the supplier's rates cannot restate what an invoice already in progress appeared to cost
  - The same figures now appear on the back-office copy, so whoever reviews an invoice can see what the customer was told before deciding
- Estimated pricing no longer reads as a promise of what will be paid out
  - "You'll receive" on the submission form, and "Net Amount (Disbursed)" on the invoice page, both suggested the discount and fee are taken off the payment; they are not — the payout is the full approved amount and those charges are applied to the facility
  - Both now read "Estimated net proceeds", and the back-office copy is marked Indicative
- The second approver's button on an invoice now says Approve, like every other back-office queue
  - It said "Confirm", which read as a different, lesser action than the approval it actually is — telegraphic transfers have always called both review and approval steps Approve, and only one of them is ever on screen at a time
- The invoice reference is now shown as soon as an invoice is submitted
  - Every other request in the portal ends by showing you its reference; invoice discounting sent you to look it up, which is the number you would quote if you called in about it
- Credit officers can turn an invoice down again
  - Reject was offered to anyone reviewing an invoice, but only a supervisor could actually use it — everyone else got a bare "Access denied" and no way to record the decision
  - Refusing an invoice is now open to both, matching how telegraphic transfers already work: two people are required to send money out of the bank, not to turn a request down
- The invoice page no longer offers actions the person signed in cannot carry out
  - Approve, Hold, Release, Reject and Retry payout were shown to everyone who could open an invoice, read-only staff included, and each failed with "Access denied" when used
  - Every action now appears only for staff holding the matching permission, and the Actions panel is left out altogether when none of them apply
- The Invoice Discounting tab on a corporate's back-office record opens again
  - The tab was there and linked to, but selecting it returned "Page not found", so there was no way to set a supplier limit, an expiry date, a bank client ID or a debtor limit for any customer
- The Invoice Discounting settings card is wider and easier to read
  - Every field label now fits on one line and the guidance beneath each setting takes fewer lines, on the screen that decides how much the bank will lend
- Correcting an individual client's email address now also updates where their security emails go
  - Editing the email on an individual's Basic information card used to change only the profile contact — password reset links and sign-in verification codes kept going to the old address, which the screen no longer showed anywhere as editable
  - The Login user card and the Basic information card can no longer drift apart for individuals; corporate users keep their own personal email addresses as before
  - Profiles that drifted before this fix need a one-time repair (docs/db/individual-user-email-drift-fix.sql)


## [1.2.8] - 2026-08-23

### Fixed
- Cash instructions with a long notification list no longer fail with a technical error
  - A request carrying many notification email addresses used to be refused at the final step with an unhelpful error — any number of addresses now works
  - The records of who approved or rejected a request had the same hidden ceiling; it is removed everywhere (transfers, batches, beneficiaries, standing orders, invoices and cash requests) so a request with many approvers can never hit it
  - Existing environments need the accompanying database script before the fix applies (docs/db/widen-string-list-columns.sql)
- Batch payment and cash instruction file uploads now say exactly which row is wrong
  - A file with shifted or mistyped columns — for example a name where the amount belongs — used to be rejected with only "file format is not recognized", leaving you to guess; the message now names the row and the value so you can fix the file and re-upload
- Opening an account that is not on your profile no longer shows a technical error page
  - The account details and statement pages now return you to your accounts list with a clear "Account not found" message instead
- Opening a transfer page after your profile access changed mid-session no longer shows a technical error page — you are returned to your accounts list
- "Not found" messages that used to vanish silently are now shown
  - Looking up a user, batch payment, beneficiary or standing order that no longer exists used to bounce you back with no explanation — in the back office and on the client side alike; the reason now appears as a notification

### Changed
- An operations officer can now raise an STP repair request, like resubmits and reprocesses
  - Repair — correcting a failed inbound payment's beneficiary account, name or narration — previously needed a supervisor on both ends; the officer now proposes the corrections and a supervisor still reviews the current-versus-proposed comparison and approves with a verification code
  - Nobody can approve their own request, so every repair still passes through two people
  - Existing environments need the accompanying permission grant before officers see the option (docs/db/stp-repair-initiate-officer-grant.sql)


## [1.2.7] - 2026-08-19

### Fixed
- Account numbers pasted with stray spaces no longer fail at the receiving bank after approval
  - A destination account copied from an email or spreadsheet can carry spaces the eye cannot see — including invisible characters — which used to travel all the way to the receiving bank and only bounce there, after the transfer had already been approved
  - Everything you type or paste into the app is now cleaned of these invisible characters on arrival, and account numbers additionally have all spacing removed — an IBAN pasted in its display groups now goes through correctly
  - Passwords are deliberately left exactly as typed, so a password set with a space still signs you in
- Signing out in one browser tab no longer tells your other tabs the account was used on another device
  - The next click in another open tab now takes you to the sign-in page with "Please sign in to access that page" — the "your account was used on another device" warning is reserved for the one case it is true: someone actually signed in to your account elsewhere
  - When that genuinely happens, pages that load their content in the background (transactions, beneficiaries and other lists) now show the warning too — previously they landed on a bare sign-in page with no explanation
  - Being signed out because your account was deactivated now says so on the sign-in page ("Your account is no longer active. Please contact support for assistance.") instead of showing no message
  - List pages no longer pop a technical "DataTables warning" browser alert when a list fails to load — a failure now shows the app's normal error notification instead

### Changed
- Telegraphic transfers: you now choose what your amount means — what leaves your account, or what the beneficiary receives
  - A new Amount Basis choice on the first step: "Amount to deduct from my account" or "Amount the beneficiary receives"; the currency shown on the amount box follows your choice, so there is never any doubt which currency you are typing in
  - When the two currencies differ, the bank fixes the side you chose and applies the exchange rate to the other at processing
  - Your choice travels with the request — the confirmation summary, transaction details, the back-office review screen, the application PDF and the International Banking spreadsheet export all say which side the amount fixes
- Telegraphic transfers: Purpose of Payment is now a simple two-option choice — Payment for goods or Payment for services
  - Replaces the free-text purpose box; International Banking classify every wire as one or the other for exchange-control reporting, so the form now asks exactly that
  - The chosen purpose shows on the summary, transaction details, back-office review, the application PDF and the spreadsheet export
- Telegraphic transfer details pages are easier to read
  - The beneficiary address shows as a proper postal block, one line per part, instead of one long comma-separated line — International Banking key it into SWIFT line by line
  - Only the references the chosen payment terms use are shown: an advance payment shows its invoice and delivery period side by side, credit terms show the invoice and Bill of Entry — no more dashes for fields that can't apply
  - The duplicate narration line is gone from the back-office review and the application PDF — for a wire it was always a copy of the Purpose of Payment shown right above it

- The STP Messages counters now read as two labelled groups: "Needs attention" (work queues) and "Today" (the day's numbers)
  - The Failed inbound count now covers the last month (the screen's date-range setting) instead of all time — failures from before repairs existed were inflating a number nobody could act on; clicking the tile applies the same window
  - The counts refresh when you return to the tab, and a small note says when they were last updated
  - The tile you clicked stays highlighted until you change the filters yourself
- The Awaiting approval queue now opens as a panel on the page instead of a pop-up
  - It stays open while you work through the requests, and emails or tickets can link straight to it
- Filtering the STP messages list is quicker
  - Pressing Enter in the reference or account box applies the filters
  - Every reference in the list has a copy button — no need to open the message first
  - The date picker offers a "last month" shortcut matching the widest window the screen allows
- A checker rejecting an STP request can now write a proper reason (up to 255 characters, previously 100) — the maker is emailed exactly what you write
- The RTGS Holidays screen now says plainly whether today is a business day, and past holidays are greyed out so the upcoming dates stand out

### Added
- An STP message's page now tells the whole story of what was tried on it — including the attempts that didn't go through
  - Rejected, cancelled and failed requests now appear on the message's journey with when they were decided, who asked, and the reason given
  - Previously a request that was rejected — or approved but refused by TrustLink — disappeared from the page the moment it reloaded, leaving no trace for whoever investigated next; past decisions on older messages now show too
- Two new counters on the STP Messages screen: Received and Sent today
  - Received counts today's incoming payments in any state; Sent counts what has been handed to TrustLink today; together with Settled they give the day's pulse at a glance
  - Clicking either filters the list to exactly what was counted, like the other tiles
- Back Office can now export the STP messages list to a spreadsheet file
  - The Export CSV button on the STP Messages screen downloads exactly what the current filters show — direction, status, reference and account are all honoured, and the file is named after the chosen date window
  - A date range is required first (same as the RTGS review queue's download) — the export is a dated extract, not a copy of the whole table
  - Each row carries the payment's full identity: references, tracking ID (UETR), amounts, sender and beneficiary details, status, resubmit count and the settlement response
  - Very large results are capped at 50 000 rows, and the file itself says so when the cap is reached — narrow the filters to fetch the rest
  - Exporting is its own permission, granted to operations supervisors — viewing the list on screen does not include taking a copy of it, and every export is recorded in the audit trail with who exported what
- The widest date range each back-office queue accepts is now adjustable without a restart
  - The STP messages, RTGS review and telegraphic transfer screens each get their ceiling from Admin → System Settings (`STP_MESSAGES_MAX_RANGE_DAYS`, `RTGS_REVIEW_MAX_RANGE_DAYS`, `TELEGRAPHIC_TRANSFER_MAX_RANGE_DAYS`), taking effect on the next page load
  - The date picker, the search and the CSV download on a screen all follow the same value, so the picker never offers a window the download would refuse
  - STP messages and RTGS review now allow up to a month (previously a week); telegraphic transfers keep their 92 days
  - Nothing needs setting up — each screen uses its built-in ceiling until an administrator creates the setting


## [1.2.6] - 2026-08-18

### Fixed
- ZIPIT transfer details no longer show the same reference twice
  - A ZIPIT payment now travels under one reference end to end, so the separate "ZimSwitch Reference (RRN)" row had become a duplicate of the Reference row — it is removed on both the client and back-office transaction pages
  - The reference shown is the one the beneficiary's bank also knows the payment by, so it remains the number to quote when chasing a payment
- Back office now sees the payment's own reference after approving a transaction, instead of the processing system's reference (which could show as "undefined" for payments that complete later)
- The Cash Instruction option on the New Service Request form now describes cash instructions — it previously carried the Internal Transfer description by mistake


## [1.2.5] - 2026-08-18

### Added
- Back Office can now repair or reprocess a failed inbound RTGS credit — with two people, never one
  - Repair corrects the beneficiary account, name or narration when the sending bank got them wrong: an operations supervisor proposes the corrections with a mandatory reason, and a second supervisor reviews a current-versus-proposed comparison before approving with a verification code — only then is the settlement retried with the corrected details
  - Reprocess retries the settlement exactly as received, for failures that were momentary (a system blip rather than bad data): an operations officer requests it and a supervisor approves, the same two-person rule as resubmits
  - Only the three beneficiary fields can ever be repaired — amounts, dates, senders and references cannot be changed; a credit needing that goes back to the sender instead
  - When the original settlement attempt's outcome is unknown, both actions show a clear warning to confirm in core banking that the credit did not post before retrying
  - Approvers are emailed with the payment details and a link straight to the message; makers are emailed if their request is rejected, with the reason; the maker can cancel their own pending request at any time
  - Every step — requested, approved, rejected, completed, failed — is recorded in the audit trail, and an approved repair shows its before-and-after on the message's journey
- Invoice Discounting — corporate suppliers can turn unpaid invoices into cash before the due date
  - Submit an invoice against an approved debtor through a guided 4-step wizard; a supporting document (PDF or image, up to 50 MB) is required on every submission and large files upload in resumable chunks
  - Accept the bank's recourse terms when you submit — every approver confirms the same terms during authorization, and the exact wording the final approver accepted is kept on the invoice for the record
  - An available-facility panel shows your headroom before you submit, turning amber as you near your limit and red when you've exceeded it
  - Estimated pricing (discount, fees, and what you'll receive) shows on the summary step before you commit
  - Approvals follow your organisation's usual flow — a single approver, two approvers, or your amount-based approval levels — then the bank reviews and confirms with two different staff members
  - Once the bank confirms, funds are credited to your settlement account automatically and you're notified by email when the money lands
  - You can cancel an in-flight invoice you initiated, and resubmit a rejected or cancelled invoice with the form pre-filled — only the settlement account and document need re-selecting
  - Back office: the credit team manages each corporate's supplier and debtor limits (and their BankersRealm client ID) on a dedicated Invoice Discounting tab; saving a supplier limit updates the overdraft facility at the bank first, so the two can never disagree
  - Back office: invoices can be approved with an adjusted amount, placed on hold, released, or rejected with a reason; dedicated Suppliers, Debtors and Invoices lists sit under one Invoice Discounting menu
  - The same invoice number can't be submitted twice against the same debtor while one is still in flight, and uploaded documents can only ever be linked to your own records
  - Every step is recorded in the audit trail — who submitted, who approved, what the bank reviewed and adjusted, and when the money went out
  - Ships switched off — back office turns it on per client type, or for a single corporate as a trial, under "Invoice discounting" on the Client Features screen; this sits on top of the per-corporate supplier enablement the credit team manages. Switching it off stops new submissions immediately without a restart; invoices already in flight still complete


## [1.2.4] - 2026-08-16

### Changed
- Bulk-debit and wallet-sourced batches pay out in parallel again, so large payouts finish in minutes rather than hours
  - The one-at-a-time rule added to protect a source account from simultaneous debits was also holding back entries that never touch that account at payout time — the entries of a bulk-debit batch draw on the already-debited batch total, and wallet payments are handled by a separate system where the problem does not occur
  - Entries that each debit the same bank account still go out one after another — that protection is unchanged, and payments themselves are unaffected either way (only the speed changes)


## [1.2.3] - 2026-08-16

### Added
- Cash requests can now be opened up to USD bank accounts — not just custodial accounts
  - Back office switches this on per client type from the Client Features screen, or for a single corporate as a trial, under "Cash requests on USD accounts" — it ships switched off
  - Once on, corporates see Service Requests and Batch Cash Requests in their menu and can raise cash instructions against their full-access USD bank accounts; custodial accounts work exactly as before
  - Wallet accounts are not included, even in USD — cash requests draw on bank (FCA) accounts only
  - Switching it off returns cash requests to custodial accounts only, immediately and without a restart
- Back Office can now resubmit a failed outbound RTGS message to TrustLink — with two people, never one
  - An operations officer requests the resubmit from the message's page with a mandatory reason; a supervisor reviews and approves with a verification code, and only then is TrustLink instructed
  - The resubmit goes out under a fresh reference (the same shape as the manual resubmit procedure it replaces), so the network never mistakes it for a duplicate of the original
  - Resubmitting a message that was already handed to TrustLink shows a clear warning to confirm the rejection with TrustLink first
  - Approvers are emailed with the payment details and a link straight to the message; makers are emailed if their request is rejected, with the reason
  - The maker can cancel their own pending request at any time; every step — requested, approved, rejected, completed, failed — is recorded in the audit trail, and an approved resubmit also appears on the message's journey
- The STP messages page now opens with a work-queue summary
  - Count tiles show failed inbound, requests awaiting approval and today's settlements — clicking "failed inbound" or "settled today" filters the list to that queue
  - Clicking "awaiting approval" opens the approval queue itself: every request waiting for a second person, who raised it, for how much and why, each opening straight to its message
  - On a non-business day a "queued outbound" tile appears alongside the held-messages notice, so it only counts when there is something being held
  - Messages with a pending approval carry an "action pending" marker in the list, so approvers spot their work without relying on email
  - A message that has been resubmitted says so next to its status, with the number of attempts
- The STP message page now tells the payment's story at a glance
  - A summary header shows who is paying whom, the amount, the status and the key references — each reference copies with one click
  - The message's journey is shown as a step-by-step trail, the way SWIFT's own payment tracker does it: raised, handed to TrustLink, settled or failed, with the reason recorded at each step
  - The MT103 can be read two ways: an annotated view that explains each SWIFT tag in plain language, or the exact raw text as exchanged with TrustLink — copy and download always give the raw text
  - Empty fields are no longer shown, so the details list only says what there is to say
  - An approved resubmit appears on the same journey trail, showing who requested it and who approved it; repairs will join it in a later release
  - Messages from before this release simply show "No history recorded yet"

### Changed
- Batch payments are gentler on the core banking system, so fewer entries fail on busy days
  - Entries that pay out of the same account now go out one after another instead of all at once — firing them together made the core banking system trip over itself and reject entries that were perfectly good (each rejection previously needed a support ticket to confirm the account was not debited)
  - Entries paying out of different accounts are unaffected and still process side by side
  - Batches whose beneficiaries were verified before approval are no longer re-checked at payment time — the answer from the first check is kept, halving the questions asked of core banking for those batches
- The intra-day RTGS reports now respect the RTGS holiday calendar
  - On a public holiday the 08:00, 10:00 and 12:15 report emails are not sent — previously they arrived looking like a normal business day even though RTGS was not running
  - The first report after a holiday covers the skipped day too, so transactions captured during the holiday still appear in a report
  - If the holiday calendar cannot be reached the reports send as before — an outage never silences them
- A back-office administrator can now step in on the initiate and approve screens without holding the specific permission
  - Administrators could already reach these screens; they were then refused a layer later with a bare "unauthorized" after filling in the form — the two checks now agree
  - Applies to transfers, batch payments and STP resubmit requests
  - Two people are still required: an administrator approving their own request is refused, exactly as before

### Fixed
- Signing-in pages no longer paint a white strip below the form on tall screens

## [1.2.2] - 2026-08-09

### Added
- RTGS holiday calendar — Back Office now controls which days RTGS runs
  - A new RTGS Holidays screen lists the Zimbabwe non-business days; authorised staff add or remove dates (from tomorrow onwards) and changes apply immediately
  - Outbound RTGS captured on a weekend or holiday is held automatically and goes out on the next business day
  - Removing a wrongly-entered holiday releases that day's held payments on the very next run — no restart or waiting until tomorrow
  - A rejected calendar change says why — "a holiday already exists for that date" rather than a generic "service unavailable"
  - The screen shows whether today is a business day and when held payments will release
  - Every calendar change is recorded in the audit trail and cannot be silenced
  - Managing the calendar sits with System Support Supervisor; Operations see it read-only
- STP Messages — Back Office can see every RTGS MT103 exchanged with TrustLink
  - A new read-only screen under the RTGS menu lists inbound and outbound messages, with the same filters and date picker as the Review Queue
  - Each message opens on its own page — a link you can paste into tickets — showing the full detail grouped the way a payments person reads an MT103
  - Every field can be copied with one click, and the raw MT103 can be copied or downloaded under the exact file name exchanged with TrustLink
  - On a non-business day both RTGS screens say so, including when queued payments will release
- The RTGS menu now groups Review Queue, STP Messages and Holidays in one place
- International Banking are warned before turning down a transfer that has already been authorised
  - The reject box now says plainly that two approvers have already signed the wire, and to stop it only if it has not yet gone out on SWIFT
  - The routine guidance — that rejection is final and the client is emailed your reason — has moved under the box, so it no longer crowds the screen

### Fixed
- Text throughout the app is easier to read
  - Status labels, highlighted notices and helper text now meet accessibility contrast guidance, in both light and dark mode
  - The message International Banking send when they need more information from you was previously very faint against its background and easy to miss entirely
- A processed telegraphic transfer now reads "Processed" on the transfer's own page, matching your transactions list
  - The two screens disagreed: the list said "Processed" while the transfer's own page still said "Bank Approved" after the wire had been sent
- The second approval step for a telegraphic transfer now describes what happens next correctly
  - It pointed to a step by a name that no longer exists, and promised the client would be told the transfer was "complete" — the wording they actually see is "Processed", because the money still has to travel through correspondent banks

## [1.2.1] - 2026-07-30

### Added
- Back office can copy a transaction's key details straight from its details page
  - A copy button sits beside the beneficiary account, the reference, the provider reference and the ZimSwitch reference (RRN) — the values that get retyped into the core banking and switch screens
  - Copying confirms with a brief message so you know it took
  - The source account has no copy button on purpose: it is only ever shown partly hidden, so copying it would hand you nothing you could use

### Changed
- The back office transaction details page now matches the customer's version
  - A Back to Transactions button returns you to the list
  - The response description gets the full width of its row, so a long message is no longer squeezed into a corner
  - Copy buttons are comfortable to tap on a phone, everywhere they appear in the app

### Fixed
- Amounts no longer show a dollar sign next to the currency
  - A ZWG payment read as "ZWG $7.00", which made every non-dollar amount look like dollars
  - Corrected on transaction, standing order, service request, batch cash request and batch payment pages, for both customers and back office
- The back office transaction details page now shows a status for every transaction
  - A transaction that was part-approved, in flight, or approved and awaiting processing showed no status at all — the status area was simply blank
- Approving a transaction no longer asks for a code that was never sent
  - If a customer's profile is set up to complete transactions without a one-time code, and the approval failed, the page asked for a verification code that had never been sent and there was no way forward
  - The failure is now explained and you can try again
- "Receive the code another way" now works when approving a transaction in back office
  - The button did nothing at all when clicked; it now sends the code by the other channel, and both resend buttons say where the next code will go
- Back office can send a client user a password reset link again
  - On a company user's page, Reset Password, Deactivate User and Permanently Delete User did nothing at all when clicked — no confirmation appeared and no message explained why
  - Granting a user access to another company profile was affected in the same way
  - All of these now open their confirmation as they should, and the reset link reaches the client's inbox

## [1.2.0] - 2026-07-28

### Added
- Individual (retail) banking — a personal profile for banking as yourself, alongside the existing company profiles
  - Back office can onboard an individual in one step: capture their name, email, mobile and username, and the profile and its login are created together
  - The client gets an email with their username and a link to set a password, just as company users do
  - An individual profile is one person: one login, a fixed set of permissions, and no user administration to manage
  - You approve your own instructions — there is no second approver to wait for. Back office can decide whether you confirm each transaction with a one-time code, or complete it without one
  - You get the everyday banking you'd expect: your balances and statements, transfers (RTGS, ZIPIT, internal and between your own accounts), airtime and utility payments, saved beneficiaries and standing orders
  - Back office get an Individuals area to find a client, link and unlink their accounts, edit their profile, send a fresh password link, and deactivate a login or block a profile
  - Onboarding a client is recorded in the audit trail — who admitted them and when — and so is an onboarding that was turned down, with the reason
- Client Features — back office can switch a feature on or off for company or individual clients, without waiting for a software release
  - A single Client Features screen lists every switchable feature with a toggle for each client type, and changes take effect straight away
  - Switching a feature off hides it from that client's menu and refuses any new request for it, including one sent directly, so it can't be reached by the back door
  - Covers every client-facing feature, so it doubles as an instant kill switch: if something starts misbehaving it can be turned off for a client type, or a single client, without waiting for a release
  - Transfers (RTGS, internal, own-account and wallet), airtime and saved beneficiaries can each be switched on or off
  - ZIPIT, telegraphic transfers and multi-profile access can each be enabled for one client type but not the other — ZIPIT for individuals only, say, or telegraphic transfers for companies only
  - Airtime is its own switch, separate from tax payments, and is unchanged for everyone; ZIMRA customs duty and domestic tax each get their own switch and both start switched off, ready for back office to turn on when ZIMRA payments go live
  - Standing orders a client already has keep running when the feature is switched off — only new ones are blocked. Cancel or pause the client's existing orders first if they should stop
  - Some features can also be granted to one client as an exception — for example a single individual who is allowed to raise cash requests — from the Feature exceptions card on their profile
  - Opening a switched-off page by a direct link now explains that it isn't available, instead of bouncing you to the dashboard with no reason given
  - Everyday banking is untouched for existing clients — transfers, batches, service requests, standing orders, airtime and beneficiaries all stay switched on
  - The features that were not yet in use start switched off for every client type — ZIPIT, telegraphic transfers, multi-profile access and both ZIMRA payments — so back office turns each on deliberately when it is ready
  - Every switch is recorded in the audit trail — who changed it, what it was before, and whether it was for a whole client type or one client as an exception
- Back office can give an individual access to the companies they also bank with
  - One person, one login: they sign in once and switch between their own profile and each company, with a separate set of access rights at each
  - Granted from the individual's own profile page, choosing the company by typing its name
  - Access can be suspended and later restored, or removed altogether — either way the person keeps their own profile
- Back office can now see an individual's beneficiaries, standing orders and audit trail
  - The same three screens already available for a company, so a query about a personal customer is answered the same way as one about a company
- Back office can convert a company profile into an individual (personal) profile
  - Turns a company into a one-person profile: it approves its own payments with no second approver, keeps its single login, and is shown the individual menu
  - Offered only to staff who manage individual profiles, and only when the company has a single active user and no payments in progress — otherwise it says what to tidy up first
  - Cannot be undone, and every conversion is recorded in the audit trail
- Back office can permanently delete an individual (personal) profile
  - Removes the profile and its single login for good, from the profile's Options
  - Refused while the profile still has linked accounts or payments in progress, so no history or funds are ever left behind
  - Cannot be undone, and every deletion is recorded in the audit trail
  - The individual profile page now uses the same familiar layout as the company pages — a side menu that jumps to Basic information, Login user, Feature exceptions and Options
- Telegraphic transfers now confirm the payment has actually been sent, with the SWIFT message shared with you
  - After International Banking authorise your transfer, they come back once the wire has been sent and mark it as processed, attaching the SWIFT confirmation
  - You can view and download that SWIFT message from your transfer's supporting documents, and you're emailed when it's ready
  - Your transfer now reads "Processed" only once the payment has actually gone out — not the moment it was approved
- Tell us where the funds for your telegraphic transfer come from
  - A new Source of Funds choice (FCA Nostro Funds, Interbank – RBZ Funds, Interbank – Market Purchases) replaces the domestic tax-waiver prompt, which doesn't apply to an international wire
  - It appears on your application, the printable PDF, and on the back-office review
- Telegraphic transfer references now follow International Banking's own numbering, so a payment ties back to their register at a glance

### Changed
- Client feature availability is now managed entirely from the one Client Features screen
  - The separate on/off switches for ZIPIT, telegraphic transfers and multi-profile access have been retired and folded into Client Features, so there is a single place to control what each client type can do
  - Whatever each of those three was set to before is carried over, so nothing a client can do today stops working — multi-profile access keeps running for the companies that have it
  - Telegraphic transfers are the exception: they stay switched off everywhere until back office turn them on, because the feature is still being finished
  - ZIMRA customs duty and domestic tax also start switched off, so they can be turned on deliberately when ZIMRA payments go live rather than appearing on their own
- The back office screens for an individual now read the same as the ones for a company
  - The same field names, wording and buttons throughout, so there is nothing new to learn when moving between a personal and a company customer
  - Each switch says whether it is currently on or off, and explains what it does underneath
- ZIPIT transfers now carry a single reference from end to end — the reference shown on your transfer is the same one recorded at the receiving bank and used for reconciliation, so a ZIPIT payment is easier to trace and match
- The back office telegraphic transfer report now includes the source of funds, the beneficiary's country, and both the account and payment currencies
- Back office review steps for telegraphic transfers read more clearly — a first approval, a second approval, then "Processed" once the wire is sent
- Adding a company user now tells you straight away when a username is already taken
  - As you finish typing a username, it's checked and flagged on the spot, so you can pick another before submitting
  - If a name is taken at the moment you submit, the message points to the username field and says exactly that, instead of a vague "Request failed"
- Granting a user access to another company is now a type-to-search picker
  - Start typing the company's name to filter the list, instead of scrolling through every company
- Saving a new company now keeps the form open and explains what went wrong, so you can correct it without re-entering everything
- Onboarding an individual now checks the username the same way adding a company user does
  - The username is checked as you finish typing, so a name already in use is flagged before you submit
  - The rules shown on the form are now the ones that actually apply — 5 to 25 characters, starting and ending with a letter or number — instead of accepting a name that was refused only after the profile had been created
- International Banking can turn down a telegraphic transfer after it has been authorised, up until the wire is sent
  - Covers the case where the correspondent bank refuses the payment once it has already been approved here
  - The customer is emailed the reason, as with any other rejection, and the transfer no longer sits showing "Submitted for Processing" with nowhere to go

### Fixed
- A profile that has been deactivated can now be deleted or converted
  - Deactivating a client first is the natural thing to do before removing or converting them, and it was refusing both with "not active, please contact support"
- Documents the bank provides can no longer be removed by the customer
  - The SWIFT confirmation International Banking attach to a transfer is shared with the customer to read and download, but only the bank can take it away
  - Customers also can no longer attach a document to someone else's payment
- The new standing order form no longer opens for a client whose standing orders are switched off — previously it could be filled in completely and was only refused on submit
  - Standing orders now also explain why, instead of quietly returning you to the dashboard with no message
- A client's standing orders can no longer be left running after their profile is deleted or converted
  - Deleting an individual, or converting a company into one, is now refused while any standing order could still collect — back office is told to cancel them first
  - Previously those payments carried on being collected against a profile that no longer existed, with no way for the client to stop them
- A telegraphic transfer is only marked as processed once its SWIFT confirmation is safely attached
  - If attaching the confirmation fails, the transfer stays where it was so International Banking can simply try again, instead of being stuck showing as sent with no confirmation to show the customer
- Bulk payments from a wallet to bank accounts now go through, instead of failing with "user is not registered"
  - A batch that pays salaries or suppliers out of a wallet is now sent the same way as a single wallet-to-bank payment, so every beneficiary is paid
  - Single payments were never affected — only batches, including back-office uploads and batches that draw on more than one source account

## [1.1.9] - 2026-07-21

### Added
- Copy a payment's provider reference straight from its transaction details page

### Fixed
- The daily transactions report reconciles more cleanly
  - Each payment in a bank-to-wallet batch now carries the batch's reference, so every payment ties back to the single debit that funded them — a payment that fails partway keeps it too
  - Individual wallet transfers no longer show a batch reference they were never part of

## [1.1.8] - 2026-07-15

### Changed
- Your transaction list is clearer and quicker to scan
  - Each payment now shows its reference, and bank transfers show the beneficiary's bank, right there in the list
  - Amounts line up on the right and stay on one line, so they are easy to compare at a glance
  - Open a transaction by clicking anywhere on its row, not only the View button — and you can still select and copy a reference or account number without it opening
  - Where a narration or beneficiary is shortened to fit, hover to read it in full
- The same conveniences now apply across your other lists — standing orders, beneficiaries, batches and service requests all open on a full-row click, with amounts aligned and shortened text readable on hover
- Search boxes across your pages are now a consistent size and no longer cut off the text that tells you what you can search for

### Fixed
- ZIPIT transfers no longer show a blank beneficiary in your transaction list — the destination account, and the bank it belongs to, now appear like every other transfer

## [1.1.7] - 2026-07-15

### Added
- Manage all your profiles with one login — if you sign for more than one business, you no longer need a separate login for each
  - Back office can grant an existing login access to another profile; nobody has to be set up again from scratch
  - Switch between your profiles from the top of any page — one click, no signing in again
  - "My Profiles" shows every profile you can act for side by side — what you can do at each, and how many things are waiting for your approval — so you can see where the work is without signing in twice to find out
  - Go straight from that list to the profile that needs you, already switched and on the right page
  - Each profile keeps its own rules — its own approval limits, its own approvers, its own mandate. Nothing is shared or combined
  - Your access can differ from profile to profile: you might sign for payments at the parent company and only view the accounts at a subsidiary
  - You are only ever acting for one profile at a time, and the one you are acting for is always shown at the top of the page
  - Approval requests now reach the right people even when an approver signs in under another profile — previously a payment could sit waiting while the person who could approve it was never told
  - Back office can pause someone's access to a profile without deleting it, and restore it later — pausing or removing access takes effect straight away, even if the person is signed in and using that profile at the time; they are simply returned to their own
  - Someone who reaches a profile through granted access appears in that profile's user list, marked "Granted access", and can be given an approval level like anyone else — so they can actually approve the work they're told about
  - When someone already has a separate login at the profile being added, back office is warned so the old duplicate can be retired
  - Every switch, and every change to who can act for which profile, is recorded in the audit trail
  - A profile can be a business or a personal one, so a business owner can keep their own accounts and their companies behind one login
  - Off by default — Business Banking switches it on when they're ready
- Label each document you attach to a telegraphic transfer — invoice, Bill of Entry, RBZ declaration, prior exchange control approval, or other
  - International Banking can see what each file is without opening it, which is the difference between working your request now and coming back to it
  - Labels are optional, and show next to each document on your details page and on theirs

### Fixed
- Failed transfers now appear on the daily transactions report alongside successful ones
  - A transfer that ended in an error used to be left off the report entirely, even though it is exactly the payment whose money may still need returning by hand

### Changed
- Changes to what someone is allowed to do now take effect straight away, instead of waiting for them to sign in again
  - Turning off or deleting a user signs them out immediately, rather than letting them carry on until they happen to sign out
  - Taking a permission away — the ability to approve payments, say — applies on their very next click
  - Previously any of these could sit unapplied for the rest of the working day
- Telegraphic transfers now ask whether you're paying in advance or on credit terms, and the form only asks for the references that basis actually needs
  - An advance payment takes the invoice number, whether it settles that invoice in full or in part, and how many days until delivery
  - Credit terms take the invoice number and the Bill of Entry number
  - Change your mind and anything you typed for the other basis is cleared, so the bank only ever sees the references belonging to the payment you're really making
  - The invoice number is required either way — it used to be optional, along with everything else on this part of the form
- The beneficiary's address on a telegraphic transfer must now be complete — street, building name, suburb, city and country
  - Building name is a new field
  - An incomplete address is the commonest reason a payment abroad is sent back, so the form no longer lets one through

## [1.1.6] - 2026-07-12

### Added
- Audit trail — a permanent, searchable record of who did what, when, and from where
  - Back office can search the trail from Admin → Audit Trail: filter by date range, category, action and result, or search by user, resource or IP address
  - Every record opens to show the full picture — the person, their client, the device and IP they used, and exactly what changed
  - Sign-ins, failed sign-ins, sign-outs, two-step codes, account lockouts and blocked pages are all recorded
  - Payments, batches, beneficiaries, standing orders, service requests and account changes are recorded from the moment they're started, through every approval, to the outcome — including how a batch finally settled, which used to be the one part the record went quiet on
  - Changes to the system's own settings are recorded — who changed a switch, what it was before and what it is now. Switching the audit trail itself off is recorded too, so the trail can always say who silenced it
  - Being signed out because your account was used somewhere else is recorded as its own event, and no longer looks the same as an ordinary session ending
  - Accepting the terms and conditions is recorded
  - User changes are recorded too — who created, edited, enabled, disabled or deleted a user, and who changed someone's roles
  - Account numbers are always partly hidden in the record (shown as ****1234), and passwords and one-time codes are never recorded at all
  - A dashboard shows today at a glance: failed sign-ins, refused actions, payments started, approvals granted, the busiest actions, who is failing to sign in, and a chart of how activity is spread across the day
  - The dashboard says, in plain words, whether the trail is actually recording right now — and tells you if it has stopped, if records are being held back during a database problem, or if its storage is running out, so a broken trail can never be mistaken for a quiet day
  - The latest records appear on the dashboard as they happen; open any one of them to see the full detail
  - The counts on the dashboard are a way in, not a dead end — click "View records" and the trail opens already filtered to exactly what you clicked, for the same day the count covers
  - Open a corporate client and go to its Audit Trail tab to see that client's history on its own, without hunting through everyone else's
  - Anyone who searches, opens or exports audit records is themselves recorded — the people watching everyone else are not exempt
  - Export what you're looking at to a spreadsheet (CSV); exporting is a separate permission from viewing, so it can be granted only to those who need it
  - Records are never edited or deleted, and if the system can't write one straight away it keeps it safe and files it as soon as it can
  - A payment the bank turned down is recorded as failed, with the reason — it is never filed as if the money had gone
  - Audit history is kept for six months
  - Nothing about a person's sign-in can be used to impersonate them, even by someone allowed to read the trail
  - An exported spreadsheet can't be turned into an attack on the person who opens it, whatever was typed into the sign-in box
  - Records already waiting to be written are still written when the system is restarted or updated, rather than being lost
  - One unwritable record can no longer hold up everyone else's — it's set aside, reported, and the rest are filed as normal
- Send instant ZIPIT transfers to other banks
  - Pay any account at a ZIPIT-participating bank in real time — pick the beneficiary bank, enter the account and name, amount and narration, and send
  - Choose from the ZIPIT-eligible bank list; only banks that accept ZIPIT are shown
  - Save ZIPIT beneficiaries and reuse them next time — the same picker, chip and "Pay This Beneficiary" flow as your other transfers
  - Set up recurring ZIPIT payments as a standing order
  - Upload a batch of ZIPIT payments from a CSV, using the downloadable ZIPIT sample
  - Available from bank accounts only; wallet accounts aren't offered as the source
  - Approvals, two-step codes and your bank's approval tiers work exactly as they do for other transfers
  - If a transfer needs a moment to settle, it stays "Processing" and finishes on its own once confirmed — you're never charged twice, and a failed transfer is reversed for you
  - Once confirmed, the transfer records the reference the switch gave it, so it can always be traced and reconciled
  - In the rare case a transfer can't be confirmed either way, it is flagged for back office to settle by hand rather than being left to check itself forever
- Telegraphic Transfer — send money abroad online instead of filling in the paper form at a branch
  - A guided step-by-step form captures everything the paper application asks for: who you're paying, their bank and account abroad, the amount and currency, and why you're sending it
  - Pick the beneficiary's bank from a searchable international bank directory — search by bank name, SWIFT/BIC code or country, and the SWIFT code fills in for you
  - Add an intermediary (correspondent) bank when your payment needs one, with a simple tick-box
  - Attach your supporting documents (invoice, bill of entry and the like) right on the form — at least one is required, and the system checks each file is a genuine PDF or image
  - Your usual approval steps apply before it's sent — single, dual or tiered approval depending on how your company is set up, each confirmed with a one-time code
  - Track progress in plain language on the transaction details page — "Submitted for Processing", "Action Required" (when the bank needs more from you), "Bank Approved", or "Rejected" with the reason — and read any messages the International Banking team leaves for you
  - International Banking team get a dedicated back office area to work the requests: review the form and documents, process for a supervisor's approval, ask the client for more information (including asking them to send extra documents), approve or reject with a reason, leave internal or client-visible notes, download a printable copy of the application (PDF), and download a date-range report
  - The back office queue shows each request's amount, currency and how long it has been waiting at a glance, and can be filtered by status and by date range — the same date range also scopes the downloadable report — so staff can prioritise without opening every one
  - A request opens as a key-facts summary (amount, beneficiary, how long it has been waiting) above the full detail, which is now grouped into clear sections — Request, Beneficiary, Payment, References & compliance
  - On a request, the review actions stay in view while staff scroll through the details, supporting documents are listed compactly for quick scanning, and the SWIFT code, account/IBAN and reference (including the intermediary bank and source account) each have a one-tap copy button to avoid re-keying mistakes
  - Two different people are always required to release a payment — whoever processes a request can never be the one who approves it
  - Only International Banking Officers and Supervisors can see and work telegraphic transfers; other back office staff have no access
  - The bank switches telegraphic transfers on when it is ready for them — until then the option simply isn't offered, and it can be switched back off at any time without an update

- Pay any batch with a single debit — tick "Debit source account once for total batch amount" and your statement shows one tidy line for the whole batch instead of one entry per beneficiary
  - Now available for RTGS and ZIPIT batches, not just internal transfers
  - Each payment still reaches its beneficiary on its own, under its own reference, so every one can be traced and queried individually
  - Reconciliation reports show, for every payment made this way, both its own reference and the reference of the single debit that funded it
  - Batches paid from several different source accounts are still debited entry by entry — there's no single account to take the total from
  - RTGS and ZIPIT batches are paid from a bank account, not a wallet — a wallet can still send a single RTGS payment as before

- Copy buttons on details — a one-tap copy control next to the values you most often need to reuse, so you don't have to retype them
  - Account numbers (account details), beneficiary account numbers (beneficiary details), and the reference, source account and beneficiary account on a transaction's details page
  - The telegraphic transfer review page (back office) adds copy for the SWIFT code, IBAN and intermediary bank details

### Changed
- Pop-up notifications have a cleaner, easier-to-read look — a coloured icon alongside a clear title and message, replacing the old solid colour block
- Every details page now has a clear "Back to …" link to return to its list (transactions, accounts, beneficiaries, service requests, batch payments, standing orders), so you're never stuck using the browser back button
- Action buttons that used to be plain white (Back, Download, Add Note) now carry colour so they stand out instead of blending into the page

### Fixed
- Drop-down filters no longer show your choice stuck to their own placeholder — a filter set to "Denied" read as "DeniedAll results". Affects every drop-down that has no search box, across the app
- Attention labels and buttons are now clearly legible — the old pale-amber "warning" style was hard to read on a light background; it now uses a clear orange (readable in both light and dark) everywhere it appears, including pending status badges (like "Pending Processing"), "Request Info"-style buttons and warning pop-ups
- When two approvers action the same request at the same moment, the second person now sees a clear "this request was just actioned by someone else — refresh the page" message instead of a generic error
- Amounts shown next to a currency no longer carry a stray dollar sign — a transfer in pounds now reads "GBP 150.00" instead of "GBP $150.00", on the transfer summary, transaction details, batch payment summary and back office screens alike
- "Authorize Later" can no longer be tapped while a transfer is being processed, so a payment already on its way can't also be set aside for later
- The batch type list now reads "RTGS Transfer" instead of "Rtgs Transfer"
- Signing back in returns you to the page you were on, instead of dropping you on the home page
  - If your session times out, or you're signed out because your account was used on another device, the page you were trying to reach is remembered while you sign in — including while you enter your one-time code
  - The login page now tells you what happened and that you'll pick up where you left off, rather than bouncing you back with no explanation
  - A part-finished payment is never resubmitted for you: if your session ends midway through a transfer, signing back in takes you to your pages, never to a repeat of the transfer
- Login page messages now match what actually happened — "You have been logged out successfully!" was showing in alarming error red, alongside genuine problems like a wrong password. A clean sign-out now reads as a success, a timed-out session as a calm note, being signed out by a login elsewhere as something worth noticing, and only real failures stay red

## [1.1.5] - 2026-07-05

### Changed
- Lists across the app look clearer and easier to tap on a phone
  - Each entry now sits in its own rounded, lightly raised card with a coloured edge, so one entry is easy to tell from the next
  - The main action on each card — like "View" — is now a full-width, easy-to-tap button that stands out
  - Column names read in full on the cards (for example "Source Account" instead of "Source Acc")
  - Works in both light and dark mode
- The side menu is tidier when a section only leads to one place
  - "Batch Payments" now shows as a single link, unless you also use cash requests — then it stays a menu with both
  - "Buy Airtime" now shows as a single link instead of a menu with just that one item

### Fixed
- Your account statement now reads cleanly on a phone
  - Each entry shows as a tidy card — description and amount on top, the date and running balance below, and the reference underneath — instead of a wide table you had to scroll sideways to read
  - Money out and money in are clearly marked with a "DR" or "CR" tag and a coloured edge on each card, so you can tell them apart at a glance without relying on colour alone
  - The transactions inside a batch payment now show as the same tidy cards on a phone
- The sign-in screen starts clean when you refresh it — a message like "please sign in" no longer sticks around after you refresh the page
- Empty lists and statements now show a friendly "Nothing to show yet" message with a matching picture, and the loading spinner sits centred while data is fetched

## [1.1.4] - 2026-07-03

### Changed
- The whole app is now built for phones and small screens
  - Lists — transactions, beneficiaries, standing orders, batches, service requests and more — now show each entry as a tidy, labelled card on a phone, instead of a wide table you had to scroll sideways to read
  - Account cards, the transfer and payment steps, and the verification-code screen are laid out to fit a narrow screen, with comfortably sized buttons
  - Confirmation and approval pop-ups now sit centred and fully on-screen, so their buttons are always reachable — including in landscape
  - Page banners are shorter on phones so the content you came for shows sooner
  - Success and error messages stay fully visible on a phone and now appear above any open pop-up
  - Entering a verification code on a phone brings up the number keypad and can auto-fill the code sent to you
  - Account and list pages read more clearly, with account number and type on one line, a labelled "As at" time, and a clear "Unavailable" note when a balance can't be fetched
  - Long details like reference numbers, bank names and narrations now wrap tidily on a phone instead of overlapping their labels on detail screens
  - Status and error messages on the verification and approval screens now read at a comfortable size on a phone, instead of appearing oversized
  - Back office works on a phone too — the dashboard, approval levels and client screens fit a narrow screen without sideways scrolling
- Design and feature updates now reach you straight away
  - After a new release, the app shows the latest styling and scripts immediately instead of a version your browser had cached
- Searching your transactions stays fast on large histories
  - Finding a transaction by reference, narration, beneficiary name, bank or account number keeps up even on accounts with tens of thousands of transactions

### Fixed
- Opening a transaction, batch or request that isn't yours now takes you back to your own list with a clear "not found" message, instead of a broken page
- The six verification-code boxes on airtime and bill payments now fill correctly when you paste or auto-fill the code from a text message, instead of putting every digit in the first box
- Verification codes for standing orders are now sent to you by email or text
- Standing orders that need approval on each run now go through as expected
- Batch payments now charge only the entries that were approved — rejected entries are no longer included in the amount taken
- Payments can no longer be taken twice when the system is busy
  - On a busy system where the same approved payment or batch could be picked up by more than one server at the same time, it is now processed exactly once, so the money is only ever taken once
- Money is reliably returned when a transfer can't be completed
  - When the amount has already left the source account but the deposit to the recipient doesn't go through — including when it doesn't complete at all — it is now automatically reversed back to the source account

## [1.1.3] - 2026-07-01

### Added
- Download a batch's entries before approving it, to check the account details
  - For internal batch payments uploaded with account verification, the batch details page now offers a "Download Entries (CSV)" option once the accounts have been checked
  - Each row shows the beneficiary account, the confirmed account-holder name, narration and amount, so you can validate who is being paid before you approve
  - Entries whose account could not be verified are listed too and clearly marked (e.g. "Not verified - account not found"), so you can see exactly which payments will and won't go through
  - Available to both clients and back office
- Submit many cash instructions at once as a batch
  - Upload a CSV of cash instructions (amount, narration, details) against one custodial account and one fee account, instead of capturing them one at a time
  - The whole batch goes through your usual approval set-up in a single approval — the same way Batch Payments work
  - An approver can reject individual instructions in a batch and still approve the rest — only the rejected ones are left out
  - Once approved, the Cash Management team receives a single consolidated email listing every instruction, plus one combined PDF confirmation — so nothing gets missed in a flurry of separate emails
  - Each instruction in a batch is still individually viewable, with its own reference and confirmation
  - Batch Payments and the new Batch Cash Requests now live together under a new "Batch Processing" menu
- Back office can now record branch codes for general-ledger accounts in multi-source internal batches
  - The multi-source internal transfer template has two new optional columns, source_account_branch and beneficiary_account_branch
  - Fill them in only when a row pays from or to a general-ledger account, which has no branch in its account number; leave them blank for ordinary accounts and the branch is worked out automatically
  - You can place these columns in any order in the file, and older files without them still upload as before
  - An upload is rejected up front, naming the row, if a branch code isn't one of the recognised branches

### Changed
- A more consistent, easier-to-use experience across detail and approval screens
  - Dates now read the same way everywhere (for example "23 Jun 2026 14:30"), including on transaction, transfer and RTGS detail pages and on user profiles
  - The verification code boxes now describe themselves to screen readers ("Verification code digit 1" and so on), making two-step verification easier to complete with assistive technology
  - Buttons now switch off while a request is being submitted, so a quick double-click can't send the same thing twice
  - Action buttons across the app now use the same consistent styling
- Clearer empty screens when there's nothing to show yet
  - If no accounts are available, the Accounts, Transfer and Airtime pages now show a short explanation instead of a blank list or an unusable form
- Sensitive staff actions now ask you to confirm first
  - Deactivating, activating or unlocking a user, sending a password-reset link, or unlinking an account from a client now shows a confirmation prompt — so a mis-click from the menu can't trigger them by accident
  - Applies to both the admin user pages and the back-office client-user and account pages
- Cash requests are protected by the same permission as payments
  - Starting a single cash request, or a batch of cash requests, now needs the same permission as making a payment, so only people who are allowed to start one can

### Fixed
- General-ledger batch payments no longer fail at the core banking system for a missing branch
  - Internal transfers to or from a general-ledger account were being declined with "Source and destination account branches are required" because the branch couldn't be supplied
  - Back office can now provide the branch for each side, so these settlements go through
- Downloaded CSV reports now open safely in spreadsheet apps
  - Text you enter — narrations, beneficiary names, references — that happens to look like a spreadsheet formula is now kept as plain text, so it can't run when a report is opened in Excel or Google Sheets
  - Applies everywhere reports are downloaded, including account statements, batch payment exports and telegraphic transfer reports
  - Genuine amounts are unaffected and still display exactly as before
- Buying airtime that needs two-step verification now works
  - The code you enter is now picked up correctly, so airtime purchases that require a verification code no longer fail to go through
- Mistyping a verification code no longer makes you start over
  - If you enter the wrong code when approving something, the screen now stays where it is and shows the error so you can simply re-enter the code, instead of resetting
- Names and references are shown safely in more places
  - Beneficiary names, account numbers and narrations that appear in account statements, beneficiary lists, back-office transaction history and service requests are now always displayed as plain text
- The back office "Individual Clients" page now opens properly instead of showing a blank screen
- Clearer messages when a request can't be completed
  - More screens now show a helpful explanation when something fails, instead of a blank or technical message
- Approving, rejecting or cancelling a service request is easier to retry
  - If one of these actions doesn't go through, the buttons stay available so you can try again rather than being left with nothing to click
- Account balances now show a single, correct currency
  - Balances and account details no longer show a mixed symbol like "$1,234.56 ZWG" — they now read as, for example, "ZWG 1,234.56"
- The "Email Us" link on the Get In Touch page now opens the correct support address
- Polish across the app
  - The "Download Reports" button on batch details opens its menu when you click the label, not just the small arrow
  - Pop-up-blocked downloads now show an in-app message instead of a plain browser pop-up
  - Empty lists show a friendly "Nothing to show yet" message
  - Smaller tidy-ups: correct menu highlighting for Users and Roles, search boxes that fit on small screens, clearer wording, and consistent icons and button styles

## [1.1.2] - 2026-06-22

### Added
- Back office dashboard now shows the day's exchange rates as a table
  - Rates are laid out in a clear grid instead of inline text, so currencies are easier to scan at a glance

### Changed
- Stronger approval security across every approval type
  - Two-step verification and the "you can't approve your own request" rule are now checked before an approval is recorded, not after
  - An approval that is interrupted or fails verification now leaves no trace, rather than occasionally leaving a request looking approved but stuck. This builds on the 1.1.1 fix that stopped such incomplete attempts from blocking approvers
  - Simple, self-service actions you perform for yourself are unaffected
- Tighter controls on administrative actions
  - Admin and back office management actions now run only through their intended, properly scoped screens
  - Pausing or resuming a standing order is now limited to the person who created it
  - Information you enter (beneficiary names, narrations, references) is now safely displayed everywhere it appears in lists

### Fixed
- Back office user updates no longer fail with a false "username already exists" message
  - Updating a user's department or details could previously be rejected as a duplicate even when nothing actually clashed
- You can now save the same account as a beneficiary in more than one currency
  - Saving an account you had already saved under a different currency is no longer blocked as a duplicate
- Password resets now behave correctly
  - An invalid or expired reset link shows a clear message instead of a confusing one, and a successful reset reliably signs you in with your new password
- Activating or deactivating a user from the admin screen now works reliably
- Clearer messages when an admin action cannot be completed, instead of a generic failure
- Standing order and transaction emails send reliably
  - Standing-order completion notices and scheduled-payment confirmations no longer fail to send in the background
  - Failed transactions are retried the correct number of times instead of giving up too early
- Behind-the-scenes reliability and performance improvements
  - A broad service review hardened approvals, batch processing, reporting and startup, so records are processed once, in the right order, and are never rejected when the system updates itself on startup
- Approval emails for back office transfers now go only to the right team
  - A transfer raised by one department was emailing every back office approver, including people on other teams who couldn't action it anyway
  - Notifications now reach only approvers in the same department as the person who raised the transfer, alongside administrators and system support who oversee every team
  - When department separation is switched off, everyone who can approve is notified as before
- Batch payments now email approvers when one is waiting for approval
  - Previously a batch payment was submitted silently — approvers were never told, so batches could sit unactioned until someone happened to look
  - Approvers now receive an email showing the total amount, number of payments, reference and who raised it, just like single transfers
  - Back office notifications respect departments the same way: only approvers on the raising team (plus administrators and system support) are emailed


## [1.1.1] - 2026-06-18

### Added
- Departments for back office staff — keep each team's work to themselves
  - Admin can create, rename, activate or retire departments (for example Retail, Operations, Finance) from a new Departments screen, and assign each back office user to one from their profile page
  - Once someone belongs to a department, their transaction and batch payment lists show only their own team's work — another team's items, and the pages, reports and downloads behind them, are out of reach
  - Approvals stay within the team: a request can only be approved by someone in the same department as the person who submitted it — on top of the existing rule that the submitter can never approve their own request
  - Cross-team staff (administrators and system support) belong to no department and continue to see and act on everything, so nothing is hidden from oversight
  - A master switch lets support turn department separation off in an emergency without unpicking everyone's assignments
  - Leaving a teller or operations user without a department gives them sight of every team's work, so each of those staff should be assigned a department for the separation to take effect

### Fixed
- Approvals no longer get stuck on "partially approved" after everyone has approved
  - If an earlier approval didn't fully go through (for example a verification step that was interrupted), that incomplete attempt was quietly blocking the same person from approving again — while never counting towards finalising the request, so payments could sit waiting indefinitely
  - An incomplete attempt is now ignored: the approver can simply approve again, and once the required approvals are in, the request finalises as expected
  - Requests already stuck in this state clear themselves as soon as the blocked approver approves again — no manual cleanup needed
- Automatic startup updates now keep values from earlier versions of the system that are still in use, so existing records are never rejected when the system starts


## [1.1.0] - 2026-06-17

### Added
- Custom roles for back office staff — build exactly the access each person needs instead of picking from fixed job titles
  - Admin can create, rename and delete roles from a new Roles screen, ticking the precise permissions each role grants — grouped by area (Corporates, Transfers, Batch Payments, RTGS Review, ZIMRA, Approval Levels, System Settings, Users, Roles)
  - Every area separates "can view" from "can act", so you can grant someone sight of a screen without the power to change anything on it
  - A ready-made read-only Auditor role lets compliance or audit staff sign in and see every back office area without being able to touch anything
  - The familiar job titles (Teller, Teller Supervisor, Operations Officer, Operations Supervisor, System Support, System Support Supervisor) come built in with the access they have today — nobody's permissions change on upgrade, and existing staff are moved over automatically
  - Built-in role names are fixed (support procedures refer to them) but what they grant can be tuned at any time; renaming or retiring a custom role never needs a software release
  - Assign one or several roles to a back office user when creating them, or change an existing user's roles from their profile page — changes apply the next time that person signs in
  - Approving and rejecting remains protected: the person who submitted a request still can never approve it, and approvals still require the second-factor code
- Staff profile page now lists exactly what your sign-in lets you do, in plain language

- Back office home dashboard — staff now land on a live overview page instead of the client welcome screen
  - A status strip at the top gives a single verdict on the day: all clear, or a count of things needing attention, with shortcut chips that take you straight to each one
  - Live cards show the RTGS queue awaiting review, batch payments in flight, recent transaction activity, and the number of corporate clients — each card only appears if your role can work that queue
  - Today's exchange rates are shown at a glance with buy, mid and sell columns
  - Quick action tiles jump to the pages you use most — you only see tiles for pages you have access to
  - Numbers refresh automatically every minute while the page is open
  - If one of the data sources is briefly unavailable, only that card shows a notice — the rest of the dashboard keeps working
- Back office staff can now reach Exchange Rates from their sidebar — previously the link only appeared for clients
- Standing Orders — set up a recurring monthly payment once and the system runs it for you
  - Available for Internal transfers and RTGS transfers, up to 12 months or 12 occurrences per schedule
  - Pick the day of the month (capped at the 28th to handle February cleanly), the amount, and the source + beneficiary accounts
  - Choose between two approval models when you set it up: approve the recurring mandate once upfront, OR review every monthly payment as it happens
  - Apply an IMT Tax Waiver at setup if your standing order qualifies — the chosen reason carries through to every monthly payment
  - The wizard guides you step-by-step: a "What to expect" summary tells you which day of the month payments will run on, the retry-and-auto-pause rules, and reminds you that you can change your mind at any time
  - Start date is restricted to the next business day or later — past dates and weekends aren't selectable
  - You explicitly choose how the schedule ends — by a fixed end date or by a number of payments — before either input appears
  - Beneficiary fields and Amount/Narration follow the same layout as the RTGS transfer form, so the experience matches what you already know
  - Pause, resume or cancel a standing order at any time from your Online Banking profile
  - Each successful payment generates the same confirmation email + PDF you'd get for a one-off transfer
  - If a payment fails, the system retries on the next business day. After 3 consecutive failed payments the standing order is paused automatically and you're notified by email
  - Search the standing-orders list by beneficiary name, beneficiary bank, beneficiary account, or narration
  - Back office staff can view all standing orders for any corporate client (read-only — clients retain full control over their own mandates)
  - On the transaction list, payments that came from a standing order are tagged with a "Standing Order" badge so you can spot them at a glance
  - On a transaction's details page, a "View Standing Order" button takes you to the schedule that produced it
  - Source account numbers on the standing-order screens are masked the same way they are on regular transactions
- Tiered approvals — payments are routed to the right level of approver based on the amount, mirroring how organisations delegate spending authority
  - Back office can set up one to five authority levels for a corporate client from a new "Approval Authority Levels" tab — each level has a name, its members, the number of approvals it needs, and a maximum amount per currency (USD and ZWG)
  - Each user holds exactly one authority level
  - A payment automatically goes to the level matching its amount and needs that level's number of approvals — approvers from higher levels can also sign it off, so a director can approve anything a supervisor can
  - Amounts above the highest level's limit are not accepted — nothing can be submitted that no level is able to sign off
  - Requests without an amount, like adding a beneficiary, go to the first level
  - Standing orders are routed by the monthly payment amount, and batch payments by their total value — batches are approved or rejected as a whole
  - Approvers see a progress tracker on the request details page showing the authority level the request needs, who can approve it, and who already has
  - The person who submitted a request can never approve it, and each person can only approve once
  - You can still cancel your own request at any point before it is fully approved
  - Changes to a client's authority levels don't affect requests already awaiting approval — those finish under the rules in place when they were submitted
  - Users can't be deleted while an authority level still depends on them to meet its required number of approvals
  - Every change to a client's authority levels is recorded in a change history shown on the client's page, and a PDF summary of the full setup can be downloaded at any time

### Changed
- Any back office approver with the right permission can now approve a transfer or batch regardless of which teller or officer captured it (previously teller work could only be approved by teller supervisors, and operations work by operations supervisors) — routing approvals to specific teams returns as part of an upcoming teams feature
- Beneficiaries list now shows account number and currency together in a single column
- Beneficiary creation form: the Bank field appears immediately after Beneficiary Type for RTGS, matching the RTGS transfer flow
- Amount fields on the transfer, payment and service-request forms now show the currency right inside the box, so you can see what you're entering at a glance
- A username freed up by removing a back office user can now be reused when creating a new user
- Approving a payment no longer makes other approvers wait while the bank processes it
  - A payment being sent to the bank now shows a "Processing" badge, and it can't be approved or cancelled again while in flight
  - If the system is interrupted mid-payment, the payment stays visible as "Processing" for back office to review instead of disappearing
- Upgrades that introduce new permissions, approval levels, payment types or statuses now take effect on their own when the system starts
  - The system keeps its own list of allowed values in step as it starts up, so the team no longer has to run a manual setup step during upgrades for each new value
  - Removes a class of upgrade problems where a missed or out-of-order manual step could stop the system from starting or reject a valid new value

### Fixed
- Payments needing two approvers now always require each approver to pass their own security-code check before the payment can be released — a mistyped code can no longer leave a half-completed approval that lets the payment through on a single check
- Opening Online Banking in a second browser tab no longer signs you out of the first
- Beneficiary Type dropdown no longer goes blank when the create modal is dismissed by clicking outside and reopened
- Beneficiary names and payment narrations now always display as plain text in the standing-orders and batch-transaction lists, even if they contain unusual characters
- Account statements can now only be downloaded by the client who requested them
- Failed balance enquiries now show the reason for the failure instead of a blank message
- The user count on the admin dashboard now updates immediately after a user is added or removed


## [1.0.9] - 2026-04-22

### Added
- Back office can now specify the source branch for RTGS and batch payments
  - A new toggle on the RTGS transfer form and the batch payments form lets the clerk choose the branch the transaction should be processed in
  - Useful when transacting from a general ledger account on behalf of a specific branch
  - The selected branch is shown on the transaction and batch details pages for approver review
  - The list of available branches is managed in System Settings under the `BRANCH_CODES` setting
- Monthly payroll report now sent automatically on the 1st of each month
  - Recipients receive a CSV extract of every payroll transaction from the previous month
  - Sent at 7:00 AM to the existing payroll report distribution list
  - Complements the existing daily payroll extract

### Changed
- RTGS cut-off time moved from 12:00 PM to 12:10 PM
  - Above-limit transactions received close to cut-off now have extra time to be actioned before being sent to Trustlink
- RTGS reports now sent three times on weekdays — at 8:00 AM, 10:00 AM, and 12:15 PM
  - Each report shows every RTGS transaction processed since the previous weekday's 12:10 PM cut-off, up to the time the report is sent
  - The 12:15 PM report is the full picture for the day, after the cut-off has passed
  - Gives the RTGS team visibility on float positions through the morning instead of only after cut-off
  - Recipient list is unchanged
- Batch payments now process noticeably faster
  - Each batch cycle uses a dedicated pool of workers sized for throughput
  - RTGS bank details are fetched once per cycle instead of once per payment
  - Large batches complete sooner with less load on supporting services
- ZIMRA registration in back office now supports multiple accounts of the same currency per client
  - Previously only one account per currency could be registered
- ZIMRA payment options on the client sidebar are temporarily hidden while end-to-end testing wraps up
  - Back office ZIMRA registration and payment functions remain fully available
  - Client-side Domestic Tax and Customs Duty options will return once testing is complete

### Fixed
- Approved batch payments now recover automatically if processing stalls
  - Previously, a rare background sync issue could leave an approved batch showing "Pending" while the individual payments never moved forward
  - The system now re-checks approved batches on each cycle and nudges any stalled payments back into the processing queue
  - Applies to both bulk debit batches and individual-debit batches
  - No action required from initiators or approvers — stuck batches heal within seconds
- Payment confirmation emails now reliably include the confirmation PDF
  - Fixed a rare error during report generation that could prevent the PDF from being attached
  - Initiators and approvers receive the email with the attached confirmation every time a payment completes
- Proof-of-payment PDFs now align the beneficiary name correctly
  - Previously "Beneficiary Name" could appear slightly offset from the rows above and below it
  - ZIMRA taxpayer proofs and standard beneficiary proofs both render in line
- Wallet-to-bank transfers now route correctly to the receiving bank
  - Uses the destination bank's identifier instead of a suspense account for the debit leg


## [1.0.7] - 2026-03-26

### Added
- Buy airtime directly from your bank account
  - Purchase Econet and NetOne airtime from the Payments page
  - Buy for yourself or send to any mobile number
  - Choose from available airtime bundles
- Home page now shows helpful tips and feature announcements
  - A new notice is displayed each time you visit the home page
  - Stay informed about the latest features available to you
- Back office can now upload batch payments with multiple source accounts
  - Toggle "Use multiple source accounts" when uploading a batch file
  - Each row in the CSV specifies its own source account
  - Source accounts are validated before processing begins
  - Download sample CSV templates for both internal and RTGS multi-source formats
  - View the source account for each transaction in the batch details table
  - Reports include source account details for multi-source batches
  - Failed payment extracts include source accounts so they can be re-uploaded
  - Single source account batches continue to work exactly as before

### Changed
- Service Requests menu now only appears for profiles with eligible custodial accounts
  - Profiles without custodial accounts no longer see the menu option
- Bank-to-wallet transfers now include the sender's name for easier identification
- RTGS bank list now loads faster thanks to improved caching
- Beneficiary filters updated for easier searching on both client and back office pages

### Fixed
- Payment confirmation emails now reach everyone involved in the transaction
  - The person who initiated the payment receives the confirmation with proof of payment attached
  - Approvers are copied on the email so they have a record too
  - Previously only the final approver received the confirmation
- The app runs more reliably


## [1.0.6] - 2026-02-23

### Added
- Service Requests for custodial account cash instructions
  - Submit cash instruction requests from the Service Requests page
  - Select a custodial account, fee account, amount, and add instructions
  - Optionally add email addresses to be notified when the request is approved
  - Requests go through your company's approval process (same as transfers)
  - Approvers receive email notification when a new request needs attention
  - Once fully approved, the request is submitted for processing with a confirmation email and PDF attachment
  - Download a confirmation PDF from the request details page after approval
  - Cancel your own pending requests at any time
  - Search requests by narration or reference number
  - The Service Requests menu option is only visible to profiles that have at least one custodial account
  - Profiles without eligible accounts will not see the Service Requests option in the sidebar

- Save and reuse beneficiary details for future transfers
  - Create beneficiaries for internal (InnBucks) and external (RTGS) accounts
  - Choose a currency (USD or ZWG) when adding a beneficiary
  - Beneficiaries go through your company's approval process before they can be used
  - Search your saved beneficiaries by name, account, or bank when making a transfer
    - Your most recently used beneficiaries appear first
    - Use keyboard arrow keys and Enter to quickly select a beneficiary
    - Source account currency automatically filters to matching beneficiaries
  - Pay a beneficiary directly from their details page with the "Pay This Beneficiary" button
  - Or continue entering details manually — saved beneficiaries are optional
  - Save a beneficiary directly from the transfer form with the "Save as beneficiary" option
  - View, cancel, or archive beneficiaries from the new Beneficiaries page
  - Back office can view client beneficiaries for support and audit purposes

- RTGS Straight-Through Processing (STP) controls
  - Back office can review RTGS transactions before they are sent
  - Flag specific customers to require manual approval for all their RTGS transfers
  - Set amount thresholds per currency - transfers above the limit need review
  - View pending reviews at Back Office → RTGS Transactions
  - Approve to send, or reject with a reason
  - Email notifications alert the team when transactions need attention
  - Download filtered transaction reports as a ZIP file with separate CSVs per currency
  - View transaction details with STP status and download payment confirmation
  - Daily RTGS reports now generate faster with correct account holder names
  - Login and error pages now display correctly regardless of theme settings
  - Feature is off by default until thresholds are configured

- System Settings management for administrators (Admin → System Settings)
  - View and manage system-wide configuration settings
  - Search settings by key name
  - Create new settings with optional JSON validation
  - Edit existing settings with formatted JSON display
  - Enable or disable individual settings without deleting them
  - Disabled settings are ignored by the system (e.g., disabled thresholds won't apply)

### Fixed
- Transfers and service requests now reject zero amounts
  - Previously "0" or "0.00" could pass form validation
- Error messages now display clearly when something goes wrong
  - No more confusing technical pages appearing in pop-ups
  - Helpful messages guide you on what to do next
- Toast notifications now handle missing elements gracefully
  - No more page errors when toast element is not present
- Password requirements now visible before you start typing
  - See what's needed upfront instead of after an error
- Password field label now correctly linked to password input
  - Screen readers properly announce "Password" when focused
- Dark theme color now displays correctly
  - Fixed missing # in hex color value across all pages
- Dark mode now stays on when you navigate between pages
  - Your theme choice is remembered as you use the app
  - Error pages now also respect your dark mode preference

### Changed
- Improved accessibility for screen reader users
  - Password visibility toggles now keyboard accessible
  - Decorative images no longer announced by screen readers
  - Password label correctly linked to input field

### Removed
- Unused "remember me" feature configuration
  - Cleaned up settings that were never active

### Security
- Cancelling a request now fully closes it for approvers too
  - Previously, an approver with the page already open could still approve a cancelled request
  - Cancellation now immediately invalidates the approval action across all request types (transfers, batches, service requests, beneficiaries)
- Fixed potential security issue in notification messages
  - Messages now display safely without executing code
- Fixed potential security issue in user name displays
- Fixed potential security issue in currency displays
- Fixed potential security issue in exchange rate displays




## [1.0.5] - 2026-01-30

### Added
- Faster loading for large lists with search and pagination
  - Transactions list loads faster with search capability
  - Batch payments list loads faster with search capability
  - Corporate clients list (back office) loads faster with search capability
- Weekly usage report showing private banking customer activity
  - Track registration dates, last logins, and recent transactions
  - Automatic email delivery every Monday morning
- Back office can now update corporate user usernames
  - Correct username typos that prevent users from logging in
  - User receives email notification when their username changes
- Back office can now permanently remove corporate users
  - Remove users who have left the company from the user list
  - Transaction history is preserved for record-keeping
  - Staff cannot delete their own account
- Back office can now unlink accounts from corporate clients
  - Remove account links when no longer needed
  - Account history is preserved for record-keeping
- Back office staff can now process batch payments for walk-in customers
  - Validate any bank account before uploading batch file
  - Same features as client batch payments (internal transfers, RTGS)
  - Tellers initiate, Supervisors approve
  - View individual transactions and reject specific entries as needed
  - Download summary, detailed, and failed payment reports
- Users can change their password from the profile page
  - Verify current password before allowing change
  - Password policy enforced (8-30 characters, mixed case, numbers, special characters)
  - Stay logged in after password change with success notification
- Monthly transaction summary report delivered on the 1st of each month
- Back office can now edit corporate user contact details
  - Update first name, last name, email, and mobile number
  - Changes are tracked for audit purposes
  - Username remains protected and cannot be changed
- Back office can now manage corporate user permissions
  - Toggle individual permissions on or off
  - View Transactions is automatically enabled when Initiate or Approve is selected
- Back office can activate, deactivate, and reset passwords from the user detail page
  - Previously only available from the users list
- Back office can now edit corporate client settings from a new "Details" tab
  - Update company name, email, authorization level, and two-factor authentication
  - Activate or deactivate clients directly from the details page
  - All changes are logged with the staff member's name for audit tracking

### Changed
- Improve SWIFT message delivery reliability
- Adjust SWIFT notification scheduling
- Update batch payments UI ordering for consistency
- Streamline corporate users list for easier navigation
  - Click "View" to access all user actions on the detail page
  - Activate, deactivate, reset password, and delete options available in one place
- Simplify back office navigation to match client side structure
  - Separate "Transfers" dropdown for RTGS transfers
  - Standalone "Transactions" and "Batch Payments" menu items
- Report email recipients can now be configured per environment

### Fixed
- Resolve SWIFT message timing issues
- Sessions now stay active while you are using the application
- Form errors now display correctly when submitting incomplete information
  - Error messages appear next to the fields that need attention
  - Forms clear properly when closing and reopening
- Individual entries rejected within a batch now stay rejected when the batch is approved
- Batch payments using bulk debit now process correctly after approval
  - Previously, approved batch entries would remain stuck waiting for processing
- Batches pending verification can now be cancelled
  - Allows users to cancel batch uploads before verification completes
- Batch rejection now properly handles entries still being verified
  - Ensures all pending entries are rejected when a batch is declined

### Security
- Stronger password protection
- Better session security
- Improved login security to prevent account discovery
- Verification codes no longer appear in system logs
- Better protection against unauthorized requests
- More accurate device tracking for security logs




## [1.0.4] - 2025-11-29

### Added
- Automatic reversal of failed transactions
  - Detect failed payments and reverse the original debit
  - Group multiple reversals for efficient processing
  - Retry up to 25 times before stopping
- Tax waiver option for payroll batches
- Success and failure counts for batch payments

### Changed
- Improve transaction processing speed
- Improve error handling in background jobs




## [1.0.3] - 2025-09-23

### Added
- Daily RTGS report with separate USD and ZWG summaries
  - Automatic email delivery at 12:05 PM on weekdays
- Daily reconciliation report with all processed transactions
- Daily payroll transaction summary sent at 6:05 AM

### Changed
- Reports only generate in production environment




## [1.0.2] - 2025-08-07

### Added
- Multi-level approval system based on company settings
  - Simple: Transactions process immediately
  - Basic: One approver required
  - Extended: Two approvers required
  - One-time code required for each approval step
  - Full audit trail of all approvals
- Batch payments via CSV upload
  - Upload up to 1000 transactions at once
  - Support for internal transfers and RTGS payments
  - Choose single debit for all payments or separate debits
  - Preview and validate before processing

### Changed
- More detailed transaction status updates
- Improve email notifications for pending approvals




## [1.0.1] - 2025-07-17

### Added
- Two-factor authentication for sensitive actions
  - Receive 6-digit code via email or SMS
  - Codes expire automatically for security
  - Request new code if needed
  - Account locks after too many wrong attempts
- Multiple transfer options
  - RTGS: Send to other banks in real-time
  - Internal: Move money between InnBucks wallets
  - Own Account: Transfer between your accounts
  - Wallet to Bank: Send from wallet to bank account
  - Bank to Wallet: Send from bank to wallet
- Faster page loads through data caching
  - Exchange rates refresh every 32 minutes
  - Bank list refreshes every 12 hours

### Fixed
- Improve session security
- Better handling of multiple login sessions




## [1.0.0] - 2025-03-11

### Added
- Initial release of online banking platform
- Secure login with account lockout after 3 failed attempts
- User roles: Client, Admin, and Back Office
- Single transaction creation with recipient validation
- Dashboard with account balances and transaction history
- Statement downloads




[Unreleased]: https://github.com/innbucks/online-banking/compare/1.3.2...HEAD
[1.3.2]: https://github.com/innbucks/online-banking/compare/1.3.1...1.3.2
[1.3.1]: https://github.com/innbucks/online-banking/compare/1.3.0...1.3.1
[1.3.0]: https://github.com/innbucks/online-banking/compare/1.2.9...1.3.0
[1.2.9]: https://github.com/innbucks/online-banking/compare/1.2.8...1.2.9
[1.2.8]: https://github.com/innbucks/online-banking/compare/1.2.7...1.2.8
[1.2.7]: https://github.com/innbucks/online-banking/compare/1.2.6...1.2.7
[1.2.6]: https://github.com/innbucks/online-banking/compare/1.2.5...1.2.6
[1.2.5]: https://github.com/innbucks/online-banking/compare/1.2.4...1.2.5
[1.2.4]: https://github.com/innbucks/online-banking/compare/1.2.3...1.2.4
[1.2.3]: https://github.com/innbucks/online-banking/compare/1.2.2...1.2.3
[1.2.2]: https://github.com/innbucks/online-banking/compare/1.2.1...1.2.2
[1.2.1]: https://github.com/innbucks/online-banking/compare/1.2.0...1.2.1
[1.2.0]: https://github.com/innbucks/online-banking/compare/1.1.9...1.2.0
[1.1.9]: https://github.com/innbucks/online-banking/compare/1.1.8...1.1.9
[1.1.8]: https://github.com/innbucks/online-banking/compare/1.1.7...1.1.8
[1.1.7]: https://github.com/innbucks/online-banking/compare/1.1.6...1.1.7
[1.1.6]: https://github.com/innbucks/online-banking/compare/1.1.5...1.1.6
[1.1.5]: https://github.com/innbucks/online-banking/compare/1.1.4...1.1.5
[1.1.4]: https://github.com/innbucks/online-banking/compare/1.1.3...1.1.4
[1.1.3]: https://github.com/innbucks/online-banking/compare/1.1.2...1.1.3
[1.1.2]: https://github.com/innbucks/online-banking/compare/1.1.1...1.1.2
[1.1.1]: https://github.com/innbucks/online-banking/compare/1.1.0...1.1.1
[1.1.0]: https://github.com/innbucks/online-banking/compare/1.0.9...1.1.0
[1.0.9]: https://github.com/innbucks/online-banking/compare/1.0.7...1.0.9
[1.0.7]: https://github.com/innbucks/online-banking/compare/1.0.6...1.0.7
[1.0.6]: https://github.com/innbucks/online-banking/compare/1.0.5...1.0.6
[1.0.5]: https://github.com/innbucks/online-banking/compare/1.0.4...1.0.5
[1.0.4]: https://github.com/innbucks/online-banking/compare/1.0.3...1.0.4
[1.0.3]: https://github.com/innbucks/online-banking/compare/1.0.2...1.0.3
[1.0.2]: https://github.com/innbucks/online-banking/compare/1.0.1...1.0.2
[1.0.1]: https://github.com/innbucks/online-banking/compare/1.0.0...1.0.1
[1.0.0]: https://github.com/innbucks/online-banking/releases/tag/1.0.0
