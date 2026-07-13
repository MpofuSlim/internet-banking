package zw.co.innbucks.online.banking.domain.enums;

/**
 * Who bears the wire charges. OUR = sender pays all (ISO 20022 DEBT); SHA = shared
 * (ISO 20022 SHAR). BEN is deliberately excluded per the business sign-off.
 */
public enum ChargeType {
	OUR,
	SHA
}
