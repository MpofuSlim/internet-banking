package zw.co.innbucks.online.banking.domain.enums;

/**
 * What the amount on a telegraphic transfer means: the figure the client wants DEBITED from their
 * source account, or the figure the beneficiary must RECEIVE in the transfer currency. International
 * Banking apply the exchange rate at processing, so when the two currencies differ only one side of
 * the conversion can be fixed by the client — this records which side.
 *
 * Transaction.currency carries the currency the amount is denominated in (the source account's
 * currency for DEBIT_AMOUNT, the destination currency for BENEFICIARY_AMOUNT) — every display,
 * email and export reads amount + Transaction.currency together and stays correct for both choices.
 * Wires captured before this field existed have no basis recorded; their amount was always
 * beneficiary-side, and their Transaction.currency is already the destination currency.
 */
public enum AmountBasis {
	DEBIT_AMOUNT("Amount to deduct from source account"),
	BENEFICIARY_AMOUNT("Amount the beneficiary receives");

	private final String label;

	AmountBasis(String label) {
		this.label = label;
	}

	public String getLabel() {
		return label;
	}
}
