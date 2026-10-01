package zw.co.innbucks.online.banking.domain.enums;

/**
 * The notification recipient lists an admin maintains from System Settings. Each list is two rows —
 * {@link #key()} for the To addresses and {@link #ccKey()} for the Cc addresses — holding
 * comma-separated email addresses, validated when saved. A missing, disabled or blank row falls back
 * to the matching {@code service-config} list (see {@code SystemSettingServiceImpl}).
 */
public enum RecipientList {

	PAYROLL_REPORT("daily and monthly payroll transaction reports"),
	TRANSACTIONS_REPORT("daily transactions report"),
	RTGS_REPORT("daily RTGS report"),
	PRIVATE_BANKING_ACTIVITY_REPORT("private banking activity report"),
	TRANSACTION_SUMMARY_REPORT("monthly transaction summary report"),
	SERVICE_REQUEST_NOTIFICATION("service request and cash-request batch confirmations"),
	RTGS_REVIEW_NOTIFICATION("RTGS transactions flagged for back-office review"),
	INVOICE_REVIEW_NOTIFICATION("invoice discounting reviews and failed payouts"),
	INVOICE_DISBURSEMENT_REGISTER("daily register of invoice discounting payouts"),
	INVOICE_FACILITY_NOTIFICATION("invoice discounting set-up changes and approved-supplier links"),
	TELEGRAPHIC_TRANSFER_NOTIFICATION("telegraphic transfers awaiting International Banking");

	private final String description;

	RecipientList(String description) {
		this.description = description;
	}

	/** System Setting key holding the To addresses. */
	public String key() {
		return name() + "_RECIPIENTS";
	}

	/** System Setting key holding the Cc addresses. */
	public String ccKey() {
		return name() + "_CC_RECIPIENTS";
	}

	public String description() {
		return description;
	}
}
