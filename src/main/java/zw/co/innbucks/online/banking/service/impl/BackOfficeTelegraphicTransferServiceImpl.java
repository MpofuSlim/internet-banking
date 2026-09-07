package zw.co.innbucks.online.banking.service.impl;

import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.apache.commons.lang3.StringUtils;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import zw.co.innbucks.core.exception.ResourceNotFoundException;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.dto.BackOfficeReviewDto;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeReviewStatus;
import zw.co.innbucks.online.banking.domain.enums.RecipientList;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.OwnerType;
import zw.co.innbucks.online.banking.domain.enums.ReviewActorType;
import zw.co.innbucks.online.banking.domain.enums.ReviewResourceType;
import zw.co.innbucks.online.banking.domain.enums.ReviewVisibility;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.enums.TelegraphicTransferReportCsvHeader;
import zw.co.innbucks.online.banking.domain.model.BackOfficeReview;
import zw.co.innbucks.online.banking.domain.model.TelegraphicTransferRequest;
import zw.co.innbucks.online.banking.domain.model.Transaction;
import zw.co.innbucks.online.banking.repository.TelegraphicTransferRequestRepository;
import zw.co.innbucks.online.banking.repository.TransactionRepository;
import zw.co.innbucks.online.banking.service.AttachmentService;
import zw.co.innbucks.online.banking.service.BackOfficeReviewService;
import zw.co.innbucks.online.banking.service.BackOfficeTelegraphicTransferService;
import zw.co.innbucks.online.banking.service.FileExportService;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.service.TransactionService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.util.List;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.PrintWriter;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.Comparator;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static zw.co.innbucks.online.banking.util.FileUtils.sanitizeCsvValue;
import static zw.co.innbucks.online.banking.util.ServiceUtils.getTelegraphicTransferApprovedEmailNotification;
import static zw.co.innbucks.online.banking.util.ServiceUtils.getTelegraphicTransferClientRespondedEmailNotification;
import static zw.co.innbucks.online.banking.util.ServiceUtils.getTelegraphicTransferInfoRequestedEmailNotification;
import static zw.co.innbucks.online.banking.util.ServiceUtils.getTelegraphicTransferRejectedEmailNotification;
import static zw.co.innbucks.online.banking.util.ServiceUtils.getTelegraphicTransferSettledEmailNotification;

@Slf4j
@Service
// rollbackOn = Exception: core's ValidationException is CHECKED, and jakarta rolls back only on
// RuntimeException/Error by default — @SneakyThrows rethrows it unwrapped, so without this a failure
// AFTER the review is advanced (binding the SWIFT file, sending the client mail) would COMMIT a transfer
// marked settled with no SWIFT message attached. confirmSettlement's own requireState(APPROVED) then
// refuses every retry, leaving the row correctable only by hand.
@Transactional(rollbackOn = Exception.class)
@RequiredArgsConstructor
public class BackOfficeTelegraphicTransferServiceImpl implements BackOfficeTelegraphicTransferService {

	private static final DateTimeFormatter CSV_DATE_FORMAT = DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm");

	private final BackOfficeReviewService reviewService;
	private final TransactionService      transactionService;
	private final TransactionRepository   transactionRepository;
	private final TelegraphicTransferRequestRepository telegraphicTransferRequestRepository;
	private final NotificationService     notificationService;
	private final UserService             userService;
	private final AttachmentService       attachmentService;
	private final FileExportService       fileExportService;
	private final ServiceConfig           serviceConfig;
	private final SystemSettingService    systemSettingService;

	@Override
	public Page<BackOfficeReview> findReviews(Collection<BackOfficeReviewStatus> statuses,
			String reference, String participantName,
			LocalDateTime from, LocalDateTime to, Pageable pageable) {
		return reviewService.findReviews(ReviewResourceType.TELEGRAPHIC_TRANSFER,
				statuses, reference, participantName, from, to, pageable);
	}

	@Override
	@SneakyThrows
	public BackOfficeReview reviewFor(String transactionId) {
		return reviewService.findByResource(ReviewResourceType.TELEGRAPHIC_TRANSFER, transactionId)
				.orElseThrow(() -> new ResourceNotFoundException("No review found for this transaction"));
	}

	@Override
	public List<BackOfficeReviewDto> toDisplayRows(List<BackOfficeReview> reviews) {

		if (reviews.isEmpty()) {
			return List.of();
		}

		Map<String, Transaction> transactionsById = transactionRepository
				.findAllById(reviews.stream().map(BackOfficeReview::getResourceId).toList())
				.stream()
				.collect(Collectors.toMap(Transaction::getId, Function.identity()));

		// The TT form data is not a JPA association — bulk-attach it so the queue has the
		// destination-currency fallback for its amount column without a per-row query.
		telegraphicTransferRequestRepository.findByTransactionIdIn(transactionsById.keySet())
				.forEach(request -> {
					var transaction = transactionsById.get(request.getTransactionId());
					if (transaction != null) {
						transaction.setTelegraphicTransferRequest(request);
					}
				});

		return reviews.stream().map(review -> {
			var transaction = transactionsById.get(review.getResourceId());
			var telegraphicTransferRequest = transaction != null ? transaction.getTelegraphicTransferRequest() : null;
			var row = BackOfficeReviewDto.builder()
					.resourceType(review.getResourceType())
					.resourceId(review.getResourceId())
					.participantId(review.getParticipantId())
					.participantName(review.getParticipantName())
					.reference(review.getReference())
					.amount(transaction != null ? transaction.getAmount() : null)
					.currency(displayCurrency(transaction, telegraphicTransferRequest))
					.status(review.getStatus())
					.build();
			row.setId(review.getId());
			row.setCreated(review.getCreated());
			return row;
		}).toList();
	}

	/**
	 * Transaction.currency is what the amount is denominated in — the source account's currency or
	 * the destination currency, per the client's AmountBasis choice — so the queue must show it, or
	 * a deduct-from-account amount is labelled with a currency it is not in. Destination currency is
	 * only the fallback for a row missing its own (never null, so the list never renders the legacy
	 * stray "$" for a code-less amount).
	 */
	private String displayCurrency(Transaction transaction, TelegraphicTransferRequest telegraphicTransferRequest) {
		if (transaction != null && transaction.getCurrency() != null) {
			return transaction.getCurrency().name();
		}
		return telegraphicTransferRequest != null ? telegraphicTransferRequest.getDestinationCurrency() : null;
	}

	@Override
	public void process(String transactionId, String comment) {
		// Workflow + role gate live in the subsystem; the transaction stays AUTH_APPROVED.
		reviewService.process(reviewFor(transactionId).getId(), comment);
	}

	@Override
	public void approve(String transactionId, String comment) {

		reviewService.approve(reviewFor(transactionId).getId(), comment);

		// Approval AUTHORISES the wire; it does NOT complete it. The money only moves once International
		// Banking settle it off-system and confirm (confirmSettlement), so the transaction stays
		// AUTH_APPROVED ("submitted for processing" to the client) and is NOT marked COMPLETED here —
		// otherwise the client is told "Completed" hours before the funds actually leave (Round 2 UAT).
		var transaction = transaction(transactionId);
		transaction.setResponseDescription("Authorised by International Banking — awaiting settlement");
		transactionService.put(transaction);

		notifyClient(transaction,
				String.format("Telegraphic Transfer Approved - %s", transaction.getReference()),
				getTelegraphicTransferApprovedEmailNotification(transaction));
	}

	@Override
	@SneakyThrows
	public void confirmSettlement(String transactionId, String comment, List<String> swiftMessageSessionIds) {

		if (CollectionUtils.isEmpty(swiftMessageSessionIds)) {
			throw new ValidationException("The SWIFT message document is required to confirm settlement");
		}

		// Validate state (must be APPROVED) and advance to SETTLED first — a wrong-state confirmation
		// fails before any file is bound.
		reviewService.confirmSettlement(reviewFor(transactionId).getId(), comment);

		var transaction = transaction(transactionId);

		// Bind the SWIFT/MT103 proof to the transaction, stamped with the CLIENT's participant so it
		// appears in the client's own documents list and download (the upload was done by back office).
		for (String sessionId : swiftMessageSessionIds) {
			attachmentService.completeSession(sessionId, OwnerType.TRANSACTION, transactionId, transaction.getClientId());
		}

		transaction.setStatus(TranStatus.COMPLETED);
		transaction.setProcessed(LocalDateTime.now());
		// responseCode stays "003" deliberately — "000" means core-banking success, and the
		// client badge reads COMPLETED + non-000 TELEGRAPHIC as "PROCESSED" (not "completed":
		// the wire is on SWIFT, the beneficiary credit is still downstream).
		transaction.setResponseDescription("Telegraphic transfer settled by International Banking");
		transactionService.put(transaction);

		notifyClient(transaction,
				String.format("Telegraphic Transfer Processed - %s", transaction.getReference()),
				getTelegraphicTransferSettledEmailNotification(transaction));
	}

	@Override
	public void reject(String transactionId, String reason) {

		reviewService.reject(reviewFor(transactionId).getId(), reason);

		var transaction = transaction(transactionId);
		transaction.setStatus(TranStatus.REJECTED);
		transaction.setProcessed(LocalDateTime.now());
		transaction.setRejectedReason(reason);
		transaction.setRejectedBy(WebUtil.prependCurrentUser(transaction.getRejectedBy()));
		transactionService.put(transaction);

		notifyClient(transaction,
				String.format("Telegraphic Transfer Not Approved - %s", transaction.getReference()),
				getTelegraphicTransferRejectedEmailNotification(transaction, reason));
	}

	@Override
	public void requestInfo(String transactionId, String message) {

		reviewService.requestClientAction(reviewFor(transactionId).getId(), message);

		var transaction = transaction(transactionId);
		notifyClient(transaction,
				String.format("Action Required: Additional Information Needed - %s", transaction.getReference()),
				getTelegraphicTransferInfoRequestedEmailNotification(transaction, message));
	}

	@Override
	public void resume(String transactionId, String comment) {
		// Officer records an offline client response (phone/email).
		reviewService.resume(reviewFor(transactionId).getId(), comment, ReviewActorType.BACK_OFFICE);
	}

	@Override
	public void respondToInfo(String transactionId, String message, List<String> attachmentSessionIds) {

		var transaction = transaction(transactionId);

		// Bind any uploaded response documents to the transaction (TELEGRAPHIC_TRANSFER_RESPONSE category was
		// set when the client opened the upload session) before the review re-opens.
		if (!CollectionUtils.isEmpty(attachmentSessionIds)) {
			for (String sessionId : attachmentSessionIds) {
				attachmentService.completeSession(sessionId, OwnerType.TRANSACTION, transactionId);
			}
		}

		// CLIENT actor — the subsystem records a client-visible RESUMED event and returns the
		// review to PENDING_PROCESSING for the officer to re-review.
		reviewService.resume(reviewFor(transactionId).getId(), message, ReviewActorType.CLIENT);

		notifyBackOffice(transaction,
				String.format("Telegraphic Transfer - Client Response - %s", transaction.getReference()),
				getTelegraphicTransferClientRespondedEmailNotification(transaction, message));
	}

	@Override
	public void addNote(String transactionId, String note, ReviewVisibility visibility) {
		reviewService.addNote(reviewFor(transactionId).getId(), note, visibility);
	}

	@Override
	@SneakyThrows
	public InputStream generateTelegraphicTransferCsvReport(LocalDateTime from, LocalDateTime to) {

		var reviews = reviewService.findReviews(ReviewResourceType.TELEGRAPHIC_TRANSFER,
						null, null, null, from, to, Pageable.unpaged())
				.getContent();

		Map<String, Transaction> transactionsById = transactionRepository
				.findAllById(reviews.stream().map(BackOfficeReview::getResourceId).toList())
				.stream()
				.collect(Collectors.toMap(Transaction::getId, Function.identity()));

		// The TT form data is not a JPA association — bulk-attach it for the report cells
		// (destination currency, purpose, charge/payment type) in a single query.
		telegraphicTransferRequestRepository.findByTransactionIdIn(transactionsById.keySet())
				.forEach(request -> {
					var transaction = transactionsById.get(request.getTransactionId());
					if (transaction != null) {
						transaction.setTelegraphicTransferRequest(request);
					}
				});

		var csvOut = new ByteArrayOutputStream();
		try (var csvPrinter = new CSVPrinter(new PrintWriter(csvOut),
				CSVFormat.DEFAULT.builder().setHeader(TelegraphicTransferReportCsvHeader.class).build())) {

			reviews.stream()
					.sorted(Comparator.comparing(BackOfficeReview::getCreated,
							Comparator.nullsLast(Comparator.naturalOrder())))
					.forEach(review -> {
						var transaction = transactionsById.get(review.getResourceId());
						var telegraphicTransferRequest = transaction != null ? transaction.getTelegraphicTransferRequest() : null;
						try {
							// Every cell is routed through sanitizeCsvValue so client-controlled free text
							// (participant/beneficiary/bank names, purpose, narration) cannot smuggle a
							// spreadsheet formula that executes when International Banking opens the export —
							// the same formula-injection guard every other CSV export already applies.
							csvPrinter.printRecord(Stream.of(
									review.getCreated() != null ? review.getCreated().format(CSV_DATE_FORMAT) : "",
									StringUtils.defaultString(review.getParticipantName()),
									transaction != null ? transaction.getSourceAccount() : "",
									// funding_currency = Transaction.currency, the currency the amount is
									// denominated in (debit-side or beneficiary-side per amount_basis);
									// payment_currency = the wire's own currency (what the beneficiary receives).
									transaction != null && transaction.getCurrency() != null ? transaction.getCurrency().name() : "",
									telegraphicTransferRequest != null ? telegraphicTransferRequest.getDestinationCurrency() : "",
									transaction != null ? transaction.getAmount() : "",
									// Blank on wires captured before the amount-basis choice existed.
									telegraphicTransferRequest != null && telegraphicTransferRequest.getAmountBasis() != null
											? telegraphicTransferRequest.getAmountBasis().getLabel() : "",
									transaction != null ? StringUtils.defaultString(transaction.getBeneficiaryBankName()) : "",
									transaction != null ? StringUtils.defaultString(transaction.getBeneficiaryAccount()) : "",
									transaction != null ? StringUtils.defaultString(transaction.getBeneficiaryName()) : "",
									telegraphicTransferRequest != null ? StringUtils.defaultString(telegraphicTransferRequest.getBeneficiaryCountryName()) : "",
									transaction != null ? StringUtils.defaultString(transaction.getBeneficiaryBankSwiftCode()) : "",
									telegraphicTransferRequest != null && telegraphicTransferRequest.getSourceOfFunds() != null
											? telegraphicTransferRequest.getSourceOfFunds().getLabel() : "",
									telegraphicTransferRequest != null && telegraphicTransferRequest.getPurposeOfPayment() != null
											? telegraphicTransferRequest.getPurposeOfPayment().getLabel() : "",
									telegraphicTransferRequest != null ? telegraphicTransferRequest.getChargeType() : "",
									telegraphicTransferRequest != null ? telegraphicTransferRequest.getPaymentBasis() : "",
									// Blank on credit terms — the full/part split belongs to advance payments only.
									telegraphicTransferRequest != null ? telegraphicTransferRequest.getPaymentType() : "",
									transaction != null ? StringUtils.defaultString(transaction.getNarration()) : "",
									review.getStatus(),
									StringUtils.defaultString(review.getReference()))
									.map(value -> sanitizeCsvValue(value))
									.toArray());
						} catch (Exception e) {
							log.warn("Skipping TT CSV row for review {}: {}", review.getId(), e.getMessage());
						}
					});
		}

		return new ByteArrayInputStream(csvOut.toByteArray());
	}

	@Override
	@SneakyThrows
	public InputStream generateApplicationPdf(String transactionId) {

		var transaction = transaction(transactionId);   // loads + attaches the TT form details the PDF needs
		// Type guard — mirrors the client endpoint; without it any transaction id could mint a
		// bank-branded TT application document.
		if (ExtendedType.TELEGRAPHIC != transaction.getExtendedType()) {
			throw new ValidationException("This document is only available for telegraphic transfers");
		}
		return fileExportService.generateTelegraphicTransferApplication(transaction);
	}

	@SneakyThrows
	private Transaction transaction(String transactionId) {
		// TT details attached for the notification builders (destination currency in emails).
		return transactionService.withTelegraphicTransferDetails(transactionService.get(transactionId)
				.orElseThrow(() -> new ResourceNotFoundException("Failed to locate linked transaction")));
	}

	private void notifyClient(Transaction transaction, String subject, String content) {

		if (!systemSettingService.isTelegraphicTransferNotificationsEnabled()) {
			log.warn("TT notifications disabled — client NOT emailed for {}", transaction.getId());
			return;
		}

		var initiator = userService.get(transaction.getInitiatedBy());
		if (initiator.isEmpty() || !org.springframework.util.StringUtils.hasText(initiator.get().getEmail())) {
			log.warn("No initiator email for transaction {} — client NOT emailed", transaction.getId());
			return;
		}

		notificationService.sendEmail(new String[]{initiator.get().getEmail()}, subject, content, true);
	}

	private void notifyBackOffice(Transaction transaction, String subject, String content) {

		var recipients = systemSettingService.getRecipients(RecipientList.TELEGRAPHIC_TRANSFER_NOTIFICATION);
		if (!systemSettingService.isTelegraphicTransferNotificationsEnabled() || !recipients.hasTo()) {
			log.warn("TT notifications disabled or no recipients configured — back office NOT emailed for {}",
					transaction.getId());
			return;
		}

		notificationService.sendEmail(recipients.toArray(), recipients.ccArray(),
				subject, content, true);
	}
}
