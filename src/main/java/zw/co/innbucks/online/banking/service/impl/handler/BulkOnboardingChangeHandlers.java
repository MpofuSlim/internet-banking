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
import zw.co.innbucks.online.banking.repository.BackOfficeChangeRequestRepository;
import zw.co.innbucks.online.banking.repository.ClientAccountRepository;
import zw.co.innbucks.online.banking.repository.ParticipantRepository;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.IndividualOnboardingService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.impl.ClientChangeNotices;
import zw.co.innbucks.online.banking.service.impl.UserService;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * What happens once a checker approves a file of clients (bulk onboarding).
 *
 * <p>Each row is what the single screens do, in the same order and through the same services:
 * individuals through {@code IndividualOnboardingService} (profile, login, the one set-password email),
 * corporates through {@code ParticipantService.post} (the "create a corporate" call), then every
 * account through {@code ClientAccountService.post} with the details the BANK gave at check time.
 *
 * <p><b>One transaction per row, never one for the file.</b> A row's profile, login and accounts land
 * together or not at all, and every row's outcome is kept on the request — saved after EACH row, so a
 * file interrupted part-way still says which rows landed. If any row does not land, the request ends
 * FAILED, naming each such row; the rows that landed stay.
 *
 * <p>The one thing a rollback cannot take back is the set-password email: {@code UserService.post}
 * sends it while the row's transaction is still open. So everything that can refuse a row is checked
 * BEFORE the login is created (the accounts are re-checked as unlinked first), leaving only database
 * failures between the email and the commit.
 */
@Slf4j
public final class BulkOnboardingChangeHandlers {

	private BulkOnboardingChangeHandlers() {
	}

	/** The failure message lists rows; a file holds up to 200. */
	private static final int MAX_LISTED_FAILURES = 10;

	/** Shared machinery: row transactions, account checks and links, the outcome record, the trail. */
	abstract static class BulkHandler extends AbstractBackOfficeChangeHandler {

		private final PlatformTransactionManager        transactionManager;
		private final ClientAccountService              clientAccountService;
		private final ClientAccountMapper               clientAccountMapper;
		private final ClientAccountRepository           clientAccountRepository;
		private final BackOfficeChangeRequestRepository requestRepository;
		protected final AuditEventPublisher             auditEventPublisher;

		BulkHandler(ObjectMapper objectMapper, PlatformTransactionManager transactionManager,
		            ClientAccountService clientAccountService, ClientAccountMapper clientAccountMapper,
		            ClientAccountRepository clientAccountRepository, BackOfficeChangeRequestRepository requestRepository,
		            AuditEventPublisher auditEventPublisher) {
			super(objectMapper);
			this.transactionManager = transactionManager;
			this.clientAccountService = clientAccountService;
			this.clientAccountMapper = clientAccountMapper;
			this.clientAccountRepository = clientAccountRepository;
			this.requestRepository = requestRepository;
			this.auditEventPublisher = auditEventPublisher;
		}

		interface RowWork {
			String apply() throws Exception;
		}

		/** Carries a checked failure out of the row's transaction callback so the row still rolls back. */
		private static final class RowFailure extends RuntimeException {
			RowFailure(Exception cause) {
				super(cause);
			}
		}

		private TransactionTemplate newTransaction() {
			var template = new TransactionTemplate(transactionManager);
			template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
			return template;
		}

		/** Runs one row in a transaction of its own and reports what became of it. */
		protected BulkRowOutcomeDto applyRow(BackOfficeChangeRequest request, int row, String displayName,
		                                     RowWork work) {
			try {
				var clientId = newTransaction().execute(status -> {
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
				var refusal = refusalIn(e);
				String why;
				if (refusal != null) {
					why = refusal.getMessage();
				} else {
					log.error("Bulk onboarding row {} ({}) could not be applied", row, displayName, e);
					why = "It could not be applied; the error is in the server log";
				}
				var details = new LinkedHashMap<String, Object>();
				details.put("operation", request.getOperation() == null ? null : request.getOperation().name());
				details.put("requestId", request.getId());
				details.put("row", row);
				details.put("client", displayName);
				auditEventPublisher.publishFailure(AuditAction.BULK_ONBOARDING_ROW_FAILED, why, details);
				return BulkRowOutcomeDto.builder().row(row).displayName(displayName).applied(false)
						.message(why).build();
			}
		}

		/**
		 * The refusal a row ended on, wherever it sits in the chain. Through a Spring proxy, a checked
		 * exception the method does not declare arrives wrapped (UndeclaredThrowableException), and the
		 * row's own wrapper adds another layer — the officer must still read the refusal itself.
		 */
		static ValidationException refusalIn(Throwable failure) {
			for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
				if (cause instanceof ValidationException refusal) {
					return refusal;
				}
				if (cause.getCause() == cause) {
					break;
				}
			}
			return null;
		}

		/**
		 * Refuses the row, before anything is created, when an account has been linked to some client
		 * since the file was checked — the check refused that, and it must still hold at apply time.
		 */
		protected void requireUnlinked(List<BulkAccountDto> accounts) throws ValidationException {
			if (accounts == null) {
				return;
			}
			for (var account : accounts) {
				if (!clientAccountRepository.findAllByAccountNumber(account.getAccountNumber()).isEmpty()) {
					throw new ValidationException(String.format(
							"The account %s has been linked to another client since the file was checked",
							account.getAccountNumber()));
				}
			}
		}

		/** The link-account handler's call, once per account (the first is the default), then the record. */
		protected void linkAccounts(String clientId, BulkOnboardingRow row) throws ValidationException {
			var accounts = row.accounts() == null ? List.<BulkAccountDto>of() : row.accounts();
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
			// Inside the row's transaction: a SUCCESS waits for the commit, so a rolled-back row leaves none.
			var event = AuditEvent.builder()
					.action(AuditAction.CLIENT_ACCOUNTS_LINKED)
					.result(AuditResult.SUCCESS)
					.resourceType("Participant")
					.resourceId(clientId)
					.build();
			event.with("client", row.displayName());
			event.with("accounts", accounts.stream().map(BulkAccountDto::getAccountNumber).toList());
			event.with("holders", accounts.stream().map(BulkAccountDto::getName).toList());
			event.with("source", "onboarding file, row " + row.row());
			auditEventPublisher.publish(event);
		}

		/** What the outcome holds: an object (the request mapper reads objects), one entry per row. */
		private String outcomeJson(List<BulkRowOutcomeDto> outcomes) {
			Map<String, Object> outcome = new LinkedHashMap<>();
			outcome.put("rows", outcomes);
			return json(outcome);
		}

		/** Saves the outcome so far, in its own transaction, when the request has been saved (queued). */
		protected void recordProgress(BackOfficeChangeRequest request, List<BulkRowOutcomeDto> outcomes) {
			if (request.getId() == null) {
				return; // applied inline with the second-person check off: there is no stored request
			}
			try {
				var json = outcomeJson(outcomes);
				newTransaction().executeWithoutResult(status -> requestRepository.updateOutcome(request.getId(), json));
			} catch (Exception e) {
				log.warn("Could not record bulk onboarding progress on request {}: {}", request.getId(), e.getMessage());
			}
		}

		/** Keeps every row's outcome on the request, then fails it — naming the rows — if any did not land. */
		protected String finish(BackOfficeChangeRequest request, List<BulkRowOutcomeDto> outcomes)
				throws ValidationException {
			request.setOutcome(outcomeJson(outcomes));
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

	/** What both row kinds share, for linking and recording. */
	record BulkOnboardingRow(int row, String displayName, List<BulkAccountDto> accounts) {
	}

	@Component
	static class BulkOnboardIndividuals extends BulkHandler {

		private final IndividualOnboardingService onboardingService;
		private final UserService                 userService;
		private final PendingUsernameGuard        pendingUsernames;

		BulkOnboardIndividuals(ObjectMapper objectMapper, PlatformTransactionManager transactionManager,
		                       ClientAccountService clientAccountService, ClientAccountMapper clientAccountMapper,
		                       ClientAccountRepository clientAccountRepository,
		                       BackOfficeChangeRequestRepository requestRepository, AuditEventPublisher auditEventPublisher,
		                       IndividualOnboardingService onboardingService, UserService userService,
		                       PendingUsernameGuard pendingUsernames) {
			super(objectMapper, transactionManager, clientAccountService, clientAccountMapper, clientAccountRepository,
					requestRepository, auditEventPublisher);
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
				outcomes.add(applyRow(request, row.getRow(), name, () -> {
					requireUnlinked(row.getAccounts());
					var dto = new IndividualOnboardingDto();
					dto.setFirstName(row.getFirstName());
					dto.setLastName(row.getLastName());
					dto.setEmail(row.getEmail());
					dto.setMsisdn(row.getMsisdn());
					dto.setUsername(row.getUsername());
					dto.setTransactionConfirmationEnabled(row.getTransactionConfirmationEnabled());
					var participant = onboardingService.onboardIndividual(dto);
					linkAccounts(participant.getId(), new BulkOnboardingRow(row.getRow(), name, row.getAccounts()));
					return participant.getId();
				}));
				recordProgress(request, outcomes);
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

		private final ParticipantService    participantService;
		private final ParticipantMapper     participantMapper;
		private final ParticipantRepository participantRepository;
		private final PendingUsernameGuard  pendingNames;
		private final ClientChangeNotices   clientNotices;

		BulkOnboardCorporates(ObjectMapper objectMapper, PlatformTransactionManager transactionManager,
		                      ClientAccountService clientAccountService, ClientAccountMapper clientAccountMapper,
		                      ClientAccountRepository clientAccountRepository,
		                      BackOfficeChangeRequestRepository requestRepository, AuditEventPublisher auditEventPublisher,
		                      ParticipantService participantService, ParticipantMapper participantMapper,
		                      ParticipantRepository participantRepository, PendingUsernameGuard pendingNames,
		                      ClientChangeNotices clientNotices) {
			super(objectMapper, transactionManager, clientAccountService, clientAccountMapper, clientAccountRepository,
					requestRepository, auditEventPublisher);
			this.participantService = participantService;
			this.participantMapper = participantMapper;
			this.participantRepository = participantRepository;
			this.pendingNames = pendingNames;
			this.clientNotices = clientNotices;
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
				outcomes.add(applyRow(request, row.getRow(), row.getName(), () -> {
					requireUnlinked(row.getAccounts());
					// The same DTO the corporates screen posts, through the same mapper and service.
					var created = participantService.post(participantMapper.mapToDomain(ParticipantDto.builder()
							.name(row.getName())
							.email(row.getEmail())
							.authType(row.getAuthType())
							.participantType(ParticipantType.CORPORATE)
							.build()));
					publishOnboarded(created.getId(), row);
					linkAccounts(created.getId(), new BulkOnboardingRow(row.getRow(), row.getName(), row.getAccounts()));
					// Registered inside the row's own transaction, so it goes out when THIS row commits —
					// a company whose row rolls back is never told it was registered.
					clientNotices.sendAfterCommit(List.of(clientNotices.corporateRegistered(row.getName(), row.getEmail(),
							row.getAccounts() == null ? List.of()
									: row.getAccounts().stream().map(BulkAccountDto::getAccountNumber).toList())));
					return created.getId();
				}));
				recordProgress(request, outcomes);
			}
			return finish(request, outcomes);
		}

		/**
		 * The single "create a corporate" call records nothing (an empty shell). A file row is a real
		 * onboarding, so who admitted this company is recorded — inside the row's transaction, so a row
		 * that rolls back leaves no success behind.
		 */
		private void publishOnboarded(String clientId, BulkCorporateRowDto row) {
			var event = AuditEvent.builder()
					.action(AuditAction.CLIENT_ONBOARDED)
					.result(AuditResult.SUCCESS)
					.resourceType("Participant")
					.resourceId(clientId)
					.build();
			event.with("clientName", row.getName());
			event.with("clientType", ParticipantType.CORPORATE.name());
			event.with("email", row.getEmail());
			event.with("authType", row.getAuthType() == null ? null : row.getAuthType().name());
			event.with("source", "onboarding file, row " + row.getRow());
			auditEventPublisher.publish(event);
		}

		private List<BulkCorporateRowDto> rows(BackOfficeChangeRequest request) {
			var payload = payload(request, BulkCorporateOnboardingPayload.class);
			return payload.getRows() == null ? List.of() : payload.getRows();
		}
	}
}
