package zw.co.innbucks.online.banking.domain.enums;

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.APPROVAL_TIERS_MANAGE;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.BATCH_APPROVE;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.CORPORATE_ACCOUNTS_MANAGE;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.BATCH_INITIATE;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.BATCH_VIEW;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.CORPORATES_VIEW;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.CORPORATE_DETAILS_MANAGE;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.CORPORATE_USERS_MANAGE;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.CLIENT_MAINTAIN_APPROVE;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.CLIENT_MAINTAIN_INITIATE;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.ONBOARDING_APPROVE;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.ONBOARDING_INITIATE;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.INDIVIDUALS_MANAGE;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.DEPARTMENTS_MANAGE;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.INVOICE_DISCOUNTING_APPROVE;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.INVOICE_DISCOUNTING_EXPORT;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.INVOICE_DISCOUNTING_PROCESS;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.INVOICE_DISCOUNTING_VIEW;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.ROLES_MANAGE;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.RTGS_APPROVE;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.RTGS_HOLIDAYS_MANAGE;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.RTGS_HOLIDAYS_VIEW;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.RTGS_VIEW;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.STP_MESSAGES_EXPORT;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.STP_MESSAGES_VIEW;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.STP_MESSAGE_REPAIR_APPROVE;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.STP_MESSAGE_REPAIR_INITIATE;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.STP_MESSAGE_REPROCESS_APPROVE;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.STP_MESSAGE_REPROCESS_INITIATE;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.STP_MESSAGE_RESUBMIT_APPROVE;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.STP_MESSAGE_RESUBMIT_INITIATE;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.SYSTEM_SETTINGS_MANAGE;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.TELEGRAPHIC_TRANSFER_APPROVE;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.TELEGRAPHIC_TRANSFER_PROCESS;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.TELEGRAPHIC_TRANSFER_VIEW;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.TRANSFER_APPROVE;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.TRANSFER_INITIATE;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.TRANSFER_VIEW;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.USERS_MANAGE;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.WALLET_OUTCOME_PROCESS;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.PROFILE_ACCESS_MANAGE;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.ZIMRA_PROCESS;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.ZIMRA_VIEW;

/**
 * The roles seeded at startup and the legacy bundle each one replaces.
 * Seeding inserts these once (by name) and never overwrites — ops may edit a
 * seeded role's permission set at runtime and the edit must survive restarts.
 *
 * The startup migration converts a user holding a legacy permission row into
 * the seeded role whose {@code legacyBundle} matches, so each set below must
 * grant what that bundle's holders actually use today. Supervisors deliberately
 * gain the approve permissions their officer counterparts lack — the
 * officer/supervisor split URL rules never enforced below the batch endpoints.
 *
 * International Banking roles carry no legacy bundle: they ship on a feature
 * branch that never reached production as ROLE_BACK_OFFICE_* rows, so there is
 * nothing to migrate from — they are seeded fresh.
 */
public enum SeededRole {

	TELLER("Teller",
			"Front counter services: capture transfers and batches, process ZIMRA payments",
			SystemPermission.ROLE_BACK_OFFICE_TELLER,
			EnumSet.of(RTGS_VIEW, TRANSFER_VIEW, TRANSFER_INITIATE, BATCH_VIEW, BATCH_INITIATE,
					ZIMRA_VIEW, ZIMRA_PROCESS, CORPORATES_VIEW)),

	TELLER_SUPERVISOR("Teller Supervisor",
			"Teller capabilities plus approval of transfers, RTGS and batches",
			SystemPermission.ROLE_BACK_OFFICE_TELLER_SUPERVISOR,
			plus(TELLER.permissions, TRANSFER_APPROVE, RTGS_APPROVE, BATCH_APPROVE)),

	OPERATIONS_OFFICER("Operations Officer",
			"Operations processing: capture transfers and batches, with sight of the RTGS STP traffic",
			SystemPermission.ROLE_BACK_OFFICE_OPERATIONS_OFFICER,
			// Operations runs the RTGS day: seeing the STP traffic and the holiday calendar is part of
			// that job, so both _VIEWs seed here. Managing the calendar stays with System Support Supervisor.
			// The officer RAISES all three STP verbs (maker) — resubmit, reprocess AND repair;
			// approving any of them is the supervisor's half. Repair originally sat supervisor-and-up
			// on both halves; ops decided 2026-08-19 it follows the same maker-checker split as the
			// other verbs — the supervisor approval (with a comparison view and 2FA) is the control.
			EnumSet.of(RTGS_VIEW, TRANSFER_VIEW, TRANSFER_INITIATE, BATCH_VIEW, BATCH_INITIATE,
					CORPORATES_VIEW, STP_MESSAGES_VIEW, RTGS_HOLIDAYS_VIEW, STP_MESSAGE_RESUBMIT_INITIATE,
					STP_MESSAGE_REPROCESS_INITIATE, STP_MESSAGE_REPAIR_INITIATE)),

	OPERATIONS_SUPERVISOR("Operations Supervisor",
			"Operations Officer capabilities plus approval of transfers, RTGS, batches and STP message actions",
			SystemPermission.ROLE_BACK_OFFICE_OPERATIONS_SUPERVISOR,
			// Repair's INITIATE now rides in from the officer set (ops decision 2026-08-19); the
			// supervisor holds every APPROVE. Maker ≠ checker still holds — nobody approves their
			// own request. The CSV export sits at supervisor, not officer: the file carries client
			// account numbers and names out of the system, so taking a copy is supervisor-level.
			// Settling an unconfirmed wallet transfer refunds, credits or closes a payment on one person's
			// word, so it sits here and not with the officer.
			plus(OPERATIONS_OFFICER.permissions, TRANSFER_APPROVE, RTGS_APPROVE, BATCH_APPROVE,
					STP_MESSAGE_RESUBMIT_APPROVE, STP_MESSAGE_REPROCESS_APPROVE,
					STP_MESSAGE_REPAIR_APPROVE, STP_MESSAGES_EXPORT, WALLET_OUTCOME_PROCESS)),

	CREDIT_OFFICER("Credit Officer",
			"Invoice discounting processing: review, hold and release client-submitted invoices",
			null,
			EnumSet.of(INVOICE_DISCOUNTING_VIEW, INVOICE_DISCOUNTING_PROCESS, CORPORATES_VIEW)),

	CREDIT_SUPERVISOR("Credit Supervisor",
			"Credit Officer capabilities plus approval of reviewed invoices",
			null,
			plus(CREDIT_OFFICER.permissions, INVOICE_DISCOUNTING_APPROVE, INVOICE_DISCOUNTING_EXPORT)),

	INTERNATIONAL_BANKING_OFFICER("International Banking Officer",
			"Telegraphic transfer processing: process requests and request information from clients",
			null,
			EnumSet.of(TELEGRAPHIC_TRANSFER_VIEW, TELEGRAPHIC_TRANSFER_PROCESS)),

	INTERNATIONAL_BANKING_SUPERVISOR("International Banking Supervisor",
			"International Banking Officer capabilities plus approval of telegraphic transfers",
			null,
			plus(INTERNATIONAL_BANKING_OFFICER.permissions, TELEGRAPHIC_TRANSFER_APPROVE)),

	SYSTEM_SUPPORT("System Support",
			"Read access everywhere plus corporate, individual and back office user administration",
			SystemPermission.ROLE_BACK_OFFICE_SYSTEM_SUPPORT,
			// Granting a user access to a second profile is corporate user administration, so it rides with
			// CORPORATE_USERS_MANAGE. (PROFILE_ACCESS_VIEW arrives via allViews() — it ends in _VIEW.)
			// The maker half of client dual control rides with the mutation permissions it now sits in
			// front of: the same people still capture onboarding and client changes, they just no
			// longer apply them alone. Without this the screens they already use go dark on deploy.
			plus(allViews(), CORPORATE_USERS_MANAGE, PROFILE_ACCESS_MANAGE, CORPORATE_DETAILS_MANAGE,
					CORPORATE_ACCOUNTS_MANAGE, INDIVIDUALS_MANAGE, USERS_MANAGE, ZIMRA_PROCESS,
					ONBOARDING_INITIATE, CLIENT_MAINTAIN_INITIATE)),

	SYSTEM_SUPPORT_SUPERVISOR("System Support Supervisor",
			"System Support capabilities plus system settings, approval tiers, role management and the RTGS holiday calendar",
			SystemPermission.ROLE_BACK_OFFICE_SYSTEM_SUPPORT_SUPERVISOR,
			// The holiday calendar is system configuration (product decision, Aug 2026): it rides with
			// system settings here, not with the operations approval chain.
			// The checker half sits at supervisor, mirroring the STP split (officer initiates,
			// supervisor approves). Maker ≠ checker still holds: a supervisor who captured a request
			// cannot approve their own, so a lone supervisor is no way around dual control.
			plus(SYSTEM_SUPPORT.permissions, SYSTEM_SETTINGS_MANAGE, APPROVAL_TIERS_MANAGE, ROLES_MANAGE,
					DEPARTMENTS_MANAGE, RTGS_HOLIDAYS_MANAGE, ONBOARDING_APPROVE, CLIENT_MAINTAIN_APPROVE)),

	AUDITOR("Auditor",
			"Read-only access to every back office area",
			null,
			// Deliberately NOT AUDIT_EXPORT. It does not end in _VIEW, so allViews() skips it — and that
			// is the intent, not an oversight: taking a COPY of the audit trail out of the system is a
			// separate, deliberate act, granted per person from Admin → Roles. See docs/db/audit-trail.sql.
			// SeededRoleTest pins this exception so nobody "fixes" it back.
			allViews());

	private final String               displayName;
	private final String               description;
	private final SystemPermission     legacyBundle;
	private final Set<SystemPermission> permissions;

	SeededRole(String displayName, String description, SystemPermission legacyBundle,
	           Set<SystemPermission> permissions) {

		this.displayName = displayName;
		this.description = description;
		this.legacyBundle = legacyBundle;
		this.permissions = Collections.unmodifiableSet(permissions);
	}

	public String getDisplayName() {

		return displayName;
	}

	public String getDescription() {

		return description;
	}

	/** The retired bundle this role replaces; null for roles with no legacy ancestor. */
	public SystemPermission getLegacyBundle() {

		return legacyBundle;
	}

	public Set<SystemPermission> getPermissions() {

		return permissions;
	}

	private static Set<SystemPermission> allViews() {

		var views = Arrays.stream(SystemPermission.values())
				.filter(p -> PermissionScope.BACK_OFFICE == p.getScope() && p.name().endsWith("_VIEW"))
				.toList();
		return EnumSet.copyOf(views);
	}

	private static Set<SystemPermission> plus(Set<SystemPermission> base, SystemPermission... extra) {

		var combined = EnumSet.copyOf(base);
		Collections.addAll(combined, extra);
		return combined;
	}
}
