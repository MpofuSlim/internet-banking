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
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.RtgsStpThresholdDto;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.NotificationStatus;
import zw.co.innbucks.online.banking.domain.enums.RtgsReportCsvHeader;
import zw.co.innbucks.online.banking.domain.enums.TranType;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.domain.model.Transaction;
import zw.co.innbucks.online.banking.repository.TransactionRepository;
import zw.co.innbucks.online.banking.service.BackOfficeRtgsService;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.util.ResponseCodes;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.PrintWriter;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

@Slf4j
@Service
@Transactional
@RequiredArgsConstructor
public class BackOfficeRtgsServiceImpl implements BackOfficeRtgsService {

	final TransactionRepository transactionRepository;
	final SystemSettingService  systemSettingService;

	private static final DateTimeFormatter CSV_DATE_FORMAT = DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm:ss");

	@Override
	public boolean requiresManualReview(Transaction transaction, Participant participant) {

		// Check 1: Participant flagged for manual review
		if (!participant.isRtgsStpEnabled()) {
			log.info("Transaction {} requires manual review: participant {} has rtgsStpEnabled=false",
					transaction.getReference(), participant.getName());
			return true;
		}

		// Check 2: Amount exceeds threshold for currency
		List<RtgsStpThresholdDto> thresholds = systemSettingService.getRtgsStpThresholds();
		String transactionCurrency = String.valueOf(transaction.getCurrency());

		Optional<RtgsStpThresholdDto> threshold = thresholds.stream()
				.filter(t -> t.getCurrency().equalsIgnoreCase(transactionCurrency))
				.findFirst();

		if (threshold.isPresent()) {
			BigDecimal thresholdAmount = threshold.get().getAmount();
			if (transaction.getAmount().compareTo(thresholdAmount) > 0) {
				log.info("Transaction {} requires manual review: amount {} exceeds {} threshold of {}",
						transaction.getReference(), transaction.getAmount(), transactionCurrency, thresholdAmount);
				return true;
			}
		}

		return false;
	}

	@Override
	public Page<Transaction> getRtgsTransactions(
			Collection<NotificationStatus> statuses,
			String reference,
			LocalDateTime fromDate,
			LocalDateTime toDate,
			Pageable pageable) {

		boolean hasReference = StringUtils.isNotBlank(reference);
		boolean hasDateRange = fromDate != null && toDate != null;

		if (hasReference && hasDateRange) {
			return transactionRepository.findAllByTypeAndExtendedTypeAndNotificationStatusInAndReferenceContainingIgnoreCaseAndProcessedBetween(
					TranType.TRANSFER,
					ExtendedType.RTGS,
					statuses,
					reference,
					fromDate,
					toDate,
					pageable);
		} else if (hasReference) {
			return transactionRepository.findAllByTypeAndExtendedTypeAndNotificationStatusInAndReferenceContainingIgnoreCase(
					TranType.TRANSFER,
					ExtendedType.RTGS,
					statuses,
					reference,
					pageable);
		} else if (hasDateRange) {
			return transactionRepository.findAllByTypeAndExtendedTypeAndNotificationStatusInAndProcessedBetween(
					TranType.TRANSFER,
					ExtendedType.RTGS,
					statuses,
					fromDate,
					toDate,
					pageable);
		} else {
			return transactionRepository.findAllByTypeAndExtendedTypeAndNotificationStatusIn(
					TranType.TRANSFER,
					ExtendedType.RTGS,
					statuses,
					pageable);
		}
	}

	@Override
	public ActionResponseDto approveForTrustlink(String transactionId, String reviewedBy) {

		var transactionOpt = transactionRepository.findById(transactionId);

		if (transactionOpt.isEmpty()) {
			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.INVALID_REQUEST)
					.responseDescription("Transaction not found")
					.build();
		}

		var transaction = transactionOpt.get();

		if (transaction.getNotificationStatus() != NotificationStatus.PENDING_REVIEW) {
			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.INVALID_REQUEST)
					.responseDescription("Transaction is not pending review")
					.build();
		}

		transaction.setNotificationStatus(NotificationStatus.PENDING);
		transaction.setNotificationReviewedBy(reviewedBy);
		transaction.setNotificationReviewedAt(LocalDateTime.now());

		transactionRepository.save(transaction);

		log.info("Transaction {} approved for Trustlink by {}", transaction.getReference(), reviewedBy);

		return ActionResponseDto.builder()
				.responseCode(ResponseCodes.SUCCESS)
				.responseDescription("Transaction approved for STP submission")
				.build();
	}

	@Override
	public ActionResponseDto rejectTrustlinkNotification(String transactionId, String reviewedBy, String reason) {

		if (StringUtils.isBlank(reason)) {
			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.INVALID_REQUEST)
					.responseDescription("Rejection reason is required")
					.build();
		}

		var transactionOpt = transactionRepository.findById(transactionId);

		if (transactionOpt.isEmpty()) {
			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.INVALID_REQUEST)
					.responseDescription("Transaction not found")
					.build();
		}

		var transaction = transactionOpt.get();

		if (transaction.getNotificationStatus() != NotificationStatus.PENDING_REVIEW) {
			return ActionResponseDto.builder()
					.responseCode(ResponseCodes.INVALID_REQUEST)
					.responseDescription("Transaction is not pending review")
					.build();
		}

		transaction.setNotificationStatus(NotificationStatus.REVIEW_REJECTED);
		transaction.setNotificationReviewedBy(reviewedBy);
		transaction.setNotificationReviewedAt(LocalDateTime.now());
		transaction.setNotificationReviewReason(reason);

		transactionRepository.save(transaction);

		log.info("Transaction {} Trustlink notification rejected by {} - reason: {}",
				transaction.getReference(), reviewedBy, reason);

		return ActionResponseDto.builder()
				.responseCode(ResponseCodes.SUCCESS)
				.responseDescription("STP submission rejected")
				.build();
	}

	@SneakyThrows
	@Override
	public InputStream generateRtgsCsvReport(LocalDateTime fromDate, LocalDateTime toDate) {

		List<NotificationStatus> allStatuses = List.of(
				NotificationStatus.PENDING,
				NotificationStatus.SUBMITTED,
				NotificationStatus.PENDING_REVIEW,
				NotificationStatus.REVIEW_REJECTED
		);

		var transactions = transactionRepository.findAllByTypeAndExtendedTypeAndNotificationStatusInAndProcessedBetween(
				TranType.TRANSFER,
				ExtendedType.RTGS,
				allStatuses,
				fromDate,
				toDate,
				Pageable.unpaged()
		);

		String dateSuffix = fromDate.toLocalDate() + "-to-" + toDate.toLocalDate();
		Map<zw.co.innbucks.core.dto.enums.Currency, List<Transaction>> byCurrency =
				new HashMap<>(transactions.getContent().stream().collect(Collectors.groupingBy(Transaction::getCurrency)));

		try (var out = new ByteArrayOutputStream();
		     var zipOut = new ZipOutputStream(out)) {

			// Always include USD and ZWG entries (headers-only if no data)
			byCurrency.putIfAbsent(zw.co.innbucks.core.dto.enums.Currency.USD, List.of());
			byCurrency.putIfAbsent(zw.co.innbucks.core.dto.enums.Currency.ZWG, List.of());

			byCurrency.forEach((currency, trans) -> writeCsvEntry(zipOut, currency, trans, dateSuffix));

			zipOut.finish();
			return new ByteArrayInputStream(out.toByteArray());

		} catch (Exception e) {
			log.error("Error generating RTGS CSV report", e);
			throw new ValidationException("Failed to generate RTGS CSV report");
		}
	}

	@SneakyThrows
	private void writeCsvEntry(ZipOutputStream zipOut, zw.co.innbucks.core.dto.enums.Currency currency,
	                           List<Transaction> transactions, String dateSuffix) {

		String entryName = String.format("RTGS-%s-Transactions-%s.csv", currency.name(), dateSuffix);
		zipOut.putNextEntry(new ZipEntry(entryName));

		var csvOut = new ByteArrayOutputStream();
		try (var csvPrinter = new CSVPrinter(new PrintWriter(csvOut),
				CSVFormat.DEFAULT.builder().setHeader(RtgsReportCsvHeader.class).build())) {

			transactions.stream()
					.sorted(Comparator.comparing(Transaction::getProcessed,
							Comparator.nullsLast(Comparator.naturalOrder())))
					.forEach(tran -> {
						try {
							csvPrinter.printRecord(
									tran.getProcessed() != null ? tran.getProcessed().format(CSV_DATE_FORMAT) : "",
									StringUtils.defaultString(tran.getSourceAccountName()),
									tran.getSourceAccount(),
									tran.getCurrency(),
									tran.getAmount(),
									tran.getBeneficiaryBankName(),
									tran.getBeneficiaryAccount(),
									tran.getBeneficiaryName(),
									tran.getNarration(),
									tran.getReference()
							);
						} catch (Exception e) {
							log.error("Error writing CSV record for transaction {}", tran.getReference(), e);
						}
					});

			csvPrinter.flush();
		}

		zipOut.write(csvOut.toByteArray());
		zipOut.closeEntry();
	}
}
