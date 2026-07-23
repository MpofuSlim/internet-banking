package zw.co.innbucks.online.banking.domain.enums;

/**
 * Where the foreign currency funding the wire comes from — captured off the paper TT form for the
 * International Banking team and Reserve Bank exchange-control reporting. Round 2 UAT: replaces the
 * domestic IMTT-waiver prompt on the TT form (an international wire is reported on its funding source,
 * not the local transfer tax).
 *
 * The label is the exact wording International Banking use on their register; it is what the reviewer,
 * the application PDF and the export show — do NOT humanise the constant name instead (the parentheses
 * and abbreviations would be lost).
 */
public enum SourceOfFunds {
	FCA_NOSTRO_FUNDS("FCA Nostro Funds"),
	INTERBANK_RBZ_FUNDS_WBWS("Interbank - RBZ Funds (WBWS)"),
	INTERBANK_MARKET_PURCHASES("Interbank - Market Purchases");

	private final String label;

	SourceOfFunds(String label) {
		this.label = label;
	}

	public String getLabel() {
		return label;
	}
}
