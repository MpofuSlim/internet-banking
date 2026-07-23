package zw.co.innbucks.online.banking.service;

/**
 * Mints human-facing reference numbers from persistent, node-safe counters.
 */
public interface ReferenceSequenceService {

	/**
	 * The next telegraphic-transfer reference, matching International Banking's internal register:
	 * {@code YYMMDD + "INNTT" + running number} (e.g. {@code 260722INNTT01}). The running number
	 * continues from the configured seed ({@code serviceConfig.telegraphicTransferReferenceSeed}) and
	 * is issued exactly once — the underlying counter is incremented under a row lock.
	 */
	String nextTelegraphicTransferReference();
}
