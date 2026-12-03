package zw.co.innbucks.online.banking.domain.enums;

import static zw.co.innbucks.online.banking.domain.enums.AuditCategory.ACCOUNT;
import static zw.co.innbucks.online.banking.domain.enums.AuditCategory.AUTHENTICATION;
import static zw.co.innbucks.online.banking.domain.enums.AuditCategory.AUTHORIZATION;
import static zw.co.innbucks.online.banking.domain.enums.AuditCategory.BENEFICIARY;
import static zw.co.innbucks.online.banking.domain.enums.AuditCategory.SESSION;
import static zw.co.innbucks.online.banking.domain.enums.AuditCategory.SYSTEM;
import static zw.co.innbucks.online.banking.domain.enums.AuditCategory.TRANSACTION;
import static zw.co.innbucks.online.banking.domain.enums.AuditCategory.USER_MANAGEMENT;

/**
 * Every action the audit trail records. Each value carries its {@link AuditCategory}, so a
 * publisher never has to pass the two separately and they cannot drift apart.
 *
 * The database stores these names in audit_logs.action. The production table is created by
 * deploy SQL WITHOUT an enum CHECK constraint (deliberate — new values must not need a DDL
 * change). On a dev database where Hibernate created the table itself, ddl-auto adds a CHECK
 * that new values will violate: drop the dev table and re-run docs/db/audit-trail.sql.
 *
 * Domains that shipped after the first cut (standing orders, service requests, telegraphic
 * transfers, departments, approval tiers) get their actions in a later phase. Approval-tier
 * changes already persist to ApprovalTierAuditLog — do not double-audit them.
 */
public enum AuditAction {

	// ----- authentication -----
	LOGIN_SUCCESS(AUTHENTICATION),
	LOGIN_FAILED(AUTHENTICATION),
	LOGOUT(AUTHENTICATION),
	MFA_REQUESTED(AUTHENTICATION),
	MFA_VALIDATED(AUTHENTICATION),
	MFA_FAILED(AUTHENTICATION),
	PASSWORD_CHANGED(AUTHENTICATION),
	PASSWORD_RESET_REQUESTED(AUTHENTICATION),
	PASSWORD_RESET_COMPLETED(AUTHENTICATION),
	ACCOUNT_LOCKED(AUTHENTICATION),
	ACCOUNT_UNLOCKED(AUTHENTICATION),

	// ----- authorization -----
	ACCESS_DENIED(AUTHORIZATION),

	// ----- session -----
	SESSION_CREATED(SESSION),
	SESSION_DESTROYED(SESSION),
	SESSION_EXPIRED(SESSION),
	CONCURRENT_SESSION_TERMINATED(SESSION),
	/**
	 * A multi-profile user swapped the session's active profile. Every record after it carries the NEW
	 * participant, so these events are what stitch a multi-profile session back into one timeline.
	 */
	PROFILE_SWITCHED(SESSION),

	// ----- user management -----
	USER_CREATED(USER_MANAGEMENT),
	USER_UPDATED(USER_MANAGEMENT),
	USER_ENABLED(USER_MANAGEMENT),
	USER_DISABLED(USER_MANAGEMENT),
	USER_DELETED(USER_MANAGEMENT),
	ROLE_ASSIGNED(USER_MANAGEMENT),
	ROLE_REVOKED(USER_MANAGEMENT),
	/** A client profile created by back office — individuals, and corporates onboarded from a file. The
	 *  login an individual is created with is recorded separately as USER_CREATED. */
	CLIENT_ONBOARDED(USER_MANAGEMENT),
	/** The accounts back office linked to a client it onboarded from a file — which accounts its users
	 *  can now see and pay from. */
	CLIENT_ACCOUNTS_LINKED(USER_MANAGEMENT),
	/** A row of an approved onboarding file that could not be applied (rolled back), and why. */
	BULK_ONBOARDING_ROW_FAILED(USER_MANAGEMENT),
	/** An onboarding file checked: every account in it was looked up at the bank, so holder names and
	 *  mobile numbers were read in bulk. Recorded with the counts. */
	BULK_ONBOARDING_FILE_CHECKED(USER_MANAGEMENT),
	/** A corporate profile converted to an individual (retail) profile — changes who can move the
	 *  client's money and how it is approved, so it belongs beside onboarding. */
	CORPORATE_CONVERTED_TO_INDIVIDUAL(USER_MANAGEMENT),
	/** An individual (retail) profile permanently deleted — its single login and the profile itself.
	 *  The inverse of onboarding; recorded so "who removed this client" is answerable. */
	INDIVIDUAL_PROFILE_DELETED(USER_MANAGEMENT),

	// ----- multi-profile access -----
	// Who can act at which profile, and with what mandate. Granting a user access to a second
	// profile is a change to who can move that profile's money — it belongs beside USER_CREATED.
	PROFILE_ACCESS_GRANTED(USER_MANAGEMENT),
	PROFILE_ACCESS_REMOVED(USER_MANAGEMENT),
	PROFILE_ACCESS_SUSPENDED(USER_MANAGEMENT),
	PROFILE_ACCESS_RESTORED(USER_MANAGEMENT),
	PROFILE_ACCESS_CHANGED(USER_MANAGEMENT),

	// ----- transactions -----
	TRANSACTION_INITIATED(TRANSACTION),
	TRANSACTION_APPROVED(TRANSACTION),
	TRANSACTION_REJECTED(TRANSACTION),
	TRANSACTION_VERIFIED(TRANSACTION),
	TRANSACTION_CANCELLED(TRANSACTION),
	TRANSACTION_COMPLETED(TRANSACTION),
	TRANSACTION_FAILED(TRANSACTION),
	// Back office settling, by hand, a bank<->wallet transfer whose wallet leg had no known outcome. The
	// transfer's own COMPLETED/FAILED record is written by the settle; this one says who decided, and why.
	WALLET_OUTCOME_SETTLED(TRANSACTION),
	// What becomes of the money a FAILED payment had already taken — the first leg of a bank<->wallet transfer,
	// a batch entry's share of its batch's debit. All four are about the PAYMENT (resource Transaction, its id),
	// so that a payment's own trail says whether its money came back (audit/RefundAudit):
	//   _QUEUED         the system queued its refund: a reversal row is waiting to be sent
	//   _NOT_AUTOMATIC  nothing gives it back by itself; it is back office's, and the reason says what to check
	//   _COMPLETED      the queued refund was made
	//   _FAILED         the queued refund ended and was not seen to give the money back; the reason says what
	//                   to check before anything is refunded by hand
	TRANSACTION_REFUND_QUEUED(TRANSACTION),
	TRANSACTION_REFUND_NOT_AUTOMATIC(TRANSACTION),
	TRANSACTION_REFUND_COMPLETED(TRANSACTION),
	TRANSACTION_REFUND_FAILED(TRANSACTION),

	// ----- batches -----
	BATCH_UPLOADED(TRANSACTION),
	BATCH_APPROVED(TRANSACTION),
	BATCH_REJECTED(TRANSACTION),
	BATCH_VERIFIED(TRANSACTION),
	BATCH_CANCELLED(TRANSACTION),
	BATCH_PROCESSED(TRANSACTION),
	BATCH_FAILED(TRANSACTION),

	// ----- beneficiaries -----
	BENEFICIARY_CREATED(BENEFICIARY),
	BENEFICIARY_UPDATED(BENEFICIARY),
	BENEFICIARY_APPROVED(BENEFICIARY),
	BENEFICIARY_VERIFIED(BENEFICIARY),
	BENEFICIARY_REJECTED(BENEFICIARY),
	BENEFICIARY_DELETED(BENEFICIARY),

	// ----- standing orders -----
	STANDING_ORDER_INITIATED(TRANSACTION),
	STANDING_ORDER_APPROVED(TRANSACTION),
	STANDING_ORDER_VERIFIED(TRANSACTION),
	STANDING_ORDER_REJECTED(TRANSACTION),
	STANDING_ORDER_CANCELLED(TRANSACTION),

	// ----- invoice discounting -----
	// The client's own approval leg (INITIATED → APPROVED/VERIFIED/REJECTED/CANCELLED) mirrors every
	// other approvable resource. What follows it is unique to this feature: the BANK_* leg is the
	// bank's own review of an invoice its client has already approved, and DISBURSED is the only
	// point at which money actually leaves — so each is recorded on its own.
	INVOICE_DISCOUNTING_INITIATED(TRANSACTION),
	INVOICE_DISCOUNTING_APPROVED(TRANSACTION),
	INVOICE_DISCOUNTING_VERIFIED(TRANSACTION),
	INVOICE_DISCOUNTING_REJECTED(TRANSACTION),
	INVOICE_DISCOUNTING_CANCELLED(TRANSACTION),
	// The debtor's (anchor's) confirmation leg, between the supplier's approval and the bank's review.
	// REQUESTED is published by the service when the leg opens (or is refused by the debtor's approval
	// rules); the three decisions are audited centrally by ApprovalDelegator via ApprovalAuditActions.
	INVOICE_DISCOUNTING_DEBTOR_CONFIRMATION_REQUESTED(TRANSACTION),
	INVOICE_DISCOUNTING_DEBTOR_CONFIRMED(TRANSACTION),
	INVOICE_DISCOUNTING_DEBTOR_VERIFIED(TRANSACTION),
	INVOICE_DISCOUNTING_DEBTOR_DECLINED(TRANSACTION),
	INVOICE_DISCOUNTING_BANK_REVIEWED(TRANSACTION),
	INVOICE_DISCOUNTING_BANK_APPROVED(TRANSACTION),
	INVOICE_DISCOUNTING_BANK_REJECTED(TRANSACTION),
	INVOICE_DISCOUNTING_HELD(TRANSACTION),
	INVOICE_DISCOUNTING_HOLD_RELEASED(TRANSACTION),
	INVOICE_DISCOUNTING_DISBURSED(TRANSACTION),
	INVOICE_DISCOUNTING_DISBURSEMENT_FAILED(TRANSACTION),
	INVOICE_DISCOUNTING_DISBURSEMENT_RETRY_REQUESTED(TRANSACTION),
	INVOICE_DISCOUNTING_EXPORTED(TRANSACTION),
	/** The bank's supplier/debtor enablement or credit-limit configuration for a client changed —
	 *  it changes who may borrow and how much, so the change itself must leave a record. */
	INVOICE_DISCOUNTING_CONFIG_CHANGED(SYSTEM),
	/** A supplier joined or left an anchor's approved supplier list. The list gates which supplier may
	 *  draw against which debtor, so a change to it is a change to who may borrow — recorded like the
	 *  facility configuration above. */
	INVOICE_DISCOUNTING_ANCHOR_SUPPLIER_ADDED(SYSTEM),
	INVOICE_DISCOUNTING_ANCHOR_SUPPLIER_REMOVED(SYSTEM),

	// ----- service requests -----
	SERVICE_REQUEST_INITIATED(AuditCategory.SERVICE_REQUEST),
	SERVICE_REQUEST_APPROVED(AuditCategory.SERVICE_REQUEST),
	SERVICE_REQUEST_VERIFIED(AuditCategory.SERVICE_REQUEST),
	SERVICE_REQUEST_REJECTED(AuditCategory.SERVICE_REQUEST),
	SERVICE_REQUEST_CANCELLED(AuditCategory.SERVICE_REQUEST),
	/** One CSV upload of service requests — the basket, not its children. */
	SERVICE_REQUEST_BATCH_UPLOADED(AuditCategory.SERVICE_REQUEST),

	// ----- client accounts (linking / unlinking) -----
	ACCOUNT_LINK_APPROVED(ACCOUNT),
	ACCOUNT_LINK_VERIFIED(ACCOUNT),
	ACCOUNT_LINK_REJECTED(ACCOUNT),
	ACCOUNT_UNLINK_APPROVED(ACCOUNT),
	ACCOUNT_UNLINK_VERIFIED(ACCOUNT),
	ACCOUNT_UNLINK_REJECTED(ACCOUNT),

	// ----- ZIMRA registration (a corporate nominating its own TIN and tax-paying accounts) -----
	// ACCOUNT, beside the link/unlink family: the change is to which accounts may pay the company's tax.
	// INITIATED doubles as the refused-capture record (result DENIED). CONFIRMED / VERIFIED / CANCELLED
	// are the engine's three decision outcomes, published centrally by ApprovalDelegator; VERIFIED is
	// unreachable while the action is forced to SIMPLE but must exist so the delegator never publishes
	// a null. COMPLETED / FAILED say what ZIMRA answered AFTER the confirmation.
	ZIMRA_REGISTRATION_INITIATED(ACCOUNT),
	ZIMRA_REGISTRATION_CONFIRMED(ACCOUNT),
	ZIMRA_REGISTRATION_VERIFIED(ACCOUNT),
	ZIMRA_REGISTRATION_CANCELLED(ACCOUNT),
	ZIMRA_REGISTRATION_COMPLETED(ACCOUNT),
	ZIMRA_REGISTRATION_FAILED(ACCOUNT),

	// ----- STP messages (RTGS MT103 back-office actions) -----
	/** A maker asked for a failed/rejected outbound MT103 to be resubmitted to TrustLink. */
	STP_MESSAGE_RESUBMIT_REQUESTED(TRANSACTION),
	STP_MESSAGE_RESUBMIT_APPROVED(TRANSACTION),
	STP_MESSAGE_RESUBMIT_VERIFIED(TRANSACTION),
	STP_MESSAGE_RESUBMIT_REJECTED(TRANSACTION),
	STP_MESSAGE_RESUBMIT_CANCELLED(TRANSACTION),
	/** The approved resubmit was accepted by trustlink and queued for the next release window. */
	STP_MESSAGE_RESUBMIT_COMPLETED(TRANSACTION),
	/** The approval stood but trustlink refused the resubmit — the maker must raise a fresh request. */
	STP_MESSAGE_RESUBMIT_FAILED(TRANSACTION),
	/** A maker proposed beneficiary-field corrections on a failed inbound credit. */
	STP_MESSAGE_REPAIR_REQUESTED(TRANSACTION),
	STP_MESSAGE_REPAIR_APPROVED(TRANSACTION),
	STP_MESSAGE_REPAIR_VERIFIED(TRANSACTION),
	STP_MESSAGE_REPAIR_REJECTED(TRANSACTION),
	STP_MESSAGE_REPAIR_CANCELLED(TRANSACTION),
	/** The approved repair was applied by trustlink and the settlement retry queued. */
	STP_MESSAGE_REPAIR_COMPLETED(TRANSACTION),
	/** The approval stood but trustlink refused the repair — the maker must raise a fresh request. */
	STP_MESSAGE_REPAIR_FAILED(TRANSACTION),
	/** A maker asked for a failed inbound credit to be re-settled unchanged (transient failure). */
	STP_MESSAGE_REPROCESS_REQUESTED(TRANSACTION),
	STP_MESSAGE_REPROCESS_APPROVED(TRANSACTION),
	STP_MESSAGE_REPROCESS_VERIFIED(TRANSACTION),
	STP_MESSAGE_REPROCESS_REJECTED(TRANSACTION),
	STP_MESSAGE_REPROCESS_CANCELLED(TRANSACTION),
	/** The approved reprocess was queued by trustlink for a fresh settlement attempt. */
	STP_MESSAGE_REPROCESS_COMPLETED(TRANSACTION),
	/** The approval stood but trustlink refused the reprocess — the maker must raise a fresh request. */
	STP_MESSAGE_REPROCESS_FAILED(TRANSACTION),
	/** A copy of the filtered STP message list left the system as a CSV download. */
	STP_MESSAGES_EXPORTED(TRANSACTION),

	// ----- back office client change requests (onboarding / maintenance dual control) -----
	// USER_MANAGEMENT rather than SYSTEM: every one of these requests changes who exists at a client
	// and what they may do, which is the question this category answers.
	/** A maker captured an onboarding step (user, account link, approval tiers, individual profile). */
	ONBOARDING_REQUEST_INITIATED(USER_MANAGEMENT),
	ONBOARDING_REQUEST_CANCELLED(USER_MANAGEMENT),
	/** The approved onboarding step was applied — this is where credentials are finally issued. */
	ONBOARDING_REQUEST_COMPLETED(USER_MANAGEMENT),
	/** The approval stood but applying it failed — the maker must capture a fresh request. */
	ONBOARDING_REQUEST_FAILED(USER_MANAGEMENT),
	ONBOARDING_REQUEST_APPROVED(USER_MANAGEMENT),
	ONBOARDING_REQUEST_VERIFIED(USER_MANAGEMENT),
	ONBOARDING_REQUEST_REJECTED(USER_MANAGEMENT),
	/** A maker captured a change to a live client's details, users, mandates or profile access. */
	CLIENT_MAINTENANCE_REQUEST_INITIATED(USER_MANAGEMENT),
	CLIENT_MAINTENANCE_REQUEST_CANCELLED(USER_MANAGEMENT),
	CLIENT_MAINTENANCE_REQUEST_COMPLETED(USER_MANAGEMENT),
	CLIENT_MAINTENANCE_REQUEST_FAILED(USER_MANAGEMENT),
	CLIENT_MAINTENANCE_REQUEST_APPROVED(USER_MANAGEMENT),
	CLIENT_MAINTENANCE_REQUEST_VERIFIED(USER_MANAGEMENT),
	CLIENT_MAINTENANCE_REQUEST_REJECTED(USER_MANAGEMENT),

	// ----- system -----
	/** A system setting created or changed — the runtime switches, including the audit kill switch. */
	CONFIG_CHANGED(SYSTEM),
	/** A feature switched on or off for a whole client type — it withdraws or restores a capability
	 *  for every client of that type at once. */
	CLIENT_FEATURE_CHANGED(SYSTEM),
	/** A feature granted to, or withdrawn from, a single client as an exception to its type's rule. */
	CLIENT_FEATURE_EXCEPTION_CHANGED(SYSTEM),
	TERMS_ACCEPTED(SYSTEM),

	// ----- audit of the auditors -----
	AUDIT_LOG_SEARCHED(SYSTEM),
	AUDIT_LOG_VIEWED(SYSTEM),
	AUDIT_LOG_EXPORTED(SYSTEM);

	private final AuditCategory category;

	AuditAction(AuditCategory category) {

		this.category = category;
	}

	public AuditCategory getCategory() {

		return category;
	}
}
