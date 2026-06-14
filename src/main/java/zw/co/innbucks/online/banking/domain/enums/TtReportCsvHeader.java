package zw.co.innbucks.online.banking.domain.enums;

/** Column order of the back-office TT CSV report (Apache Commons CSV header source). */
public enum TtReportCsvHeader {
	DATE_SUBMITTED,
	REFERENCE,
	CLIENT,
	SOURCE_ACCOUNT,
	CURRENCY,
	AMOUNT,
	BENEFICIARY_NAME,
	BENEFICIARY_BANK,
	SWIFT_CODE,
	PURPOSE,
	CHARGE_TYPE,
	PAYMENT_TYPE,
	STATUS
}
