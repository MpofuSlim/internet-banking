package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.server.ResponseStatusException;
import zw.co.innbucks.core.dto.AccountDetailsDto;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.core.dto.profile.StatementDto;
import zw.co.innbucks.online.banking.domain.enums.ReportType;
import zw.co.innbucks.online.banking.service.ApprovalTierService;
import zw.co.innbucks.online.banking.service.BatchService;
import zw.co.innbucks.online.banking.service.CacheService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.ServiceRequestBatchService;
import zw.co.innbucks.online.banking.service.ServiceRequestService;
import zw.co.innbucks.online.banking.service.TransactionService;
import zw.co.innbucks.online.banking.support.MockSecurityContextExtension;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

/**
 * Statement downloads are fetched from the Hazelcast cache by reference ALONE — these
 * tests lock in the owner check that stops one client downloading another client's
 * statement by replaying a leaked or guessed reference.
 */
@ExtendWith({MockitoExtension.class, MockSecurityContextExtension.class})
class FileExportServiceImplTest {

	@Mock private CacheService cacheService;
	@Mock private BatchService batchService;
	@Mock private TransactionService transactionService;
	@Mock private ParticipantService participantService;
	@Mock private ServiceRequestService serviceRequestService;
	@Mock private ServiceRequestBatchService serviceRequestBatchService;
	@Mock private ApprovalTierService approvalTierService;

	private FileExportServiceImpl service;

	@BeforeEach
	void setUp() {
		service = new FileExportServiceImpl(cacheService, batchService, transactionService,
				participantService, serviceRequestService, serviceRequestBatchService, approvalTierService);
	}

	@Nested
	@DisplayName("generateAccountStatement() ownership")
	class StatementOwnership {

		private StatementDto statement(String ownerParticipantId) {
			var accountDetails = new AccountDetailsDto();
			accountDetails.setAccountNumber("1000000001");
			accountDetails.setMobileNumber("");
			accountDetails.setFirstName("John");
			accountDetails.setLastName("Smith");
			accountDetails.setCurrency(Currency.ZWG);

			Map<String, Object> additionalData = new HashMap<>();
			if (ownerParticipantId != null) {
				additionalData.put(CacheService.STATEMENT_OWNER_TAG, ownerParticipantId);
			}

			return StatementDto.builder()
					.reference("ref-1")
					.startDate(LocalDateTime.now().minusDays(7))
					.endDate(LocalDateTime.now())
					.generatedDate(LocalDateTime.now())
					.transactions(new ArrayList<>())
					.additionalData(additionalData)
					.accountDetails(accountDetails)
					.build();
		}

		@Test
		void ownerCanDownloadTheirStatement() {
			when(cacheService.getFullStatement("ref-1"))
					.thenReturn(Optional.of(statement(TestFixtures.PARTICIPANT_ID)));

			var stream = service.generateAccountStatement("acc-1", "ref-1", ReportType.CSV);

			assertThat(stream).isNotNull();
		}

		@Test
		void anotherParticipantsStatementIsRejected() {
			when(cacheService.getFullStatement("ref-1"))
					.thenReturn(Optional.of(statement("someone-else")));

			assertThatThrownBy(() -> service.generateAccountStatement("acc-1", "ref-1", ReportType.CSV))
					.isInstanceOf(ResponseStatusException.class)
					.hasMessageContaining("Failed to locate requested statement");
		}

		// Statements cached before the owner tag existed carry no owner — reject them too
		// (secure default; regenerating the statement re-caches it with the tag).
		@Test
		void untaggedStatementIsRejected() {
			when(cacheService.getFullStatement("ref-1"))
					.thenReturn(Optional.of(statement(null)));

			assertThatThrownBy(() -> service.generateAccountStatement("acc-1", "ref-1", ReportType.CSV))
					.isInstanceOf(ResponseStatusException.class);
		}

		@Test
		void missingStatementIsRejected() {
			when(cacheService.getFullStatement("ref-1")).thenReturn(Optional.empty());

			assertThatThrownBy(() -> service.generateAccountStatement("acc-1", "ref-1", ReportType.CSV))
					.isInstanceOf(ResponseStatusException.class);
		}
	}
}
