package zw.co.innbucks.online.banking.service.impl;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import zw.co.innbucks.core.dto.trustlink.SwiftMessageDetailDto;
import zw.co.innbucks.core.dto.trustlink.SwiftMessagePageDto;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.rest.client.TrustlinkClient;
import zw.co.innbucks.online.banking.service.BackOfficeStpEntryService;

import java.time.LocalDate;
import java.util.function.Supplier;

/**
 * Read-only proxy onto trustlink-integration's STP entry search. No audit events: this mirrors
 * every other back office VIEW page — the trail records what people DO, and reading a list is
 * already covered by the access log.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BackOfficeStpEntryServiceImpl implements BackOfficeStpEntryService {

	/** Matches the upstream cap; asking for more only earns a 400 from trustlink. */
	private static final int MAX_PAGE_SIZE = 200;

	private static final String UPSTREAM_UNAVAILABLE =
			"STP entries are unavailable at the moment, please try again later.";

	private final TrustlinkClient trustlinkClient;

	@Override
	public SwiftMessagePageDto searchEntries(int page, int size, LocalDate from, LocalDate to, String direction,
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
	public SwiftMessageDetailDto getEntry(String id) throws ValidationException {

		if (!StringUtils.hasText(id)) {
			throw new ValidationException("STP entry id is required");
		}

		return call("detail " + id, () -> trustlinkClient.getSwiftMessage(id));
	}

	/** Blank filter boxes must reach the upstream as absent, not as an empty-string "contains". */
	private String trimmed(String value) {

		return StringUtils.hasText(value) ? value.trim() : null;
	}

	/**
	 * Runs one trustlink call and converts anything it throws into the exception the controller
	 * layer already surfaces as a readable message. Feign's own exceptions carry upstream URLs and
	 * response bodies — never worth putting in front of a user, always worth having in the log.
	 */
	private <T> T call(String description, Supplier<T> upstreamCall) throws ValidationException {

		try {
			return upstreamCall.get();
		} catch (Exception e) {
			log.error("Trustlink STP entry call failed [{}]: {}", description, e.getMessage(), e);
			throw new ValidationException(UPSTREAM_UNAVAILABLE);
		}
	}
}
