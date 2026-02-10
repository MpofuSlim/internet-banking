package zw.co.innbucks.online.banking.service;

import org.springframework.scheduling.annotation.Async;
import zw.co.innbucks.core.dto.profile.BankDto;
import zw.co.innbucks.core.dto.profile.StatementDto;

import java.util.List;
import java.util.Optional;

public interface CacheService {

	Optional<List<BankDto>> getBanks();

	void cacheBanks(List<BankDto> banks);

	@Async
	void cacheFullStatement(String reference, StatementDto statementDto);

	@Async
	void cacheStatementReference(String statementKey, String reference);

	@Async
	void removeStatementReference(String reference);

	Optional<StatementDto> getFullStatement(String reference);

	Optional<String> getStatementReference(String referenceKey);

}
