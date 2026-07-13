package zw.co.innbucks.online.banking.service.impl;

import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import zw.co.innbucks.core.util.Util;
import zw.co.innbucks.online.banking.domain.dto.InternationalBankCsvLine;
import zw.co.innbucks.online.banking.domain.model.InternationalBank;
import zw.co.innbucks.online.banking.repository.InternationalBankRepository;
import zw.co.innbucks.online.banking.service.InternationalBankService;
import zw.co.innbucks.online.banking.util.ServiceUtils;

import java.io.InputStream;
import java.util.HashSet;
import java.util.List;

@Slf4j
@Service
@Transactional
@RequiredArgsConstructor
public class InternationalBankServiceImpl implements InternationalBankService {

	private static final int MAX_SEARCH_RESULTS = 50;

	private final InternationalBankRepository repository;

	@Override
	public List<InternationalBank> search(String query, int limit) {

		Pageable pageable = PageRequest.of(0, clampLimit(limit), Sort.by("bankName").ascending());

		if (!StringUtils.hasText(query)) {
			return repository.findAllBy(pageable).getContent();
		}
		return repository.search(ServiceUtils.escapeLikeWildcards(query.trim()), pageable).getContent();
	}

	@Override
	@SneakyThrows
	public int importCsv(InputStream csv) {

		List<InternationalBankCsvLine> lines = Util.readCsv(InternationalBankCsvLine.class, csv, true);

		// In-file dedupe — directory exports routinely repeat a SWIFT per branch row.
		var seenSwiftCodes = new HashSet<String>();
		int imported = 0;
		int skipped = 0;

		for (InternationalBankCsvLine line : lines) {
			if (!StringUtils.hasText(line.getSwiftCode())
					|| !StringUtils.hasText(line.getBankName())
					|| !StringUtils.hasText(line.getCountry())) {
				skipped++;
				continue;
			}

			var swiftCode = line.getSwiftCode().trim().toUpperCase();
			if (!seenSwiftCodes.add(swiftCode)
					|| repository.findFirstBySwiftCodeIgnoreCase(swiftCode).isPresent()) {
				skipped++;
				continue;
			}

			repository.save(InternationalBank.builder()
					.swiftCode(swiftCode)
					.bankName(line.getBankName().trim())
					.country(line.getCountry().trim())
					.city(StringUtils.hasText(line.getCity()) ? line.getCity().trim() : null)
					.branch(StringUtils.hasText(line.getBranch()) ? line.getBranch().trim() : null)
					.build());
			imported++;
		}

		log.info("International bank import: {} imported, {} skipped (blank/duplicate)", imported, skipped);
		return imported;
	}

	private int clampLimit(int limit) {
		return Math.max(1, Math.min(limit, MAX_SEARCH_RESULTS));
	}
}
