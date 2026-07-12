package zw.co.innbucks.online.banking.domain.enums;

public enum ExtendedType {

	RTGS,
	ZIPIT,
	INTERNAL,
	OWN_ACCOUNT,
	WALLET_TO_BANK,
	BANK_TO_WALLET,
	PAYMENT,
	// International SWIFT wire. Deploy note: requires the transactions.extended_type CHECK
	// rebuild in docs/db/telegraphic-transfer-constraints.sql (ddl-auto never widens CHECKs).
	TELEGRAPHIC
}
