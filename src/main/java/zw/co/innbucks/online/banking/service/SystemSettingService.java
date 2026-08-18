package zw.co.innbucks.online.banking.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import zw.co.innbucks.core.jpa.JpaCrudService;
import zw.co.innbucks.online.banking.domain.dto.AccountBranchDto;
import zw.co.innbucks.online.banking.domain.dto.RtgsStpThresholdDto;
import zw.co.innbucks.online.banking.domain.model.SystemSetting;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

public interface SystemSettingService extends JpaCrudService<SystemSetting> {

	// Audit trail kill switch — lets ops silence a misbehaving audit pipeline without a redeploy.
	// Seeded ENABLED by docs/db/audit-trail.sql; absent → audit is off (see isFeatureEnabled).
	// This is the ONE surviving feature flag here: auditing is a system-wide pipeline switch, not a
	// per-client-type capability, so it stays a SystemSetting. Every client-facing feature toggle —
	// ZIPIT, telegraphic, multi-profile and the payment types — lives on the ClientFeature matrix now
	// (ClientFeatureService); do not add a new client feature flag here.
	String AUDIT_ENABLED_KEY = "AUDIT_ENABLED";

	Optional<SystemSetting> findByKey(String key);

	/**
	 * Runtime feature flag: true only when a system setting with this key exists AND is enabled.
	 * Absent setting → false (safe default — the feature stays off until an admin creates + enables it).
	 * Reads live from the DB so a toggle takes effect immediately, no restart.
	 */
	boolean isFeatureEnabled(String key);

	SystemSetting update(String key, String value, boolean enabled);

	Page<SystemSetting> searchByKey(String key, Pageable pageable);

	List<RtgsStpThresholdDto> getRtgsStpThresholds();

	List<AccountBranchDto> getAccountBranches();

	void validateAccountBranch(String branchCode);

	// --- Invoice discounting settings ---
	int getInvoiceDiscountingMinTenorDays();

	BigDecimal getInvoiceDiscountingDefaultDiscountRate();

	BigDecimal getInvoiceDiscountingDefaultFeeRate();

	BigDecimal getInvoiceDiscountingMaxInvoiceAmount();

	Integer getInvoiceDiscountingMaxInvoiceAgeDays();

	String getInvoiceDiscountingRecourseTerms();
}
