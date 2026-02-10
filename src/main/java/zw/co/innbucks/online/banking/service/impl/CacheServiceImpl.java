package zw.co.innbucks.online.banking.service.impl;

import com.hazelcast.core.HazelcastInstance;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import zw.co.innbucks.core.dto.profile.BankDto;
import zw.co.innbucks.core.dto.profile.StatementDto;
import zw.co.innbucks.online.banking.service.CacheService;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class CacheServiceImpl implements CacheService {

	final                HazelcastInstance hazelcastInstance;
	private static final String            BANKS_CACHE               = "available-banks";
	private static final String            BANKS_CACHE_KEY           = "all";
	private static final String            STATEMENT_DATA_CACHE      = "statement-data";
	private static final String            STATEMENT_REFERENCE_CACHE = "statement-references";

	@Override
	public Optional<List<BankDto>> getBanks() {

		List<BankDto> banks = hazelcastInstance.<String, List<BankDto>>getMap(BANKS_CACHE).get(BANKS_CACHE_KEY);
		return Optional.ofNullable(banks);
	}

	@Override
	public void cacheBanks(List<BankDto> banks) {

		hazelcastInstance.<String, List<BankDto>>getMap(BANKS_CACHE).put(BANKS_CACHE_KEY, banks);
	}

	@Override
	public void cacheFullStatement(String reference, StatementDto statementDto) {

		getStatementDataCache().put(reference, statementDto);
	}

	@Override
	public void cacheStatementReference(String statementKey, String reference) {

		getStatementReferenceCache().put(statementKey, reference);
	}

	@Override
	public void removeStatementReference(String reference) {

		getStatementReferenceCache().remove(reference);
	}

	@Override
	public Optional<StatementDto> getFullStatement(String reference) {

		StatementDto statementDto = getStatementDataCache().getOrDefault(reference, null);
		return !Objects.isNull(statementDto) ? Optional.of(statementDto) : Optional.empty();
	}

	@Override
	public Optional<String> getStatementReference(String referenceKey) {

		String reference = getStatementReferenceCache().getOrDefault(referenceKey, null);
		return StringUtils.hasText(reference) ? Optional.of(reference) : Optional.empty();
	}

	private Map<String, StatementDto> getStatementDataCache() {

		return hazelcastInstance.getMap(STATEMENT_DATA_CACHE);

	}

	private Map<String, String> getStatementReferenceCache() {

		return hazelcastInstance.getMap(STATEMENT_REFERENCE_CACHE);

	}
}
