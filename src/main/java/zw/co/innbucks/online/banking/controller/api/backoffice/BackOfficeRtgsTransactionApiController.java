package zw.co.innbucks.online.banking.controller.api.backoffice;

import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import zw.co.innbucks.core.util.PageUtil;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.dto.DataTableDto;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.RejectTrustlinkRequest;
import zw.co.innbucks.online.banking.domain.dto.TransactionDto;
import zw.co.innbucks.online.banking.domain.enums.NotificationStatus;
import zw.co.innbucks.online.banking.domain.mapper.TransactionMapper;
import zw.co.innbucks.online.banking.repository.TransactionRepository;
import zw.co.innbucks.online.banking.service.BackOfficeRtgsService;
import zw.co.innbucks.online.banking.service.FileExportService;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;

import static org.springframework.http.ResponseEntity.ok;
import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

@Slf4j
@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/back-office/transactions/rtgs")
public class BackOfficeRtgsTransactionApiController {

	private final BackOfficeRtgsService backOfficeRtgsService;
	private final TransactionMapper    transactionMapper;
	private final TransactionRepository transactionRepository;
	private final FileExportService    fileExportService;
	private final SystemSettingService systemSettingService;

	@GetMapping
	ResponseEntity<DataTableDto<TransactionDto>> getRtgsTransactions(
			@RequestParam("draw") int draw,
			@RequestParam("start") int start,
			@RequestParam("length") int length,
			@RequestParam(value = "status", required = false) NotificationStatus status,
			@RequestParam(value = "reference", required = false) String reference,
			@RequestParam(value = "fromDate", required = false)
			@DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
			@RequestParam(value = "toDate", required = false)
			@DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate) {

		Pageable pageable = PageUtil.toPageable(start, length, "processed");

		List<NotificationStatus> statuses;
		if (status != null) {
			statuses = List.of(status);
		} else {
			statuses = Arrays.asList(
					NotificationStatus.PENDING,
					NotificationStatus.SUBMITTED,
					NotificationStatus.PENDING_REVIEW,
					NotificationStatus.NOT_REQUIRED,
					NotificationStatus.REVIEW_REJECTED
			);
		}

		LocalDateTime fromDateTime = fromDate != null ? fromDate.atStartOfDay() : null;
		LocalDateTime toDateTime = toDate != null ? toDate.atTime(LocalTime.MAX) : null;

		Page<zw.co.innbucks.online.banking.domain.model.Transaction> transactionsPage =
				backOfficeRtgsService.getRtgsTransactions(statuses, reference, fromDateTime, toDateTime, pageable);

		DataTableDto<TransactionDto> dataTable = DataTableDto.<TransactionDto>builder()
				.draw(draw)
				.start(start)
				.recordsTotal(transactionsPage.getTotalElements())
				.recordsFiltered(transactionsPage.getTotalElements())
				.data(transactionMapper.mapFromDomainList(transactionsPage.getContent()))
				.build();

		return ResponseEntity.ok(dataTable);
	}

	@PostMapping("/{transactionId}/approve")
	ResponseEntity<ActionResponseDto> approveForTrustlink(@PathVariable String transactionId) {
		String reviewedBy = WebUtil.getUserFullName();
		var response = backOfficeRtgsService.approveForTrustlink(transactionId, reviewedBy);
		return ResponseEntity.ok(response);
	}

	@PostMapping("/{transactionId}/reject")
	ResponseEntity<ActionResponseDto> rejectTrustlinkNotification(
			@PathVariable String transactionId,
			@RequestBody RejectTrustlinkRequest request) {
		String reviewedBy = WebUtil.getUserFullName();
		var response = backOfficeRtgsService.rejectTrustlinkNotification(transactionId, reviewedBy, request.getReason());
		return ResponseEntity.ok(response);
	}

	@SneakyThrows
	@GetMapping("/{transactionId}/report")
	ResponseEntity<Resource> downloadConfirmation(@PathVariable String transactionId) {

		var transactionOpt = transactionRepository.findById(transactionId);

		if (transactionOpt.isEmpty()) {
			throw new ValidationException("Transaction not found");
		}

		var stream = fileExportService.generateTransactionConfirmation(transactionOpt.get());
		var file = new InputStreamResource(stream);
		var filename = String.format("Payment-Confirmation-%s.pdf", LocalDateTime.now());

		return ok()
				.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + filename)
				.contentType(MediaType.parseMediaType("application/pdf"))
				.body(file);
	}

	@SneakyThrows
	@GetMapping("/download")
	ResponseEntity<Resource> downloadCsvReport(
			@RequestParam("fromDate") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
			@RequestParam("toDate") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate) {

		// Validate date range against the live ceiling — the same value the page hands the picker
		// (RTGS_REVIEW_MAX_RANGE_DAYS in admin System Settings; changes bite without a restart).
		if (fromDate.isAfter(toDate)) {
			throw new ValidationException("From date cannot be after to date");
		}

		int maxRangeDays = systemSettingService.getRtgsReviewMaxRangeDays();
		if (ChronoUnit.DAYS.between(fromDate, toDate) > maxRangeDays) {
			throw new ValidationException(String.format("Date range cannot exceed %d days", maxRangeDays));
		}

		LocalDateTime fromDateTime = fromDate.atStartOfDay();
		LocalDateTime toDateTime = toDate.atTime(LocalTime.MAX);

		var stream = backOfficeRtgsService.generateRtgsCsvReport(fromDateTime, toDateTime);
		var file = new InputStreamResource(stream);
		var filename = String.format("RTGS-Transactions-%s-to-%s.zip", fromDate, toDate);

		return ok()
				.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=" + filename)
				.contentType(MediaType.parseMediaType("application/zip"))
				.body(file);
	}
}
