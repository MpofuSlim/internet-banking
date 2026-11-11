package zw.co.innbucks.online.banking.domain.enums;

import lombok.Getter;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.util.Set;

import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.ROLE_ADMIN;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.TRANSFER_APPROVE;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.TRANSFER_INITIATE;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.TRANSFER_VIEW;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.ZIMRA_TAX_PAY_APPROVE;
import static zw.co.innbucks.online.banking.domain.enums.SystemPermission.ZIMRA_TAX_PAY_INITIATE;

/**
 * The kinds of transaction the back-office participant itself owns, and who may see, capture and
 * decide each. Every kind shares ONE history ({@code /back-office/transactions}) and ONE detail page
 * ({@code /back-office/transactions/{id}}); what differs is the permissions and the endpoints the
 * detail page's buttons post to, and both are read from here.
 *
 * <p><b>A new back-office payment type is one constant here</b>, its predicate in
 * {@code TransactionService.backOfficeKindOf}, and its flag on the history query. It needs no page,
 * no detail address and no redirect of its own.
 *
 * <p>The approval engine stays the authority on every decision: it maps {@link #action} to a
 * permission itself ({@code AuthorizationServiceImpl}), and a test pins that its answer and this
 * one agree. This map decides what a viewer is SHOWN: a row they may not view is answered as
 * not-found, and a button whose POST would be refused is not rendered.
 */
@Getter
public enum BackOfficeTransactionKind {

	/** An ordinary back-office transfer: the tellers' and operations' work. */
	TRANSFER(Action.TRANSACTION, "/api/back-office/transactions",
			Set.of(TRANSFER_VIEW), TRANSFER_INITIATE, TRANSFER_APPROVE),

	/**
	 * The bank paying its own ZIMRA domestic tax. No view permission of its own: either half of the
	 * maker-checker pair reads it. Deliberately none of the transfer permissions, which tellers hold.
	 */
	BANK_TAX(Action.BANK_TAX_PAYMENT, "/api/back-office/zimra/payments",
			Set.of(ZIMRA_TAX_PAY_INITIATE, ZIMRA_TAX_PAY_APPROVE), ZIMRA_TAX_PAY_INITIATE, ZIMRA_TAX_PAY_APPROVE);

	/** The approval action a transaction of this kind is queued as. */
	private final Action action;

	/** Where the detail page's approve / reject / cancel / resend / confirmation calls go. */
	private final String apiBase;

	/** Holding ANY of these lets a user list and open the kind. */
	private final Set<SystemPermission> viewPermissions;

	/** Capture and cancel. */
	private final SystemPermission initiatePermission;

	/** Approve and reject. */
	private final SystemPermission approvePermission;

	BackOfficeTransactionKind(Action action, String apiBase, Set<SystemPermission> viewPermissions,
	                          SystemPermission initiatePermission, SystemPermission approvePermission) {
		this.action = action;
		this.apiBase = apiBase;
		this.viewPermissions = viewPermissions;
		this.initiatePermission = initiatePermission;
		this.approvePermission = approvePermission;
	}

	/** May the signed-in user list and open transactions of this kind? */
	public boolean mayView() {

		return isAdmin() || viewPermissions.stream().anyMatch(BackOfficeTransactionKind::holds);
	}

	/** May the signed-in user capture and cancel transactions of this kind? */
	public boolean mayInitiate() {

		return isAdmin() || holds(initiatePermission);
	}

	/** May the signed-in user approve and reject transactions of this kind? */
	public boolean mayApprove() {

		return isAdmin() || holds(approvePermission);
	}

	// ROLE_ADMIN is the house break-glass on every back-office rule, here as in SecurityConfig and the engine.
	private static boolean isAdmin() {

		return holds(ROLE_ADMIN);
	}

	private static boolean holds(SystemPermission permission) {

		return WebUtil.hasPermission(String.valueOf(permission));
	}
}
