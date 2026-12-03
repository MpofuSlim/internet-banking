package zw.co.innbucks.online.banking.service.impl.handler;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.audit.AuditEvent;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.domain.dto.ClientAccountDto;
import zw.co.innbucks.online.banking.domain.dto.IndividualOnboardingDto;
import zw.co.innbucks.online.banking.domain.dto.ParticipantDto;
import zw.co.innbucks.online.banking.domain.dto.bulk.BulkAccountDto;
import zw.co.innbucks.online.banking.domain.dto.bulk.BulkCorporateOnboardingPayload;
import zw.co.innbucks.online.banking.domain.dto.bulk.BulkCorporateRowDto;
import zw.co.innbucks.online.banking.domain.dto.bulk.BulkIndividualOnboardingPayload;
import zw.co.innbucks.online.banking.domain.dto.bulk.BulkIndividualRowDto;
import zw.co.innbucks.online.banking.domain.dto.bulk.BulkRowOutcomeDto;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeOperation;
import zw.co.innbucks.online.banking.domain.enums.ParticipantType;
import zw.co.innbucks.online.banking.domain.mapper.ClientAccountMapper;
import zw.co.innbucks.online.banking.domain.mapper.ParticipantMapper;
import zw.co.innbucks.online.banking.domain.model.BackOfficeChangeRequest;
import zw.co.innbucks.online.banking.repository.ParticipantRepository;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.IndividualOnboardingService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.impl.UserService;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * What happens once a checker approves a file of clients (bulk onboarding).
 *
 * <p>Each row is exactly what the single screens do, in the same order and through the same services:
 * individuals through {@code IndividualOnboardingService} (profile, login, the one set-password email),
 * corporates through {@code ParticipantService.post} (the "create a corporate" call), then every
 * account through {@code ClientAccountService.post} with the details the BANK gave at check time.
 *
 * <p><b>One transaction per row, never one for the file.</b> Creating a login sends its set-password
 * email before the transaction commits, so rolling a whole file back after row 150 would leave 149
 * people holding links to accounts that no longer exist. Per row, a row either lands whole (profile,
 * login and accounts) or not at all, and the outcome of every row is kept on the request. If any row
 * does not land, the request ends FAILED, naming each such row; the rows that landed stay.
 */
@Slf4j
public final class BulkOnboardingChangeHandlers {

	private BulkOnboardingChangeHandlers() {
	}

	/** Outcome summary length cap: the failure message lists rows, and a file holds up to 200. */
	private static final int MAX_LISTED_FAILURES = 10;

	/** Shared machinery: row transactions, account links, the outcome record. */
	abstract static class BulkHandler extends AbstractBackOfficeChangeHandler {

		private final PlatformTransactionManager transactionManager;
		private final ClientAccountService       clientAccountService;
		private final ClientAccountMapper        clientAccountMapper;

		BulkHandler(ObjectMapper objectMapper, PlatformTransactionManager transactionManager,
		            ClientAccountService clientAccountService, ClientAccountMapper clientAccountMapper) {
			super(objectMapper);
			this.transactionManager = transactionManager;
			this.clientAccountService = clientAccountService;
			this.clientAccountMapper = clientAccountMapper;
		}

		interface RowWork {
			String apply() throws Exception;
		}

		/** Thrown out of the row's transaction callback so a checked failure still rolls the row back. */
		private static final class RowFailure extends RuntimeException {
			RowFailure(Exception cause) {
				super(cause);
			}
		}

		/** Runs one row in a transaction of its own and reports what became of it. */
		protected BulkRowOutcomeDto applyRow(int row, String displayName, RowWork work) {
			var template = new TransactionTemplate(transactionManager);
			template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
			try {
				var clientId = template.execute(status -> {
					try {
						return work.apply();
					} catch (RuntimeException e) {
						throw e;
					} catch (Exception e) {
						throw new RowFailure(e);
					}
				});
				return BulkRowOutcomeDto.builder().row(row).displayName(displayName).applied(true)
						.clientId(clientId).build();
			} catch (Exception e) {
				var cause = e instanceof RowFailure ? e.getCause() : e;
				String why;
				if (cause instanceof ValidationException) {
					why = cause.getMessage();
				} else {
					log.error("Bulk onboarding row {} ({}) could not be applied", row, displayName, cause);
					why = "It could not be applied; the error is in the server log";
				}
				return BulkRowOutcomeDto.builder().row(row).displayName(displayName).applied(false)
						.message(why).build();
			}
		}

		/** The link-account handler's call, once per account; the first account is the default. */
		protected void linkAccounts(String clientId, List<BulkAccountDto> accounts) throws ValidationException {
			if (accounts == null) {
				return;
			}
			for (int i = 0; i < accounts.size(); i++) {
				var account = accounts.get(i);
				var dto = ClientAccountDto.builder()
						.accountNumber(account.getAccountNumber())
						.name(account.getName())
						.accountType(account.getAccountType())
						.currency(account.getCurrency())
						.mobileNumber(account.getMobileNumber())
						.defaultAccount(i == 0)
						.readOnlyAccount(false)
						.clientId(clientId)
						.build();
				clientAccountService.post(clientAccountMapper.mapToDomain(dto));
			}
		}

		/** Keeps every row's outcome on the request, then fails it — naming the rows — if any did not land. */
		protected String finish(BackOfficeChangeRequest request, List<BulkRowOutcomeDto> outcomes)
				throws ValidationException {
			request.setOutcome(json(outcomes));
			var failed = outcomes.stream().filter(outcome -> !outcome.isApplied()).toList();
			if (failed.isEmpty()) {
				return null;
			}
			var listed = failed.stream().limit(MAX_LISTED_FAILURES)
					.map(outcome -> String.format("row %d (%s): %s", outcome.getRow(), outcome.getDisplayName(),
							outcome.getMessage()))
					.collect(Collectors.joining("; "));
			var more = failed.size() > MAX_LISTED_FAILURES
					? String.format("; and %d more", failed.size() - MAX_LISTED_FAILURES) : "";
			throw new ValidationException(String.format("%d of %d rows were not applied (the other rows were): %s%s",
					failed.size(), outcomes.size(), listed, more));
		}
	}

	@Component
	static class BulkOnboardIndividuals extends BulkHandler {

		private final IndividualOnboardingService onboardingService;
		private final UserService                 userService;
		private final PendingUsernameGuard        pendingUsernames;

		BulkOnboardIndividuals(ObjectMapper objectMapper, PlatformTransactionManager transactionManager,
		                       ClientAccountService clientAccountService, ClientAccountMapper clientAccountMapper,
		                       IndividualOnboardingService onboardingService, UserService userService,
		                       PendingUsernameGuard pendingUsernames) {
			super(objectMapper, transactionManager, clientAccountService, clientAccountMapper);
			this.onboardingService = onboardingService;
			this.userService = userService;
			this.pendingUsernames = pendingUsernames;
		}

		@Override
		public BackOfficeOperation operation() {
			return BackOfficeOperation.BULK_ONBOARD_INDIVIDUALS;
		}

		/**
		 * At capture, the same two checks as a single onboarding, for every username in the file: the
		 * upload's check ran them a moment ago, but another officer can take a name in between.
		 */
		@Override
		public void validate(BackOfficeChangeRequest request) throws ValidationException {
			var rows = rows(request);
			if (rows.isEmpty()) {
				throw new ValidationException("The file has no rows");
			}
			for (var row : rows) {
				var username = row.getUsername();
				if (username != null && !userService.isUsernameAvailable(username)) {
					throw new ValidationException(String.format("Row %d: the username %s is already taken",
							row.getRow(), username));
				}
				pendingUsernames.requireNotPending(username);
			}
		}

		@Override
		public String execute(BackOfficeChangeRequest request) throws ValidationException {
			var outcomes = new ArrayList<BulkRowOutcomeDto>();
			for (var row : rows(request)) {
				var name = String.format("%s %s (%s)", row.getFirstName(), row.getLastName(), row.getUsername());
				outcomes.add(applyRow(row.getRow(), name, () -> {
					var dto = new IndividualOnboardingDto();
					dto.setFirstName(row.getFirstName());
					dto.setLastName(row.getLastName());
					dto.setEmail(row.getEmail());
					dto.setMsisdn(row.getMsisdn());
					dto.setUsername(row.getUsername());
					dto.setTransactionConfirmationEnabled(row.getTransactionConfirmationEnabled());
					var participant = onboardingService.onboardIndividual(dto);
					linkAccounts(participant.getId(), row.getAccounts());
					return participant.getId();
				}));
			}
			return finish(request, outcomes);
		}

		private List<BulkIndividualRowDto> rows(BackOfficeChangeRequest request) {
			var payload = payload(request, BulkIndividualOnboardingPayload.class);
			return payload.getRows() == null ? List.of() : payload.getRows();
		}
	}

	@Component
	static class BulkOnboardCorporates extends BulkHandler {

		private static final String AUDIT_RESOURCE_TYPE = "Participant";

		private final ParticipantService    participantService;
		private final ParticipantMapper     participantMapper;
		private final ParticipantRepository participantRepository;
		private final PendingUsernameGuard  pendingNames;
		private final AuditEventPublisher   auditEventPublisher;

		BulkOnboardCorporates(ObjectMapper objectMapper, PlatformTransactionManager transactionManager,
		                      ClientAccountService clientAccountService, ClientAccountMapper clientAccountMapper,
		                      ParticipantService participantService, ParticipantMapper participantMapper,
		                      ParticipantRepository participantRepository, PendingUsernameGuard pendingNames,
		                      AuditEventPublisher auditEventPublisher) {
			super(objectMapper, transactionManager, clientAccountService, clientAccountMapper);
			this.participantService = participantService;
			this.participantMapper = participantMapper;
			this.participantRepository = participantRepository;
			this.pendingNames = pendingNames;
			this.auditEventPublisher = auditEventPublisher;
		}

		@Override
		public BackOfficeOperation operation() {
			return BackOfficeOperation.BULK_ONBOARD_CORPORATES;
		}

		@Override
		public void validate(BackOfficeChangeRequest request) throws ValidationException {
			var rows = rows(request);
			if (rows.isEmpty()) {
				throw new ValidationException("The file has no rows");
			}
			for (var row : rows) {
				if (participantRepository.findFirstByNameAndParticipantType(row.getName(), ParticipantType.CORPORATE) != null) {
					throw new ValidationException(String.format("Row %d: a corporate named %s already exists",
							row.getRow(), row.getName()));
				}
				pendingNames.requireCorporateNameNotPending(row.getName());
			}
		}

		@Override
		public String execute(BackOfficeChangeRequest request) throws ValidationException {
			var outcomes = new ArrayList<BulkRowOutcomeDto>();
			for (var row : rows(request)) {
				outcomes.add(applyRow(row.getRow(), row.getName(), () -> {
					// The same DTO the corporates screen posts, through the same mapper and service.
					var created = participantService.post(participantMapper.mapToDomain(ParticipantDto.builder()
							.name(row.getName())
							.email(row.getEmail())
							.authType(row.getAuthType())
							.participantType(ParticipantType.CORPORATE)
							.build()));
					linkAccounts(created.getId(), row.getAccounts());
					publishOnboarded(created.getId(), row);
					return created.getId();
				}));
			}
			return finish(request, outcomes);
		}

		/**
		 * The single "create a corporate" call records nothing of its own (an empty shell). A file row
		 * links accounts too, so who admitted this company, with which accounts, is recorded — inside
		 * the row's transaction, so a row that rolls back leaves no success behind.
		 */
		private void publishOnboarded(String clientId, BulkCorporateRowDto row) {
			var event = AuditEvent.builder()
					.action(AuditAction.CLIENT_ONBOARDED)
					.result(AuditResult.SUCCESS)
					.resourceType(AUDIT_RESOURCE_TYPE)
					.resourceId(clientId)
					.build();
			event.with("clientName", row.getName());
			event.with("clientType", ParticipantType.CORPORATE.name());
			event.with("email", row.getEmail());
			event.with("authType", row.getAuthType() == null ? null : row.getAuthType().name());
			event.with("accounts", row.getAccounts() == null ? List.of()
					: row.getAccounts().stream().map(BulkAccountDto::getAccountNumber).toList());
			event.with("source", "bulk file, row " + row.getRow());
			auditEventPublisher.publish(event);
		}

		private List<BulkCorporateRowDto> rows(BackOfficeChangeRequest request) {
			var payload = payload(request, BulkCorporateOnboardingPayload.class);
			return payload.getRows() == null ? List.of() : payload.getRows();
		}
	}
}
