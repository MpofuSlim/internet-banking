package zw.co.innbucks.online.banking.service.impl;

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
import zw.co.innbucks.online.banking.domain.dto.AccountBranchDto;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.domain.dto.RtgsStpThresholdDto;
import zw.co.innbucks.online.banking.domain.model.SystemSetting;
import zw.co.innbucks.online.banking.repository.SystemSettingRepository;
import zw.co.innbucks.online.banking.service.SystemSettingService;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;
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
	private static final String ID_MIN_TENOR_DAYS_KEY        = "INVOICE_DISCOUNTING_MIN_TENOR_DAYS";
	private static final String ID_DEFAULT_DISCOUNT_RATE_KEY = "INVOICE_DISCOUNTING_DEFAULT_DISCOUNT_RATE";
	private static final String ID_DEFAULT_FEE_RATE_KEY      = "INVOICE_DISCOUNTING_DEFAULT_FEE_RATE";
	private static final String ID_MAX_INVOICE_AMOUNT_KEY    = "INVOICE_DISCOUNTING_MAX_INVOICE_AMOUNT";
	private static final String ID_MAX_INVOICE_AGE_DAYS_KEY  = "INVOICE_DISCOUNTING_MAX_INVOICE_AGE_DAYS";
	private static final String ID_RECOURSE_TERMS_KEY        = "INVOICE_DISCOUNTING_RECOURSE_TERMS";

	private static final int ID_MIN_TENOR_DAYS_DEFAULT = 7;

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

	// Recourse acceptance is a legal requirement — it must never silently disappear
	// because the setting is missing or disabled, so this getter falls back to a
	// built-in wording instead of returning null like the optional risk caps do.
	private static final String ID_RECOURSE_TERMS_DEFAULT =
			"We confirm that our organisation remains liable for this invoice and accept that the bank "
					+ "may recover the discounted amount from us if the debtor has not paid by the due date.";

	/** A setting's value can be a large JSON blob (branch codes); the trail wants the change, not the blob. */
	private static final int MAX_RECORDED_VALUE = 500;

	final SystemSettingRepository repository;
	final AuditEventPublisher     auditEventPublisher;

	/**
	 * @Lazy on the publisher is load-bearing: AuditEventPublisher reads the AUDIT_ENABLED switch through
	 * THIS service on every event, so injecting it eagerly closes a circle Spring will refuse to start.
	 * The proxy is resolved on first use, by which time both beans exist.
	 */
	public SystemSettingServiceImpl(SystemSettingRepository repository,
	                                @Lazy AuditEventPublisher auditEventPublisher) {

		this.repository = repository;
		this.auditEventPublisher = auditEventPublisher;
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
		return readInt(ID_MIN_TENOR_DAYS_KEY, ID_MIN_TENOR_DAYS_DEFAULT);
	}

	@Override
	public BigDecimal getInvoiceDiscountingDefaultDiscountRate() {
		return readBigDecimal(ID_DEFAULT_DISCOUNT_RATE_KEY);
	}

	@Override
	public BigDecimal getInvoiceDiscountingDefaultFeeRate() {
		return readBigDecimal(ID_DEFAULT_FEE_RATE_KEY);
	}

	@Override
	public BigDecimal getInvoiceDiscountingMaxInvoiceAmount() {
		return readBigDecimal(ID_MAX_INVOICE_AMOUNT_KEY);
	}

	@Override
	public Integer getInvoiceDiscountingMaxInvoiceAgeDays() {
		var raw = readEnabledValue(ID_MAX_INVOICE_AGE_DAYS_KEY);
		if (raw == null) return null;
		try {
			return Integer.parseInt(raw.trim());
		} catch (NumberFormatException e) {
			log.error("Setting {} has non-integer value '{}'", ID_MAX_INVOICE_AGE_DAYS_KEY, raw);
			return null;
		}
	}

	@Override
	public int getStpMessagesMaxRangeDays() {
		return readRangeDays(STP_MESSAGES_MAX_RANGE_DAYS_KEY, STP_MESSAGES_MAX_RANGE_DAYS_DEFAULT);
	}

	@Override
	public int getRtgsReviewMaxRangeDays() {
		return readRangeDays(RTGS_REVIEW_MAX_RANGE_DAYS_KEY, RTGS_REVIEW_MAX_RANGE_DAYS_DEFAULT);
	}

	@Override
	public int getTelegraphicTransferMaxRangeDays() {
		return readRangeDays(TELEGRAPHIC_TRANSFER_MAX_RANGE_DAYS_KEY, TELEGRAPHIC_TRANSFER_MAX_RANGE_DAYS_DEFAULT);
	}

	@Override
	public int getInvoiceDiscountingExportMaxRangeDays() {
		return readRangeDays(INVOICE_DISCOUNTING_EXPORT_MAX_RANGE_DAYS_KEY,
				INVOICE_DISCOUNTING_EXPORT_MAX_RANGE_DAYS_DEFAULT);
	}

	private int readRangeDays(String key, int defaultValue) {
		var days = readInt(key, defaultValue);
		// A zero or negative setting would brick the screen (no selectable range at all) — treat it
		// as misconfiguration and fall back rather than obey it.
		if (days < 1) {
			log.error("Setting {} has non-positive value {}, falling back to default {}",
					key, days, defaultValue);
			return defaultValue;
		}
		return days;
	}

	@Override
	public String getInvoiceDiscountingRecourseTerms() {
		var raw = readEnabledValue(ID_RECOURSE_TERMS_KEY);
		return raw != null ? raw : ID_RECOURSE_TERMS_DEFAULT;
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
