package zw.co.innbucks.online.banking.util;

import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.model.Transaction;

/**
 * Which leg of a held wallet line (WalletLegOutcome.isHeld) is the open question — and so where back office
 * must look before settling it, and what each verdict then does. Derived here and nowhere else: the queue's
 * rows carry it, so the screen never re-derives it from response codes.
 */
public enum HeldWalletState {

	/** Bank-to-wallet: the bank debit is done, the wallet credit's outcome is unknown. Check the wallet platform. */
	WALLET_CREDIT_UNCONFIRMED("Wallet credit not confirmed"),
	/** Wallet-to-bank, credit not yet claimed: the wallet debit's outcome is unknown. Check the wallet platform. */
	WALLET_DEBIT_UNCONFIRMED("Wallet debit not confirmed"),
	/** Wallet-to-bank, wallet debited, bank credit sent and unanswered. Check the BANK. */
	BANK_CREDIT_UNCONFIRMED("Bank credit not confirmed");

	private final String label;

	HeldWalletState(String label) {
		this.label = label;
	}

	public String getLabel() {
		return label;
	}

	/** The line's state, or null when it is not held. */
	public static HeldWalletState of(Transaction transaction) {
		if (!WalletLegOutcome.isHeld(transaction)) {
			return null;
		}
		if (ExtendedType.BANK_TO_WALLET == transaction.getExtendedType()) {
			return WALLET_CREDIT_UNCONFIRMED;
		}
		// The bank credit is claimed by stamping its code in progress; until then the wallet debit is the question.
		return transaction.getCreditResponseCode() == null ? WALLET_DEBIT_UNCONFIRMED : BANK_CREDIT_UNCONFIRMED;
	}
}
