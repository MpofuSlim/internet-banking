package zw.co.innbucks.online.banking.util;

import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.model.Transaction;

/**
 * Which part of a held payment is the open question — a wallet line (WalletLegOutcome.isHeld), a utility
 * payment (UtilityPaymentOutcome.isHeld) or a single-request transfer (SingleLegOutcome.isHeld) — and so where
 * back office must look before settling it, and what each verdict then does. Derived here and nowhere else: the
 * queue's rows carry it, so the screen never re-derives it from response codes.
 */
public enum HeldWalletState {

	/**
	 * Bank-to-wallet whose bank debit was sent and never answered (our own in-progress mark on the debit), so the
	 * wallet credit has not been sent. Check the BANK.
	 */
	BANK_DEBIT_UNCONFIRMED("Bank debit not confirmed"),
	/** Bank-to-wallet: the bank debit is done, the wallet credit's outcome is unknown. Check the wallet platform. */
	WALLET_CREDIT_UNCONFIRMED("Wallet credit not confirmed"),
	/** Wallet-to-bank, credit not yet claimed: the wallet debit's outcome is unknown. Check the wallet platform. */
	WALLET_DEBIT_UNCONFIRMED("Wallet debit not confirmed"),
	/** Wallet-to-bank, wallet debited, bank credit sent and unanswered. Check the BANK. */
	BANK_CREDIT_UNCONFIRMED("Bank credit not confirmed"),
	/** Utility payment the provider never confirmed; the customer may have been debited. Check the provider. */
	UTILITY_PAYMENT_UNCONFIRMED("Utility payment not confirmed"),
	/** A single-request transfer the bank was sent and never answered. Check the BANK. */
	BANK_TRANSFER_UNCONFIRMED("Bank transfer not confirmed"),
	/** A single-request transfer the wallet platform was sent and never answered. Check the wallet platform. */
	WALLET_TRANSFER_UNCONFIRMED("Wallet transfer not confirmed");

	private final String label;

	HeldWalletState(String label) {
		this.label = label;
	}

	public String getLabel() {
		return label;
	}

	/** The payment's state, or null when it is not held. */
	public static HeldWalletState of(Transaction transaction) {
		if (UtilityPaymentOutcome.isHeld(transaction)) {
			return UTILITY_PAYMENT_UNCONFIRMED;
		}
		if (SingleLegOutcome.isHeld(transaction)) {
			return SingleLegOutcome.sentToWallet(transaction) ? WALLET_TRANSFER_UNCONFIRMED : BANK_TRANSFER_UNCONFIRMED;
		}
		if (!WalletLegOutcome.isHeld(transaction)) {
			return null;
		}
		if (ExtendedType.BANK_TO_WALLET == transaction.getExtendedType()) {
			// The debit carries our in-progress mark only while it is the open question; confirming it by hand
			// replaces the mark, and from then on the wallet credit is.
			return WalletLegOutcome.isInProgress(transaction.getDebitResponseCode())
					? BANK_DEBIT_UNCONFIRMED : WALLET_CREDIT_UNCONFIRMED;
		}
		// The bank credit is claimed by stamping its code in progress; until then the wallet debit is the question.
		return transaction.getCreditResponseCode() == null ? WALLET_DEBIT_UNCONFIRMED : BANK_CREDIT_UNCONFIRMED;
	}
}
