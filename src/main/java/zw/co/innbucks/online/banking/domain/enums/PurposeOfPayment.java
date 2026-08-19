package zw.co.innbucks.online.banking.domain.enums;

/**
 * The two purposes International Banking classify every wire under — a TT pays for goods or for
 * services, and exchange-control reporting needs exactly that split, so the free-text purpose the
 * form first shipped with was retired in UAT in favour of this fixed choice.
 *
 * Display via {@link #getLabel()} everywhere the client or the reviewer sees it. Existing
 * pre-go-live rows carrying the old free-text purpose must be cleared before this build boots
 * against that data (the feature has never been live, so the UAT data is throwaway).
 */
public enum PurposeOfPayment {
	GOODS("Payment for goods"),
	SERVICES("Payment for services");

	private final String label;

	PurposeOfPayment(String label) {
		this.label = label;
	}

	public String getLabel() {
		return label;
	}
}
