package zw.co.innbucks.online.banking.service.impl;

import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import zw.co.innbucks.core.dto.trustlink.SwiftMessageDetailDto;
import zw.co.innbucks.core.dto.trustlink.SwiftMessagePageDto;
import zw.co.innbucks.core.dto.trustlink.SwiftMessageSummaryDto;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.rest.client.TrustlinkClient;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.StpMessageReportCsvHeader;
import zw.co.innbucks.online.banking.service.BackOfficeStpMessageService;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static zw.co.innbucks.online.banking.util.FileUtils.sanitizeCsvValue;

/**
 * Read-only proxy onto trustlink-integration's STP message search. No audit events for the reads:
 * this mirrors every other back office VIEW page — the trail records what people DO, and reading a
 * list is already covered by the access log. The one exception is {@link #exportCsv}: a download is
 * a copy of the traffic leaving the system, so it IS a recorded act.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BackOfficeStpMessageServiceImpl implements BackOfficeStpMessageService {

	/** Matches the upstream cap; asking for more only earns a 400 from trustlink. */
	private static final int MAX_PAGE_SIZE = 200;

	/** Hard ceiling on one export. Reached, the CSV says so — a silently truncated extract lies. */
	static final int EXPORT_MAX_ROWS = 50_000;

	private static final DateTimeFormatter CSV_DATE_FORMAT = DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm");
	private static final DateTimeFormatter CSV_DAY_FORMAT = DateTimeFormatter.ofPattern("dd MMM yyyy");

	private static final String UPSTREAM_UNAVAILABLE =
			"STP messages are unavailable at the moment, please try again later.";
	private static final String NOT_FOUND =
			"That STP message could not be found.";

	private final TrustlinkClient trustlinkClient;
	private final AuditEventPublisher auditEventPublisher;

	@Override
	public SwiftMessagePageDto searchMessages(int page, int size, LocalDate from, LocalDate to, String direction,
	                                          String status, String currency, String reference, String account,
	                                          String bic) throws ValidationException {

		var safePage = Math.max(page, 0);
		var safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);

		return call("search page " + safePage, () -> trustlinkClient.searchSwiftMessages(
				safePage, safeSize, from, to,
				trimmed(direction), trimmed(status), trimmed(currency),
				trimmed(reference), trimmed(account), trimmed(bic),
				// Amount banding is on the upstream contract but not on this screen yet — the filter row
				// stays short enough to use. Wire it here when the page grows the inputs.
				null, null));
	}

	@Override
	public SwiftMessageDetailDto getMessage(String id) throws ValidationException {

		if (!StringUtils.hasText(id)) {
			throw new ValidationException("STP message id is required");
		}

		return call("detail " + id, () -> trustlinkClient.getSwiftMessage(id));
	}

	@Override
	@SneakyThrows
	public byte[] exportCsv(LocalDate from, LocalDate to, String direction, String status, String currency,
	                        String reference, String account, String bic) throws ValidationException {

		var out = new ByteArrayOutputStream();
		int written = 0;
		long totalMatching = 0;

		try (var csvPrinter = new CSVPrinter(new PrintWriter(new OutputStreamWriter(out, StandardCharsets.UTF_8)),
				// The comment marker exists solely for the truncation notice below.
				CSVFormat.DEFAULT.builder().setHeader(StpMessageReportCsvHeader.class).setCommentMarker('#').build())) {

			int page = 0;
			int lastPageRows;

			// Paged, not one giant ask: trustlink caps a page at 200 rows, so a single-shot export is
			// not even possible — and looping keeps this app's memory flat on a wide window.
			do {
				var current = searchMessages(page, MAX_PAGE_SIZE, from, to, direction, status, currency,
						reference, account, bic);

				List<SwiftMessageSummaryDto> rows = current != null && current.getContent() != null
						? current.getContent() : List.of();
				totalMatching = current != null ? current.getTotalElements() : 0;
				lastPageRows = rows.size();

				for (var message : rows) {
					if (written == EXPORT_MAX_ROWS) {
						break;
					}
					printRow(csvPrinter, message);
					written++;
				}

				page++;
				// A short page is the last page — the upstream page DTO carries no hasNext.
			} while (written < EXPORT_MAX_ROWS && lastPageRows == MAX_PAGE_SIZE);

			if (written == EXPORT_MAX_ROWS && totalMatching > EXPORT_MAX_ROWS) {
				// NEVER truncate silently — the reader would take the file for the whole story.
				// Say it in the file itself AND in the log.
				csvPrinter.printComment(String.format(
						"TRUNCATED: showing the %d most recent of %d matching messages. "
								+ "Narrow the filters to export the rest.", EXPORT_MAX_ROWS, totalMatching));
				log.warn("STP message export truncated at {} rows of {} matching messages",
						EXPORT_MAX_ROWS, totalMatching);
			}
		}

		// The export leaves the building — a copy of client accounts and names now exists outside
		// the system. Record it before handing the file over.
		var details = new LinkedHashMap<String, Object>();
		details.put("from", from);
		details.put("to", to);
		details.put("direction", trimmed(direction));
		details.put("status", trimmed(status));
		details.put("currency", trimmed(currency));
		details.put("reference", trimmed(reference));
		details.put("account", trimmed(account));
		details.put("bic", trimmed(bic));
		details.put("rows", written);
		details.put("matching", totalMatching);
		auditEventPublisher.publishSuccess(AuditAction.STP_MESSAGES_EXPORTED, "SwiftMessage", null, details);

		return out.toByteArray();
	}

	/**
	 * One summary row, column-for-column with {@link StpMessageReportCsvHeader}. Every cell is
	 * routed through {@code sanitizeCsvValue} so upstream free text (sender/beneficiary names come
	 * off the wire) cannot smuggle a spreadsheet formula that executes when ops opens the file.
	 */
	private void printRow(CSVPrinter csvPrinter, SwiftMessageSummaryDto message) throws IOException {

		csvPrinter.printRecord(Stream.of(
				message.getCreated() != null ? message.getCreated().format(CSV_DATE_FORMAT) : "",
				message.getDirection(),
				message.getMessageType(),
				message.getPaymentReference(),
				message.getSystemReference(),
				message.getCurrency(),
				message.getAmount(),
				message.getValueDate() != null ? message.getValueDate().format(CSV_DAY_FORMAT) : "",
				message.getSenderAccount(),
				message.getSenderName(),
				message.getSenderBankSwiftCode(),
				message.getBeneficiaryAccount(),
				message.getBeneficiaryName(),
				message.getBeneficiaryBankSwiftCode(),
				message.getStatus(),
				message.getResubmitCount(),
				message.getResponseCode(),
				message.getResponseDescription())
				.map(value -> sanitizeCsvValue(value))
				.toArray());
	}

	/** Blank filter boxes must reach the upstream as absent, not as an empty-string "contains". */
	private String trimmed(String value) {

		return StringUtils.hasText(value) ? value.trim() : null;
	}

	/**
	 * Runs one trustlink call and converts anything it throws into the exception the controller
	 * layer already surfaces as a readable message. A 404 (stale deep link to a removed message)
	 * says "not found", not "unavailable" — see {@link TrustlinkCalls}.
	 */
	private <T> T call(String description, Supplier<T> upstreamCall) throws ValidationException {

		return TrustlinkCalls.call(log, "STP message " + description, UPSTREAM_UNAVAILABLE, NOT_FOUND, upstreamCall);
	}
}
