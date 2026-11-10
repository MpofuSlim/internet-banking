package zw.co.innbucks.online.banking.domain.enums;

import java.util.Arrays;
import java.util.List;

import static zw.co.innbucks.online.banking.domain.enums.PermissionScope.BACK_OFFICE;
import static zw.co.innbucks.online.banking.domain.enums.PermissionScope.CLIENT;
import static zw.co.innbucks.online.banking.domain.enums.PermissionScope.LEGACY;
import static zw.co.innbucks.online.banking.domain.enums.PermissionScope.SYSTEM;

/**
 * Every authority the application checks. Back office values are granular
 * business actions (one per VIEW/INITIATE/APPROVE/MANAGE/PROCESS verb per
 * domain) composed into {@link zw.co.innbucks.online.banking.domain.model.Role}
 * bundles at runtime; client values are assigned directly per user.
 *
 * Adding a back office capability means adding a permission here (plus its
 * SecurityConfig/@Secured checks) — never a new role. Never widen an existing
 * permission to cover a second business action; add a new one.
 *
 * The database stores these names in permissions.name under an enum CHECK
 * constraint. It needs NO deploy SQL: {@link
 * zw.co.innbucks.online.banking.config.EnumCheckConstraintReconciler} rebuilds
 * the constraint from this enum on every boot, before seeding inserts the row.
 */
public enum SystemPermission {

	// ----- system -----
	ROLE_ADMIN("Super administrator", SYSTEM, null),

	// ----- back office: corporates -----
	CORPORATES_VIEW("View the corporate clients list", BACK_OFFICE, "Corporates"),
	CORPORATE_ACCOUNTS_VIEW("View a corporate's linked accounts", BACK_OFFICE, "Corporates"),
	CORPORATE_ACCOUNTS_MANAGE("Approve linking and unlinking of a corporate's accounts", BACK_OFFICE, "Corporates"),
	CORPORATE_TRANSACTIONS_VIEW("View a corporate's transactions", BACK_OFFICE, "Corporates"),
	CORPORATE_AUTHORIZATIONS_VIEW("View a corporate's pending authorizations", BACK_OFFICE, "Corporates"),
	CORPORATE_USERS_VIEW("View a corporate's users", BACK_OFFICE, "Corporates"),
	CORPORATE_USERS_MANAGE("Create and update a corporate's users and their permissions", BACK_OFFICE, "Corporates"),
	PROFILE_ACCESS_VIEW("View which additional profiles a user can access", BACK_OFFICE, "Corporates"),
	PROFILE_ACCESS_MANAGE("Grant, suspend and remove a user's access to additional profiles", BACK_OFFICE, "Corporates"),
	CORPORATE_BENEFICIARIES_VIEW("View a corporate's saved beneficiaries", BACK_OFFICE, "Corporates"),
	CORPORATE_STANDING_ORDERS_VIEW("View a corporate's standing orders", BACK_OFFICE, "Corporates"),
	CORPORATE_DETAILS_VIEW("View a corporate's profile details", BACK_OFFICE, "Corporates"),
	CORPORATE_DETAILS_MANAGE("Update a corporate's profile details", BACK_OFFICE, "Corporates"),

	// ----- back office: individuals (retail) -----
	// Two permissions cover the whole individual surface: an individual is one profile with one user, so
	// there is no separate users/permissions administration to gate the way corporates need.
	INDIVIDUALS_VIEW("View individual clients and their profiles", BACK_OFFICE, "Individuals"),
	INDIVIDUALS_MANAGE("Onboard and manage individual clients", BACK_OFFICE, "Individuals"),

	// ----- back office: transfers (counter-initiated singles) -----
	TRANSFER_VIEW("View back office initiated transfers", BACK_OFFICE, "Transfers"),
	TRANSFER_INITIATE("Capture and cancel back office transfers", BACK_OFFICE, "Transfers"),
	TRANSFER_APPROVE("Approve or reject back office transfers", BACK_OFFICE, "Transfers"),
	// The "Unconfirmed payments" queue (wallet transfers and utility payments). One permission reads the queue AND
	// settles it: settling is the only thing the queue is for, and the attestation the service demands (the officer
	// checked the system that holds the answer) is the control. In the Transfers domain so the domain's VIEW covers
	// read-only roles.
	WALLET_OUTCOME_PROCESS("View and settle wallet transfers and utility payments whose outcome was not confirmed",
			BACK_OFFICE, "Transfers"),

	// ----- back office: RTGS review (client-submitted) -----
	RTGS_VIEW("View the RTGS review queue and reports", BACK_OFFICE, "RTGS review"),
	RTGS_APPROVE("Approve or reject client-submitted RTGS transfers", BACK_OFFICE, "RTGS review"),

	// ----- back office: invoice discounting review (client-submitted) -----
	INVOICE_DISCOUNTING_VIEW("View the invoice discounting queue, suppliers and debtors", BACK_OFFICE, "Invoice discounting"),
	INVOICE_DISCOUNTING_PROCESS("Review, hold and release client-submitted invoices", BACK_OFFICE, "Invoice discounting"),
	INVOICE_DISCOUNTING_APPROVE("Approve or reject reviewed invoices", BACK_OFFICE, "Invoice discounting"),
	INVOICE_DISCOUNTING_EXPORT("Export the invoice discounting list to CSV", BACK_OFFICE, "Invoice discounting"),
	// Setting a client's facility is a DIFFERENT job from reviewing what they discount against it
	// (credit team, UAT round 1: "there is need for specific rights within the credit team"). Split
	// out of PROCESS so the people who decide how much a client may borrow are not the same people
	// who review that client's individual invoices.
	INVOICE_DISCOUNTING_LIMITS_MANAGE("Set client discounting limits and facility expiry", BACK_OFFICE, "Invoice discounting"),

	// ----- back office: STP messages (the MT103 traffic exchanged with TrustLink) -----
	// Each mutation arrives as its own maker-checker permission pair, never by widening VIEW.
	STP_MESSAGES_VIEW("View STP messages (RTGS MT103 traffic)", BACK_OFFICE, "STP messages"),
	// "failed" would read narrower than the rule: a SUBMITTED message TrustLink has since
	// rejected out-of-band is resubmitable too (see RESUBMITABLE_STATUSES in trustlink).
	STP_MESSAGE_RESUBMIT_INITIATE("Request that an outbound STP message be sent to TrustLink again",
			BACK_OFFICE, "STP messages"),
	STP_MESSAGE_RESUBMIT_APPROVE("Approve or reject STP message resubmit requests", BACK_OFFICE, "STP messages"),
	// Repair and reprocess are SEPARATE pairs by design (least privilege): reprocess retries a
	// failed inbound credit unchanged — the safer verb, holdable without repair — while repair
	// edits beneficiary data before the retry.
	STP_MESSAGE_REPAIR_INITIATE("Propose beneficiary corrections on a failed inbound STP credit",
			BACK_OFFICE, "STP messages"),
	STP_MESSAGE_REPAIR_APPROVE("Approve or reject STP message repair requests", BACK_OFFICE, "STP messages"),
	STP_MESSAGE_REPROCESS_INITIATE("Request that a failed inbound STP credit be re-settled unchanged",
			BACK_OFFICE, "STP messages"),
	STP_MESSAGE_REPROCESS_APPROVE("Approve or reject STP message reprocess requests", BACK_OFFICE, "STP messages"),
	// Reading the traffic on screen and taking a COPY of it out of the bank are different acts —
	// export is its own grant, never a rider on VIEW (same split the audit trail makes).
	STP_MESSAGES_EXPORT("Export the filtered STP message list to CSV", BACK_OFFICE, "STP messages"),

	// ----- back office: telegraphic transfer review (client-submitted, international) -----
	TELEGRAPHIC_TRANSFER_VIEW("View the telegraphic transfer queue and reports", BACK_OFFICE, "Telegraphic transfers"),
	TELEGRAPHIC_TRANSFER_PROCESS("Process and request information on telegraphic transfers", BACK_OFFICE, "Telegraphic transfers"),
	TELEGRAPHIC_TRANSFER_APPROVE("Approve or reject telegraphic transfers", BACK_OFFICE, "Telegraphic transfers"),

	// ----- back office: batch payments -----
	BATCH_VIEW("View batch payments", BACK_OFFICE, "Batch payments"),
	BATCH_INITIATE("Upload batch payments", BACK_OFFICE, "Batch payments"),
	BATCH_APPROVE("Approve or reject batch payments", BACK_OFFICE, "Batch payments"),

	// ----- back office: ZIMRA -----
	ZIMRA_VIEW("View ZIMRA payments", BACK_OFFICE, "ZIMRA"),
	ZIMRA_PROCESS("Process ZIMRA payments", BACK_OFFICE, "ZIMRA"),
	// The bank's OWN tax, not a customer's. Deliberately not ZIMRA_VIEW / ZIMRA_PROCESS: those open the
	// front-counter lookups and are already held by tellers, so reusing them would hand out money movement.
	ZIMRA_TAX_PAY_INITIATE("Register the bank's ZIMRA tax accounts and capture the bank's tax payments", BACK_OFFICE, "ZIMRA"),
	ZIMRA_TAX_PAY_APPROVE("Approve or reject the bank's ZIMRA tax payments", BACK_OFFICE, "ZIMRA"),

	// ----- back office: approval tiers -----
	APPROVAL_TIERS_VIEW("View approval tiers and their audit log", BACK_OFFICE, "Approval tiers"),
	APPROVAL_TIERS_MANAGE("Create and update approval tiers", BACK_OFFICE, "Approval tiers"),

	// ----- back office: onboarding and client maintenance (dual control) -----
	// Two pairs, not one: an admin must be able to hand out the right to CAPTURE onboarding without
	// also handing out the right to change a live client's users, mandates or details.
	//
	// The read permission is not decoration. This queue is the record of who captured a change to a
	// client and who approved it — exactly the evidence an auditor or a reviewer asks for — so it has
	// to be readable by somebody who may act on none of it.
	ONBOARDING_VIEW("View captured client changes and who approved them", BACK_OFFICE, "Onboarding"),
	ONBOARDING_INITIATE("Capture client onboarding (users, accounts, tiers)", BACK_OFFICE, "Onboarding"),
	ONBOARDING_APPROVE("Verify and approve or reject client onboarding", BACK_OFFICE, "Onboarding"),
	CLIENT_MAINTAIN_INITIATE("Capture changes to a client's users or details", BACK_OFFICE, "Onboarding"),
	CLIENT_MAINTAIN_APPROVE("Verify and approve or reject changes to a client's users or details",
			BACK_OFFICE, "Onboarding"),

	// ----- back office: administration -----
	SYSTEM_SETTINGS_VIEW("View system settings", BACK_OFFICE, "System settings"),
	SYSTEM_SETTINGS_MANAGE("Update system settings", BACK_OFFICE, "System settings"),
	USERS_VIEW("View back office users", BACK_OFFICE, "Back office users"),
	USERS_MANAGE("Create, update and disable back office users", BACK_OFFICE, "Back office users"),
	ROLES_VIEW("View roles and their permissions", BACK_OFFICE, "Roles"),
	ROLES_MANAGE("Create, update and delete roles", BACK_OFFICE, "Roles"),
	DEPARTMENTS_VIEW("View back office departments", BACK_OFFICE, "Departments"),
	DEPARTMENTS_MANAGE("Create, update and delete back office departments", BACK_OFFICE, "Departments"),
	RTGS_HOLIDAYS_VIEW("View the RTGS holiday calendar", BACK_OFFICE, "RTGS holidays"),
	RTGS_HOLIDAYS_MANAGE("Add and remove RTGS holidays", BACK_OFFICE, "RTGS holidays"),
	AUDIT_VIEW("Search and view the audit trail", BACK_OFFICE, "Audit trail"),
	AUDIT_EXPORT("Export audit trail records to CSV", BACK_OFFICE, "Audit trail"),

	// ----- client (assigned directly, not via roles) -----
	ROLE_CLIENT("ROLE_CLIENT", CLIENT, null),
	ROLE_CLIENT_ACCOUNT_BALANCE("ROLE_CLIENT_ACCOUNT_BALANCE", CLIENT, null),
	ROLE_CLIENT_ACCOUNT_STATEMENT("ROLE_CLIENT_ACCOUNT_STATEMENT", CLIENT, null),
	ROLE_CLIENT_INITIATE_TRANSACTION("ROLE_CLIENT_INITIATE_TRANSACTION", CLIENT, null),
	ROLE_CLIENT_APPROVE_TRANSACTION("ROLE_CLIENT_APPROVE_TRANSACTION", CLIENT, null),
	ROLE_CLIENT_VIEW_TRANSACTIONS("ROLE_CLIENT_VIEW_TRANSACTIONS", CLIENT, null),
	/** Decide, on the debtor's behalf, an invoice a supplier submitted against it for discounting. Its own
	 *  permission rather than APPROVE_TRANSACTION: confirming a supplier's invoice is not authority over the
	 *  company's own payments, and the people who hold one need not hold the other. */
	// A real description, unlike its siblings above: the mandate screen renders the DESCRIPTION column,
	// and the older client rows had theirs set by hand on each environment. On an environment that has
	// already seeded this row, docs/db/invoice-discounting-confirm-invoice-permission.sql refreshes it.
	ROLE_CLIENT_CONFIRM_INVOICE("Allows you to confirm invoices that suppliers submit against your organisation for discounting"
			+ " (users who can approve transactions can confirm without it)",
			CLIENT, null),

	// ----- legacy back office bundles (kept so existing DB rows resolve while the
	// startup migration converts users to roles; remove in the cleanup release) -----
	ROLE_BACK_OFFICE("ROLE_BACK_OFFICE", LEGACY, null),
	ROLE_BACK_OFFICE_ADMIN("ROLE_BACK_OFFICE_ADMIN", LEGACY, null),
	ROLE_BACK_OFFICE_SYSTEM_SUPPORT("ROLE_BACK_OFFICE_SYSTEM_SUPPORT", LEGACY, null),
	ROLE_BACK_OFFICE_SYSTEM_SUPPORT_SUPERVISOR("ROLE_BACK_OFFICE_SYSTEM_SUPPORT_SUPERVISOR", LEGACY, null),
	ROLE_BACK_OFFICE_TELLER("ROLE_BACK_OFFICE_TELLER", LEGACY, null),
	ROLE_BACK_OFFICE_TELLER_SUPERVISOR("ROLE_BACK_OFFICE_TELLER_SUPERVISOR", LEGACY, null),
	ROLE_BACK_OFFICE_OPERATIONS_OFFICER("ROLE_BACK_OFFICE_OPERATIONS_OFFICER", LEGACY, null),
	ROLE_BACK_OFFICE_OPERATIONS_SUPERVISOR("ROLE_BACK_OFFICE_OPERATIONS_SUPERVISOR", LEGACY, null);

	private final String          description;
	private final PermissionScope scope;
	private final String          domain;

	SystemPermission(String description, PermissionScope scope, String domain) {

		this.description = description;
		this.scope = scope;
		this.domain = domain;
	}

	public String getDescription() {

		return description;
	}

	public PermissionScope getScope() {

		return scope;
	}

	/** Role-matrix UI group label; null outside BACK_OFFICE scope. */
	public String getDomain() {

		return domain;
	}

	/** The only values composable into roles — what the role-matrix UI lists. */
	public static List<SystemPermission> backOfficePermissions() {

		return Arrays.stream(values())
				.filter(permission -> BACK_OFFICE == permission.scope)
				.toList();
	}
}
