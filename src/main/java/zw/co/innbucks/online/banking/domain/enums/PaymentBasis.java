package zw.co.innbucks.online.banking.domain.enums;

/**
 * Why the wire is being sent — the commercial basis of the underlying trade, captured off the paper
 * TT form for the International Banking team and exchange-control reporting.
 *
 * The basis decides which references the customer must supply: an advance payment settles goods not
 * yet delivered (payment type, invoice, delivery period), while credit terms settle goods already
 * imported (invoice, Bill of Entry). {@link PaymentType} stays a sub-choice of ADVANCE_PAYMENT and
 * is absent under CREDIT_TERMS.
 */
public enum PaymentBasis {
	ADVANCE_PAYMENT,
	CREDIT_TERMS
}
