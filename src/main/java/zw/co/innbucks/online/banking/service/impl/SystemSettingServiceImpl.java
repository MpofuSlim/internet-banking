package zw.co.innbucks.online.banking.service.impl;

import com.fasterxml.jackson.core.type.TypeReference;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import jakarta.transaction.Transactional;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.jpa.AbstractJpaCrudService;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.core.util.Util;
import zw.co.innbucks.online.banking.audit.AuditEvent;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.dto.AccountBranchDto;
import zw.co.innbucks.online.banking.domain.dto.NotificationRecipients;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.domain.dto.RtgsStpThresholdDto;
import zw.co.innbucks.online.banking.domain.enums.RecipientList;
import zw.co.innbucks.online.banking.domain.model.SystemSetting;
import zw.co.innbucks.online.banking.repository.SystemSettingRepository;
import zw.co.innbucks.online.banking.service.SystemSettingService;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

@Slf4j
@Service
@Transactional
public class SystemSettingServiceImpl extends AbstractJpaCrudService<SystemSetting> implements SystemSettingService {

	private static final String RTGS_STP_THRESHOLDS_KEY = "RTGS_STP_THRESHOLDS";
	private static final String BRANCH_CODES_KEY        = "BRANCH_CODES";

	/** Every audit record about a system setting names it the same way. */
	private static final String AUDIT_RESOURCE_TYPE = "SystemSetting";

	// Invoice discounting keys — runtime-tunable risk + pricing parameters
	private static final String INVOICE_DISCOUNTING_MIN_TENOR_DAYS_KEY        = "INVOICE_DISCOUNTING_MIN_TENOR_DAYS";
	private static final String INVOICE_DISCOUNTING_MAX_INVOICE_AMOUNT_KEY    = "INVOICE_DISCOUNTING_MAX_INVOICE_AMOUNT";
	private static final String INVOICE_DISCOUNTING_MAX_INVOICE_AGE_DAYS_KEY  = "INVOICE_DISCOUNTING_MAX_INVOICE_AGE_DAYS";
	private static final String INVOICE_DISCOUNTING_RECOURSE_TERMS_KEY        = "INVOICE_DISCOUNTING_RECOURSE_TERMS";

	private static final int INVOICE_DISCOUNTING_MIN_TENOR_DAYS_DEFAULT = 7;

	// Screen date-window ceilings — one key per screen, each driving that screen's picker span,
	// search cap and CSV download cap together (see the interface's getters for the semantics)
	private static final String STP_MESSAGES_MAX_RANGE_DAYS_KEY         = "STP_MESSAGES_MAX_RANGE_DAYS";
	private static final String RTGS_REVIEW_MAX_RANGE_DAYS_KEY          = "RTGS_REVIEW_MAX_RANGE_DAYS";
	private static final String TELEGRAPHIC_TRANSFER_MAX_RANGE_DAYS_KEY = "TELEGRAPHIC_TRANSFER_MAX_RANGE_DAYS";
	private static final String INVOICE_DISCOUNTING_EXPORT_MAX_RANGE_DAYS_KEY =
			"INVOICE_DISCOUNTING_EXPORT_MAX_RANGE_DAYS";
	private static final int STP_MESSAGES_MAX_RANGE_DAYS_DEFAULT         = 31;
	private static final int RTGS_REVIEW_MAX_RANGE_DAYS_DEFAULT          = 31;
	// TT shipped allowing a quarter — the configurable default must not silently narrow it.
	private static final int TELEGRAPHIC_TRANSFER_MAX_RANGE_DAYS_DEFAULT = 92;
	private static final int INVOICE_DISCOUNTING_EXPORT_MAX_RANGE_DAYS_DEFAULT = 31;

	// Business rules moved off config-server — the serviceConfig value is the fallback for each
	// (see the interface for what belongs here and what deliberately does not)
	private static final String MAX_BENEFICIARIES_PER_CLIENT_KEY               = "MAX_BENEFICIARIES_PER_CLIENT";
	private static final String MAX_STATEMENT_DAYS_KEY                         = "MAX_STATEMENT_DAYS";
	private static final String MAX_USER_PENDING_ACTIONS_KEY                   = "MAX_USER_PENDING_ACTIONS";
	private static final String STANDING_ORDER_MAX_MONTHS_KEY                  = "STANDING_ORDER_MAX_MONTHS";
	private static final String STANDING_ORDER_MAX_OCCURRENCES_KEY             = "STANDING_ORDER_MAX_OCCURRENCES";
	private static final String DEPARTMENT_SEGREGATION_ENABLED_KEY             = "DEPARTMENT_SEGREGATION_ENABLED";
	private static final String RTGS_NOTIFICATIONS_ENABLED_KEY                 = "RTGS_NOTIFICATIONS_ENABLED";
	private static final String TELEGRAPHIC_TRANSFER_NOTIFICATIONS_ENABLED_KEY = "TELEGRAPHIC_TRANSFER_NOTIFICATIONS_ENABLED";
	private static final String SHOW_APPROVER_NAMES_TO_INITIATOR_KEY           = "SHOW_APPROVER_NAMES_TO_INITIATOR";
	private static final String AIRTIME_PRODUCTS_KEY                           = "AIRTIME_PRODUCTS";

	private static final TypeReference<Map<String, List<ServiceConfig.AirtimeProduct>>> AIRTIME_PRODUCTS_TYPE =
			new TypeReference<>() {};

	/**
	 * What a known key's value must look like, checked when the row is SAVED. The settings screen is
	 * generic, so without this a typo ("abc", "0", "ture") is accepted and audited, and only found at
	 * read time — where the getter falls back and writes a log line the admin never sees, leaving
	 * them certain the change took. Unknown keys stay free-form. A blank value is always allowed: it
	 * means "no override" and the getter falls back.
	 */
	private enum ValueShape {
		POSITIVE_INT {
			@Override
			void check(String key, String value) {
				int parsed;
				try {
					parsed = Integer.parseInt(value.trim());
				} catch (NumberFormatException e) {
					throw new IllegalArgumentException(key + " must be a whole number (for example 30), "
							+ "but got '" + value + "'");
				}
				if (parsed < 1) {
					throw new IllegalArgumentException(key + " must be at least 1, but got " + parsed
							+ ". Disable the setting instead of setting it to zero.");
				}
			}
		},
		POSITIVE_DECIMAL {
			@Override
			void check(String key, String value) {
				BigDecimal parsed;
				try {
					parsed = new BigDecimal(value.trim());
				} catch (NumberFormatException e) {
					throw new IllegalArgumentException(key + " must be a number (for example 1000000), "
							+ "but got '" + value + "'");
				}
				if (parsed.signum() <= 0) {
					throw new IllegalArgumentException(key + " must be greater than zero, but got " + parsed
							+ ". Disable the setting instead of setting it to zero.");
				}
			}
		},
		BOOLEAN {
			@Override
			void check(String key, String value) {
				var normalised = value.trim().toLowerCase(Locale.ROOT);
				if (!"true".equals(normalised) && !"false".equals(normalised)) {
					throw new IllegalArgumentException(key + " must be the word true or false, but got '"
							+ value + "'. To stop the override taking effect, disable the setting instead.");
				}
			}
		},
		AIRTIME_CATALOGUE {
			@Override
			void check(String key, String value) {
				Map<String, List<ServiceConfig.AirtimeProduct>> catalogue;
				try {
					catalogue = Util.getJacksonObjectMapper().readValue(value, AIRTIME_PRODUCTS_TYPE);
				} catch (Exception e) {
					// Jackson's own message names Java types and parser tokens — meaningless to the
					// admin editing the catalogue, so show the shape we want instead and keep the
					// parser detail in the log.
					log.warn("Setting {} failed to parse as an airtime catalogue: {}", key, e.getMessage());
					throw new IllegalArgumentException(key + " must be a JSON object of provider → product list, "
							+ "for example {\"NetOne\":[{\"displayName\":\"$1 bundle\",\"name\":\"BUNDLE_1\","
							+ "\"price\":100}]}");
				}
				if (catalogue == null) {
					throw new IllegalArgumentException(key + " must be a JSON object of provider → product list, "
							+ "and cannot be empty");
				}
				catalogue.forEach((provider, products) -> {
					if (products == null) {
						throw new IllegalArgumentException(key + ": provider '" + provider + "' has no product list");
					}
					products.forEach(product -> {
						if (product == null || !StringUtils.hasText(product.getName())
								|| !StringUtils.hasText(product.getDisplayName())) {
							throw new IllegalArgumentException(key + ": every product under provider '" + provider
									+ "' needs both a name and a displayName");
						}
						if (product.getPrice() <= 0) {
							throw new IllegalArgumentException(key + ": product '" + product.getName()
									+ "' under provider '" + provider + "' needs a price in cents greater than "
									+ "zero (100 = $1.00)");
						}
					});
				});
			}
		},
		EMAIL_LIST {
			@Override
			void check(String key, String value) {
				var addresses = splitEmailList(value);
				if (addresses.isEmpty()) {
					throw new IllegalArgumentException(key + " must hold at least one email address, separated "
							+ "by commas — for example ops@innbucks.co.zw, recon@innbucks.co.zw. Leave the value "
							+ "blank to fall back to the configured list.");
				}
				for (var address : addresses) {
					if (!isValidEmail(address)) {
						throw new IllegalArgumentException(key + ": '" + address + "' is not a valid email "
								+ "address. Use one plain address per entry (name@domain.co.zw), with no display name.");
					}
				}
			}
		};

		abstract void check(String key, String value);
	}

	private static final Map<String, ValueShape> VALUE_SHAPES = buildValueShapes();

	private static Map<String, ValueShape> buildValueShapes() {
		var shapes = new HashMap<>(Map.ofEntries(
			Map.entry(MAX_BENEFICIARIES_PER_CLIENT_KEY, ValueShape.POSITIVE_INT),
			Map.entry(MAX_STATEMENT_DAYS_KEY, ValueShape.POSITIVE_INT),
			Map.entry(MAX_USER_PENDING_ACTIONS_KEY, ValueShape.POSITIVE_INT),
			Map.entry(STANDING_ORDER_MAX_MONTHS_KEY, ValueShape.POSITIVE_INT),
			Map.entry(STANDING_ORDER_MAX_OCCURRENCES_KEY, ValueShape.POSITIVE_INT),
			Map.entry(DEPARTMENT_SEGREGATION_ENABLED_KEY, ValueShape.BOOLEAN),
			Map.entry(RTGS_NOTIFICATIONS_ENABLED_KEY, ValueShape.BOOLEAN),
			Map.entry(TELEGRAPHIC_TRANSFER_NOTIFICATIONS_ENABLED_KEY, ValueShape.BOOLEAN),
			Map.entry(SHOW_APPROVER_NAMES_TO_INITIATOR_KEY, ValueShape.BOOLEAN),
			Map.entry(AIRTIME_PRODUCTS_KEY, ValueShape.AIRTIME_CATALOGUE),
			// The numeric keys that predate save-time validation get the same protection
			Map.entry(STP_MESSAGES_MAX_RANGE_DAYS_KEY, ValueShape.POSITIVE_INT),
			Map.entry(RTGS_REVIEW_MAX_RANGE_DAYS_KEY, ValueShape.POSITIVE_INT),
			Map.entry(TELEGRAPHIC_TRANSFER_MAX_RANGE_DAYS_KEY, ValueShape.POSITIVE_INT),
			Map.entry(INVOICE_DISCOUNTING_EXPORT_MAX_RANGE_DAYS_KEY, ValueShape.POSITIVE_INT),
			Map.entry(INVOICE_DISCOUNTING_MIN_TENOR_DAYS_KEY, ValueShape.POSITIVE_INT),
			Map.entry(INVOICE_DISCOUNTING_MAX_INVOICE_AGE_DAYS_KEY, ValueShape.POSITIVE_INT),
			Map.entry(INVOICE_DISCOUNTING_MAX_INVOICE_AMOUNT_KEY, ValueShape.POSITIVE_DECIMAL)));
		// Every recipient list, To and Cc: a bad address is refused on the screen, not discovered weeks
		// later as a report that quietly stopped arriving.
		for (var list : RecipientList.values()) {
			shapes.put(list.key(), ValueShape.EMAIL_LIST);
			shapes.put(list.ccKey(), ValueShape.EMAIL_LIST);
		}
		return Map.copyOf(shapes);
	}

	// Recourse acceptance is a legal requirement — it must never silently disappear
	// because the setting is missing or disabled, so this getter falls back to a
	// built-in wording instead of returning null like the optional risk caps do.
	private static final String INVOICE_DISCOUNTING_RECOURSE_TERMS_DEFAULT =
			"We confirm that our organisation remains liable for this invoice and accept that the bank "
					+ "may recover the discounted amount from us if the debtor has not paid by the due date.";

	/** A setting's value can be a large JSON blob (branch codes); the trail wants the change, not the blob. */
	private static final int MAX_RECORDED_VALUE = 500;

	final SystemSettingRepository repository;
	final AuditEventPublisher     auditEventPublisher;
	final ServiceConfig           serviceConfig;

	/**
	 * @Lazy on the publisher is load-bearing: AuditEventPublisher reads the AUDIT_ENABLED switch through
	 * THIS service on every event, so injecting it eagerly closes a circle Spring will refuse to start.
	 * The proxy is resolved on first use, by which time both beans exist.
	 */
	public SystemSettingServiceImpl(SystemSettingRepository repository,
	                                @Lazy AuditEventPublisher auditEventPublisher,
	                                ServiceConfig serviceConfig) {

		this.repository = repository;
		this.auditEventPublisher = auditEventPublisher;
		this.serviceConfig = serviceConfig;
	}

	@Override
	public JpaCrudRepository<SystemSetting> getRepository() {

		return repository;
	}

	@Override
	public Optional<SystemSetting> findByKey(String key) {

		return repository.findByKey(key);
	}

	@Override
	public boolean isFeatureEnabled(String key) {
		// Live DB read (indexed unique key) so an admin toggle takes effect with no restart; absent
		// setting → false so a feature stays off until it is explicitly created and enabled.
		return repository.findByKey(key).map(SystemSetting::isEnabled).orElse(false);
	}

	@Override
	// A settings change can alter the account-branches mapping, so drop that cache (≤1h TTL otherwise)
	// the same way the user cache is evicted on user edits — keeps the back-office dropdown current.
	@CacheEvict(value = "account-branches", allEntries = true)
	public SystemSetting post(SystemSetting setting) {

		if (setting.isJsonValue()) {
			validateJson(setting.getValue());
		}
		validateValue(setting.getKey(), setting.getValue());

		setting.setEnabled(true);

		var created = super.post(setting);

		var event = AuditEvent.builder()
				.action(AuditAction.CONFIG_CHANGED)
				.result(AuditResult.SUCCESS)
				.resourceType(AUDIT_RESOURCE_TYPE)
				.resourceId(created.getId())
				.build();
		event.with("key", created.getKey());
		event.with("newValue", truncate(created.getValue()));
		event.with("enabled", created.isEnabled());
		event.with("created", true);
		auditEventPublisher.publish(event);

		return created;
	}

	@Override
	@CacheEvict(value = "account-branches", allEntries = true)
	public SystemSetting update(String key, String value, boolean enabled) {

		var setting = repository.findByKey(key)
				.orElseThrow(() -> new IllegalArgumentException("Setting not found: " + key));

		if (setting.isJsonValue()) {
			validateJson(value);
		}
		validateValue(key, value);

		// Read the BEFORE values while they are still the before values — the entity is about to be
		// mutated in place, and a diff taken afterwards would compare the new value with itself.
		String previousValue = setting.getValue();
		boolean previouslyEnabled = setting.isEnabled();

		setting.setValue(value);
		setting.setEnabled(enabled);

		var saved = repository.save(setting);

		// These are the runtime switches — AUDIT_ENABLED, the RTGS thresholds, branch codes. Who
		// changed the bank's behaviour, and to what, is exactly the question this trail exists for.
		// Note: AUDIT_ENABLED going OFF is still recorded — see ALWAYS_RECORDED in AuditEventPublisher.
		var event = AuditEvent.builder()
				.action(AuditAction.CONFIG_CHANGED)
				.result(AuditResult.SUCCESS)
				.resourceType(AUDIT_RESOURCE_TYPE)
				.resourceId(saved.getId())
				.build();
		event.with("key", key);
		event.with("previousValue", truncate(previousValue));
		event.with("newValue", truncate(value));
		event.with("previouslyEnabled", previouslyEnabled);
		event.with("enabled", enabled);
		auditEventPublisher.publish(event);

		return saved;
	}

	private String truncate(String value) {

		if (value == null || value.length() <= MAX_RECORDED_VALUE) {
			return value;
		}
		return value.substring(0, MAX_RECORDED_VALUE) + "… (truncated)";
	}

	@Override
	public Page<SystemSetting> searchByKey(String key, Pageable pageable) {

		return repository.findByKeyContainingIgnoreCase(key, pageable);
	}

	@Override
	public List<RtgsStpThresholdDto> getRtgsStpThresholds() {

		var settingOptional = repository.findByKey(RTGS_STP_THRESHOLDS_KEY);

		if (settingOptional.isEmpty() || settingOptional.get().getValue() == null) {
			log.debug("No RTGS STP thresholds configured");
			return Collections.emptyList();
		}

		var setting = settingOptional.get();

		// Only return thresholds if the setting is enabled
		if (!setting.isEnabled()) {
			log.debug("RTGS STP thresholds setting is disabled");
			return Collections.emptyList();
		}

		var thresholds = Util.fromJsonList(setting.getValue(), RtgsStpThresholdDto.class);

		if (thresholds == null) {
			log.error("Failed to parse RTGS STP thresholds");
			return Collections.emptyList();
		}

		return thresholds;
	}

	@Override
	@Cacheable(value = "account-branches")
	public List<AccountBranchDto> getAccountBranches() {

		var settingOptional = repository.findByKey(BRANCH_CODES_KEY);

		if (settingOptional.isEmpty() || settingOptional.get().getValue() == null) {
			return Collections.emptyList();
		}

		var setting = settingOptional.get();

		if (!setting.isEnabled()) {
			return Collections.emptyList();
		}

		var branches = Util.fromJsonList(setting.getValue(), AccountBranchDto.class);

		if (branches == null) {
			log.error("Failed to parse account branches");
			return Collections.emptyList();
		}

		return branches;
	}

	@Override
	@SneakyThrows
	public void validateAccountBranch(String branchCode) {

		if (!StringUtils.hasText(branchCode)) {
			return;
		}

		var known = getAccountBranches().stream().anyMatch(b -> branchCode.equals(b.getCode()));
		if (!known) {
			throw new ValidationException("Unknown source branch code: " + branchCode);
		}
	}

	@Override
	public int getInvoiceDiscountingMinTenorDays() {
		return readInt(INVOICE_DISCOUNTING_MIN_TENOR_DAYS_KEY, INVOICE_DISCOUNTING_MIN_TENOR_DAYS_DEFAULT);
	}

	@Override
	public BigDecimal getInvoiceDiscountingMaxInvoiceAmount() {
		return readBigDecimal(INVOICE_DISCOUNTING_MAX_INVOICE_AMOUNT_KEY);
	}

	@Override
	public Integer getInvoiceDiscountingMaxInvoiceAgeDays() {
		var raw = readEnabledValue(INVOICE_DISCOUNTING_MAX_INVOICE_AGE_DAYS_KEY);
		if (raw == null) return null;
		try {
			return Integer.parseInt(raw.trim());
		} catch (NumberFormatException e) {
			log.error("Setting {} has non-integer value '{}'", INVOICE_DISCOUNTING_MAX_INVOICE_AGE_DAYS_KEY, raw);
			return null;
		}
	}

	@Override
	public int getStpMessagesMaxRangeDays() {
		return readPositiveInt(STP_MESSAGES_MAX_RANGE_DAYS_KEY, STP_MESSAGES_MAX_RANGE_DAYS_DEFAULT);
	}

	@Override
	public int getRtgsReviewMaxRangeDays() {
		return readPositiveInt(RTGS_REVIEW_MAX_RANGE_DAYS_KEY, RTGS_REVIEW_MAX_RANGE_DAYS_DEFAULT);
	}

	@Override
	public int getTelegraphicTransferMaxRangeDays() {
		return readPositiveInt(TELEGRAPHIC_TRANSFER_MAX_RANGE_DAYS_KEY, TELEGRAPHIC_TRANSFER_MAX_RANGE_DAYS_DEFAULT);
	}

	@Override
	public int getInvoiceDiscountingExportMaxRangeDays() {
		return readPositiveInt(INVOICE_DISCOUNTING_EXPORT_MAX_RANGE_DAYS_KEY,
				INVOICE_DISCOUNTING_EXPORT_MAX_RANGE_DAYS_DEFAULT);
	}

	// --- Business rules moved off config-server (fallback = the serviceConfig value) -------------

	@Override
	public int getMaxBeneficiariesPerClient() {
		return readPositiveInt(MAX_BENEFICIARIES_PER_CLIENT_KEY, serviceConfig.getMaxBeneficiariesPerClient());
	}

	@Override
	public int getMaxStatementDays() {
		return readPositiveInt(MAX_STATEMENT_DAYS_KEY, serviceConfig.getMaxStatementDays());
	}

	@Override
	public int getMaxUserPendingActions() {
		return readPositiveInt(MAX_USER_PENDING_ACTIONS_KEY, serviceConfig.getMaxUserPendingActions());
	}

	@Override
	public int getStandingOrderMaxMonths() {
		return readPositiveInt(STANDING_ORDER_MAX_MONTHS_KEY, serviceConfig.getStandingOrderMaxMonths());
	}

	@Override
	public int getStandingOrderMaxOccurrences() {
		return readPositiveInt(STANDING_ORDER_MAX_OCCURRENCES_KEY, serviceConfig.getStandingOrderMaxOccurrences());
	}

	@Override
	public boolean isDepartmentSegregationEnabled() {
		return readBoolean(DEPARTMENT_SEGREGATION_ENABLED_KEY, serviceConfig.isDepartmentSegregationEnabled());
	}

	@Override
	public boolean isRtgsNotificationsEnabled() {
		return readBoolean(RTGS_NOTIFICATIONS_ENABLED_KEY, serviceConfig.isRtgsNotificationsEnabled());
	}

	@Override
	public boolean isTelegraphicTransferNotificationsEnabled() {
		return readBoolean(TELEGRAPHIC_TRANSFER_NOTIFICATIONS_ENABLED_KEY,
				serviceConfig.isTelegraphicTransferNotificationsEnabled());
	}

	@Override
	public boolean isShowApproverNamesToInitiator() {
		return readBoolean(SHOW_APPROVER_NAMES_TO_INITIATOR_KEY, serviceConfig.isShowApproverNamesToInitiator());
	}

	@Override
	public Map<String, List<ServiceConfig.AirtimeProduct>> getAirtimeProducts() {
		var raw = readEnabledValue(AIRTIME_PRODUCTS_KEY);
		if (raw == null) return serviceConfig.getAirtimeProducts();
		try {
			var products = Util.getJacksonObjectMapper().readValue(raw, AIRTIME_PRODUCTS_TYPE);
			return products != null ? products : serviceConfig.getAirtimeProducts();
		} catch (Exception e) {
			// Save-time validation only proves the value is JSON, not that it is the catalogue shape.
			// A malformed catalogue must not take airtime down — fall back to the config-server one.
			log.error("Setting {} is not a provider → products catalogue, falling back to config: {}",
					AIRTIME_PRODUCTS_KEY, e.getMessage());
			return serviceConfig.getAirtimeProducts();
		}
	}

	@Override
	public NotificationRecipients getRecipients(RecipientList list) {
		return new NotificationRecipients(
				readEmailList(list.key(), configuredRecipients(list)),
				readEmailList(list.ccKey(), configuredCcRecipients(list)));
	}

	private List<String> configuredRecipients(RecipientList list) {
		return switch (list) {
			case PAYROLL_REPORT -> serviceConfig.getPayrollReportRecipients();
			case TRANSACTIONS_REPORT -> serviceConfig.getTransactionsReportRecipients();
			case RTGS_REPORT -> serviceConfig.getRtgsReportRecipients();
			case PRIVATE_BANKING_ACTIVITY_REPORT -> serviceConfig.getPrivateBankingActivityReportRecipients();
			case TRANSACTION_SUMMARY_REPORT -> serviceConfig.getTransactionSummaryReportRecipients();
			case SERVICE_REQUEST_NOTIFICATION -> serviceConfig.getServiceRequestNotificationRecipients();
			case RTGS_REVIEW_NOTIFICATION -> serviceConfig.getRtgsReviewNotificationRecipients();
			case INVOICE_REVIEW_NOTIFICATION -> serviceConfig.getInvoiceReviewNotificationRecipients();
			case INVOICE_DISBURSEMENT_REGISTER -> serviceConfig.getInvoiceDisbursementRegisterRecipients();
			case INVOICE_FACILITY_NOTIFICATION -> serviceConfig.getInvoiceFacilityNotificationRecipients();
			case TELEGRAPHIC_TRANSFER_NOTIFICATION -> serviceConfig.getTelegraphicTransferNotificationRecipients();
		};
	}

	private List<String> configuredCcRecipients(RecipientList list) {
		return switch (list) {
			case PAYROLL_REPORT -> serviceConfig.getPayrollReportCcRecipients();
			case TRANSACTIONS_REPORT -> serviceConfig.getTransactionsReportCcRecipients();
			case RTGS_REPORT -> serviceConfig.getRtgsReportCcRecipients();
			case PRIVATE_BANKING_ACTIVITY_REPORT -> serviceConfig.getPrivateBankingActivityReportCcRecipients();
			case TRANSACTION_SUMMARY_REPORT -> serviceConfig.getTransactionSummaryReportCcRecipients();
			case SERVICE_REQUEST_NOTIFICATION -> serviceConfig.getServiceRequestNotificationCcRecipients();
			case RTGS_REVIEW_NOTIFICATION -> serviceConfig.getRtgsReviewNotificationCcRecipients();
			case INVOICE_REVIEW_NOTIFICATION -> serviceConfig.getInvoiceReviewNotificationCcRecipients();
			case INVOICE_DISBURSEMENT_REGISTER -> serviceConfig.getInvoiceDisbursementRegisterCcRecipients();
			case INVOICE_FACILITY_NOTIFICATION -> serviceConfig.getInvoiceFacilityNotificationCcRecipients();
			case TELEGRAPHIC_TRANSFER_NOTIFICATION -> serviceConfig.getTelegraphicTransferNotificationCcRecipients();
		};
	}

	/**
	 * A comma-separated address list. Save-time validation should mean every address here is good, but
	 * a row can predate it or be written outside the screen, so a bad address is skipped with a loud log
	 * rather than letting one typo abort the whole email — which is exactly what the mail send does today
	 * when handed an unparseable address.
	 */
	private List<String> readEmailList(String key, List<String> defaultValue) {
		var raw = readEnabledValue(key);
		if (raw == null) return defaultValue == null ? List.of() : defaultValue;
		var addresses = new ArrayList<String>();
		for (var address : splitEmailList(raw)) {
			if (isValidEmail(address)) {
				addresses.add(address);
			} else {
				log.error("Setting {} holds invalid email address '{}' — skipped", key, address);
			}
		}
		return addresses;
	}

	/** Commas are the documented separator; semicolons and line breaks are tolerated because people paste from Outlook. */
	static List<String> splitEmailList(String raw) {
		var addresses = new ArrayList<String>();
		for (var token : raw.split("[,;\\r\\n]+")) {
			var trimmed = token.trim();
			if (!trimmed.isEmpty()) {
				addresses.add(trimmed);
			}
		}
		return addresses;
	}

	/** Strict RFC 822 parse of a bare address (no display name), the same parser the mail sender uses. */
	static boolean isValidEmail(String address) {
		try {
			var parsed = new InternetAddress(address, true);
			parsed.validate();
			// validate() accepts a bare local part ("ops"), a dot-less domain ("finance@innbucks") and a
			// display-name form; a recipient list wants none of those — one plain mailbox@domain.tld per entry.
			if (parsed.getPersonal() != null || !parsed.getAddress().equals(address)) return false;
			int at = address.lastIndexOf('@');
			if (at < 1 || at == address.length() - 1) return false;
			var domain = address.substring(at + 1);
			return domain.indexOf('.') > 0 && !domain.endsWith(".");
		} catch (AddressException e) {
			return false;
		}
	}

	/**
	 * An integer setting that must be at least 1. Zero or negative is misconfiguration, not policy —
	 * a zero date ceiling bricks a screen and a zero beneficiary cap refuses every client — so it
	 * falls back rather than being obeyed.
	 */
	private int readPositiveInt(String key, int defaultValue) {
		var value = readInt(key, defaultValue);
		if (value < 1) {
			log.error("Setting {} has non-positive value {}, falling back to default {}",
					key, value, defaultValue);
			return defaultValue;
		}
		return value;
	}

	/**
	 * A boolean setting is the literal text "true" or "false". Anything else falls back — deliberately
	 * NOT Boolean.parseBoolean, which would read a typo like "ture" as OFF and silently switch a control
	 * off. The row's own enabled flag means "this override is active", same as the numeric settings,
	 * so a disabled row falls back too (AUDIT_ENABLED, whose enabled flag IS the switch, predates this).
	 */
	private boolean readBoolean(String key, boolean defaultValue) {
		var raw = readEnabledValue(key);
		if (raw == null) return defaultValue;
		var normalised = raw.trim().toLowerCase(Locale.ROOT);
		if ("true".equals(normalised)) return true;
		if ("false".equals(normalised)) return false;
		log.error("Setting {} has non-boolean value '{}', falling back to default {}", key, raw, defaultValue);
		return defaultValue;
	}

	@Override
	public String getInvoiceDiscountingRecourseTerms() {
		var raw = readEnabledValue(INVOICE_DISCOUNTING_RECOURSE_TERMS_KEY);
		return raw != null ? raw : INVOICE_DISCOUNTING_RECOURSE_TERMS_DEFAULT;
	}

	private String readEnabledValue(String key) {
		var settingOptional = repository.findByKey(key);
		if (settingOptional.isEmpty()) return null;
		var setting = settingOptional.get();
		if (!setting.isEnabled()) return null;
		return StringUtils.hasText(setting.getValue()) ? setting.getValue() : null;
	}

	private int readInt(String key, int defaultValue) {
		var raw = readEnabledValue(key);
		if (raw == null) return defaultValue;
		try {
			return Integer.parseInt(raw.trim());
		} catch (NumberFormatException e) {
			log.error("Setting {} has non-integer value '{}', falling back to default {}", key, raw, defaultValue);
			return defaultValue;
		}
	}

	private BigDecimal readBigDecimal(String key) {
		var raw = readEnabledValue(key);
		if (raw == null) return null;
		try {
			return new BigDecimal(raw.trim());
		} catch (NumberFormatException e) {
			log.error("Setting {} has non-numeric value '{}'", key, raw);
			return null;
		}
	}

	/** Refuse a value the matching getter would only fall back from — see {@link ValueShape}. */
	private void validateValue(String key, String value) {

		if (key == null || !StringUtils.hasText(value)) {
			return;
		}
		var shape = VALUE_SHAPES.get(key);
		if (shape != null) {
			shape.check(key, value);
		}
	}

	private void validateJson(String value) {

		if (value == null || value.isBlank()) {
			return;
		}

		try {
			Util.getJacksonObjectMapper().readTree(value);
		} catch (Exception e) {
			throw new IllegalArgumentException("Invalid JSON format: " + e.getMessage());
		}
	}
}
