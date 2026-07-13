package zw.co.innbucks.online.banking.domain.enums;

public enum ExtendedType {

	RTGS,
	ZIPIT,
	INTERNAL,
	OWN_ACCOUNT,
	WALLET_TO_BANK,
	BANK_TO_WALLET,
	PAYMENT,
	// International SWIFT wire. No deploy SQL: EnumCheckConstraintReconciler rebuilds the
	// transactions.extended_type CHECK from this enum on every boot (ddl-auto never would).
	TELEGRAPHIC
}
