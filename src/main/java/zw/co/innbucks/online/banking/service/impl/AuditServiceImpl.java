package zw.co.innbucks.online.banking.service.impl;

import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.dto.AuditSearchCriteria;
import zw.co.innbucks.online.banking.domain.model.AuditLog;
import zw.co.innbucks.online.banking.repository.AuditLogRepository;
import zw.co.innbucks.online.banking.service.AuditService;

import java.io.ByteArrayOutputStream;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AuditServiceImpl implements AuditService {

	private final AuditLogRepository auditLogRepository;

	/** Same format the UI shows, so an exported CSV and the screen never disagree. */
	private static final DateTimeFormatter EXPORT_DATE = DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm:ss");

	/** Leading characters a spreadsheet reads as "evaluate me". TAB and CR count — they are stripped first. */
	private static final String FORMULA_TRIGGERS = "=+-@\t\r";

	/** Rows fetched per round-trip when building an export. */
	private static final int EXPORT_PAGE_SIZE = 1_000;

	/** Hard ceiling on one export. Reached, the CSV says so — a silently truncated audit export lies. */
	private static final int EXPORT_MAX_ROWS = 50_000;

	@Override
	@SneakyThrows
	public Page<AuditLog> search(AuditSearchCriteria criteria, Pageable pageable) {

		validateRange(criteria);

		var sorted = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
				Sort.by(Sort.Direction.DESC, "created"));

		return auditLogRepository.findAll(toSpecification(criteria), sorted);
	}

	@Override
	public Optional<AuditLog> get(String id) {

		return auditLogRepository.findById(id);
	}

	@Override
	@SneakyThrows
	public byte[] exportCsv(AuditSearchCriteria criteria) {

		validateRange(criteria);

		var out = new ByteArrayOutputStream();

		try (var writer = new PrintWriter(new OutputStreamWriter(out, StandardCharsets.UTF_8))) {

			writer.println("When,Action,Category,Result,User,Full name,Client,Resource type,Resource id,"
					+ "IP address,Failure reason,Details");

			int written = 0;
			int page = 0;
			Page<AuditLog> current;

			// Paged, not findAll: a month of audit records will not fit comfortably in memory, and an
			// export that OOMs the app to answer an auditor is a poor trade.
			do {
				current = auditLogRepository.findAll(toSpecification(criteria),
						PageRequest.of(page, EXPORT_PAGE_SIZE, Sort.by(Sort.Direction.DESC, "created")));

				for (AuditLog auditLog : current.getContent()) {
					if (written == EXPORT_MAX_ROWS) {
						break;
					}
					writer.println(toCsvRow(auditLog));
					written++;
				}

				page++;
			} while (current.hasNext() && written < EXPORT_MAX_ROWS);

			if (written == EXPORT_MAX_ROWS && current.getTotalElements() > EXPORT_MAX_ROWS) {
				// NEVER truncate an audit export silently — the reader would take the file for the whole
				// story. Say it in the file itself AND in the log.
				writer.printf("# TRUNCATED: showing the %d most recent of %d matching records. "
								+ "Narrow the date range to export the rest.%n",
						EXPORT_MAX_ROWS, current.getTotalElements());
				log.warn("Audit export truncated at {} rows of {} matching records", EXPORT_MAX_ROWS,
						current.getTotalElements());
			}
		}

		return out.toByteArray();
	}

	private void validateRange(AuditSearchCriteria criteria) throws ValidationException {

		if (criteria.exceedsMaxRange()) {
			throw new ValidationException(String.format(
					"Search a window of %d days or less. Narrow the dates and try again.",
					AuditSearchCriteria.MAX_RANGE_DAYS));
		}
	}

	/**
	 * The date range comes FIRST and is always present — it is what lets PostgreSQL prune to the
	 * monthly partitions the window touches instead of reading every one of them.
	 */
	private Specification<AuditLog> toSpecification(AuditSearchCriteria criteria) {

		return (root, query, builder) -> {

			var predicates = new ArrayList<Predicate>();

			predicates.add(builder.between(root.get("created"), criteria.from(), criteria.to()));

			if (StringUtils.hasText(criteria.getUsername())) {
				predicates.add(builder.like(builder.lower(root.get("username")),
						"%" + criteria.getUsername().toLowerCase() + "%"));
			}
			if (StringUtils.hasText(criteria.getUserId())) {
				predicates.add(builder.equal(root.get("userId"), criteria.getUserId()));
			}
			if (StringUtils.hasText(criteria.getParticipantId())) {
				predicates.add(builder.equal(root.get("participantId"), criteria.getParticipantId()));
			}
			if (criteria.getAction() != null) {
				predicates.add(builder.equal(root.get("action"), criteria.getAction()));
			}
			if (criteria.getCategory() != null) {
				predicates.add(builder.equal(root.get("category"), criteria.getCategory()));
			}
			if (criteria.getResult() != null) {
				predicates.add(builder.equal(root.get("result"), criteria.getResult()));
			}
			if (StringUtils.hasText(criteria.getResourceId())) {
				predicates.add(builder.equal(root.get("resourceId"), criteria.getResourceId()));
			}
			if (StringUtils.hasText(criteria.getIpAddress())) {
				predicates.add(builder.equal(root.get("ipAddress"), criteria.getIpAddress()));
			}

			// The screen's single search box: whoever did it, what they did it to, or where from.
			if (StringUtils.hasText(criteria.getSearch())) {
				String term = "%" + criteria.getSearch().toLowerCase() + "%";
				predicates.add(builder.or(
						builder.like(builder.lower(root.get("username")), term),
						builder.like(builder.lower(root.get("userFullName")), term),
						builder.like(builder.lower(root.get("resourceId")), term),
						builder.like(builder.lower(root.get("ipAddress")), term)));
			}

			return builder.and(predicates.toArray(new Predicate[0]));
		};
	}

	private String toCsvRow(AuditLog auditLog) {

		return String.join(",",
				quote(auditLog.getCreated() == null ? "" : auditLog.getCreated().format(EXPORT_DATE)),
				quote(String.valueOf(auditLog.getAction())),
				quote(String.valueOf(auditLog.getCategory())),
				quote(String.valueOf(auditLog.getResult())),
				quote(auditLog.getUsername()),
				quote(auditLog.getUserFullName()),
				quote(auditLog.getParticipantName()),
				quote(auditLog.getResourceType()),
				quote(auditLog.getResourceId()),
				quote(auditLog.getIpAddress()),
				quote(auditLog.getFailureReason()),
				quote(auditLog.getDetails()));
	}

	/**
	 * CSV quoting. The details column is JSON — full of commas and quotes — so this is not optional;
	 * without it every exported row would shear into the wrong columns.
	 *
	 * Quoting alone does NOT stop a spreadsheet treating a cell as a formula — Excel evaluates
	 * =…/+…/-…/@… however the cell was quoted. And this file is built out of strings an attacker
	 * chooses: the username on a LOGIN_FAILED row is whatever was typed into the login box by someone
	 * who never had to authenticate. So the export is a delivery mechanism, aimed squarely at the one
	 * person guaranteed to open it on a bank workstation — the auditor investigating the attack.
	 * Neutralise the cell by prefixing it, which spreadsheets read as "this is text".
	 */
	private String quote(String value) {

		if (value == null) {
			return "";
		}

		String escaped = value.replace("\"", "\"\"");

		if (!escaped.isEmpty() && FORMULA_TRIGGERS.indexOf(escaped.charAt(0)) >= 0) {
			escaped = "'" + escaped;
		}

		return "\"" + escaped + "\"";
	}
}
