package zw.co.innbucks.online.banking.audit;

import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;

import java.util.EnumMap;
import java.util.Map;

/**
 * What each approvable {@link Action} is called in the audit trail once it is decided.
 *
 * Every approvable resource runs through {@code ApprovalDelegator}, so the approve/verify/reject
 * records are published there — once — rather than copy-pasted into five services. This is the only
 * thing the delegator needs that is resource-specific.
 *
 * ADDING AN APPROVABLE ACTION: add its three audit actions here, or its approvals go unrecorded.
 * A missing mapping is a silent hole in the audit trail — the one failure mode that matters here —
 * so the delegator logs loudly rather than skipping quietly.
 */
public final class ApprovalAuditActions {

	/**
	 * The three ways an approval can land — plus what to call the thing being approved.
	 *
	 * {@code resourceType} MUST match what the owning service writes on its own records (the service
	 * writes "Transaction" on TRANSACTION_INITIATED, so the approval must not say "TRANSACTION"), or
	 * the same resource ends up under two spellings and a search by type silently misses half of it.
	 */
	public record Outcomes(String resourceType, AuditAction approved, AuditAction verified,
	                       AuditAction rejected) {

	}

	private static final Map<Action, Outcomes> BY_ACTION = new EnumMap<>(Action.class);

	static {
		BY_ACTION.put(Action.TRANSACTION, new Outcomes("Transaction", AuditAction.TRANSACTION_APPROVED,
				AuditAction.TRANSACTION_VERIFIED, AuditAction.TRANSACTION_REJECTED));
		BY_ACTION.put(Action.BATCH_PAYMENT, new Outcomes("Batch", AuditAction.BATCH_APPROVED,
				AuditAction.BATCH_VERIFIED, AuditAction.BATCH_REJECTED));
		BY_ACTION.put(Action.ADD_BENEFICIARY, new Outcomes("Beneficiary", AuditAction.BENEFICIARY_APPROVED,
				AuditAction.BENEFICIARY_VERIFIED, AuditAction.BENEFICIARY_REJECTED));
		BY_ACTION.put(Action.STANDING_ORDER, new Outcomes("StandingOrder", AuditAction.STANDING_ORDER_APPROVED,
				AuditAction.STANDING_ORDER_VERIFIED, AuditAction.STANDING_ORDER_REJECTED));
		BY_ACTION.put(Action.SERVICE_REQUEST, new Outcomes("ServiceRequest", AuditAction.SERVICE_REQUEST_APPROVED,
				AuditAction.SERVICE_REQUEST_VERIFIED, AuditAction.SERVICE_REQUEST_REJECTED));
		BY_ACTION.put(Action.SERVICE_REQUEST_BATCH, new Outcomes("ServiceRequestBatch",
				AuditAction.SERVICE_REQUEST_APPROVED, AuditAction.SERVICE_REQUEST_VERIFIED,
				AuditAction.SERVICE_REQUEST_REJECTED));
		BY_ACTION.put(Action.INVOICE_DISCOUNTING, new Outcomes("Invoice",
				AuditAction.INVOICE_DISCOUNTING_APPROVED, AuditAction.INVOICE_DISCOUNTING_VERIFIED,
				AuditAction.INVOICE_DISCOUNTING_REJECTED));
		BY_ACTION.put(Action.INVOICE_DISCOUNTING_DEBTOR_CONFIRMATION, new Outcomes("Invoice",
				AuditAction.INVOICE_DISCOUNTING_DEBTOR_CONFIRMED, AuditAction.INVOICE_DISCOUNTING_DEBTOR_VERIFIED,
				AuditAction.INVOICE_DISCOUNTING_DEBTOR_DECLINED));
		BY_ACTION.put(Action.ADD_CLIENT_ACCOUNT, new Outcomes("ClientAccount", AuditAction.ACCOUNT_LINK_APPROVED,
				AuditAction.ACCOUNT_LINK_VERIFIED, AuditAction.ACCOUNT_LINK_REJECTED));
		BY_ACTION.put(Action.REMOVE_CLIENT_ACCOUNT, new Outcomes("ClientAccount", AuditAction.ACCOUNT_UNLINK_APPROVED,
				AuditAction.ACCOUNT_UNLINK_VERIFIED, AuditAction.ACCOUNT_UNLINK_REJECTED));
		BY_ACTION.put(Action.STP_MESSAGE_RESUBMIT, new Outcomes("StpMessageActionRequest", AuditAction.STP_MESSAGE_RESUBMIT_APPROVED,
				AuditAction.STP_MESSAGE_RESUBMIT_VERIFIED, AuditAction.STP_MESSAGE_RESUBMIT_REJECTED));
		BY_ACTION.put(Action.STP_MESSAGE_REPAIR, new Outcomes("StpMessageActionRequest", AuditAction.STP_MESSAGE_REPAIR_APPROVED,
				AuditAction.STP_MESSAGE_REPAIR_VERIFIED, AuditAction.STP_MESSAGE_REPAIR_REJECTED));
		BY_ACTION.put(Action.STP_MESSAGE_REPROCESS, new Outcomes("StpMessageActionRequest", AuditAction.STP_MESSAGE_REPROCESS_APPROVED,
				AuditAction.STP_MESSAGE_REPROCESS_VERIFIED, AuditAction.STP_MESSAGE_REPROCESS_REJECTED));
		BY_ACTION.put(Action.CLIENT_ONBOARDING, new Outcomes("BackOfficeChangeRequest",
				AuditAction.ONBOARDING_REQUEST_APPROVED, AuditAction.ONBOARDING_REQUEST_VERIFIED,
				AuditAction.ONBOARDING_REQUEST_REJECTED));
		BY_ACTION.put(Action.CLIENT_MAINTENANCE, new Outcomes("BackOfficeChangeRequest",
				AuditAction.CLIENT_MAINTENANCE_REQUEST_APPROVED, AuditAction.CLIENT_MAINTENANCE_REQUEST_VERIFIED,
				AuditAction.CLIENT_MAINTENANCE_REQUEST_REJECTED));
		// Self-service: "confirmed" by its own initiator rather than approved by a second party, and a
		// rejection is the initiator withdrawing it. VERIFIED cannot happen under forced SIMPLE.
		BY_ACTION.put(Action.ZIMRA_REGISTRATION, new Outcomes("ZimraRegistration",
				AuditAction.ZIMRA_REGISTRATION_CONFIRMED, AuditAction.ZIMRA_REGISTRATION_VERIFIED,
				AuditAction.ZIMRA_REGISTRATION_CANCELLED));
		// The bank's own tax payment IS a Transaction (same table, same service), so its decisions are
		// recorded under the transaction actions and resource type: one spelling per resource.
		BY_ACTION.put(Action.BANK_TAX_PAYMENT, new Outcomes("Transaction", AuditAction.TRANSACTION_APPROVED,
				AuditAction.TRANSACTION_VERIFIED, AuditAction.TRANSACTION_REJECTED));
		// Action.AUTH is the login step-up, not an approvable resource — TokenServiceImpl records it
		// as MFA_REQUESTED / MFA_VALIDATED / MFA_FAILED. Deliberately absent.
	}

	private ApprovalAuditActions() {

	}

	/** Null when the action has no mapping — the caller must say so out loud, not swallow it. */
	public static Outcomes forAction(Action action) {

		return action == null ? null : BY_ACTION.get(action);
	}
}
