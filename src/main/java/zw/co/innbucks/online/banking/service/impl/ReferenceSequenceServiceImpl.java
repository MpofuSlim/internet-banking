package zw.co.innbucks.online.banking.service.impl;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.model.NumberSequence;
import zw.co.innbucks.online.banking.repository.NumberSequenceRepository;
import zw.co.innbucks.online.banking.service.ReferenceSequenceService;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

@Slf4j
@Service
@RequiredArgsConstructor
public class ReferenceSequenceServiceImpl implements ReferenceSequenceService {

	private static final String TELEGRAPHIC_TRANSFER_SEQUENCE = "TELEGRAPHIC_TRANSFER_REFERENCE";
	private static final String TELEGRAPHIC_TRANSFER_INFIX     = "INNTT";
	private static final DateTimeFormatter YYMMDD = DateTimeFormatter.ofPattern("yyMMdd");

	private final NumberSequenceRepository repository;
	private final ServiceConfig serviceConfig;

	@Override
	// REQUIRES a transaction for the pessimistic row lock. The caller (processApprovedTransaction) runs
	// with NOT_SUPPORTED, so this proxied call opens its own short transaction — the number commits
	// immediately, independent of the wider approval flow (a reference gap on a later failure is harmless).
	@Transactional
	public String nextTelegraphicTransferReference() {
		long number = next(TELEGRAPHIC_TRANSFER_SEQUENCE, serviceConfig.getTelegraphicTransferReferenceSeed());
		int width = Math.max(1, serviceConfig.getTelegraphicTransferReferencePadWidth());
		return LocalDate.now().format(YYMMDD) + TELEGRAPHIC_TRANSFER_INFIX
				+ String.format("%0" + width + "d", number);
	}

	/**
	 * Returns the next value for the named counter, creating it seeded (last-issued = seed) on first use.
	 * The row is held under a pessimistic write lock for the duration of the transaction, so concurrent
	 * nodes serialise and never hand out the same number.
	 */
	private long next(String name, long seed) {
		NumberSequence sequence = repository.findByNameForUpdate(name).orElse(null);
		if (sequence == null) {
			try {
				// First ever use — seed the counter with the LAST number already used elsewhere, so the
				// first issued number is seed + 1.
				sequence = repository.saveAndFlush(NumberSequence.builder().name(name).currentValue(seed).build());
			} catch (DataIntegrityViolationException raceLost) {
				// A concurrent node created it first — re-read under the lock.
				sequence = repository.findByNameForUpdate(name).orElseThrow(() -> raceLost);
			}
		}
		sequence.setCurrentValue(sequence.getCurrentValue() + 1);
		repository.saveAndFlush(sequence);
		return sequence.getCurrentValue();
	}
}
