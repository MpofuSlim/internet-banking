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

	// Runtime feature-flag keys — a system setting is toggled from the admin System Settings screen
	// (no restart, unlike serviceConfig). A missing setting reads as OFF (see isFeatureEnabled).
	String ZIPIT_ENABLED_KEY = "ZIPIT_ENABLED";

	// Telegraphic Transfer rollout flag. Outbound international payments are a new money rail: the flag lets
	// the code ship dark and be switched on per environment once the international bank directory is loaded
	// and the International Banking roles are assigned. Absent → off (see isFeatureEnabled).
	String TELEGRAPHIC_TRANSFER_ENABLED_KEY = "TELEGRAPHIC_TRANSFER_ENABLED";

	// Audit trail kill switch — lets ops silence a misbehaving audit pipeline without a redeploy.
	// Seeded ENABLED by docs/db/audit-trail.sql; absent → audit is off (see isFeatureEnabled).
	String AUDIT_ENABLED_KEY = "AUDIT_ENABLED";

	// Multi-profile access: one login reaching several profiles, switched from the topbar. Grants no
	// elevated privilege — a linked user holds whatever mandate each profile gives them, which is why this
	// is NOT called "super user" (ROLE_ADMIN is the actual super administrator).
	// The CR's rollback plan is "status quo", so the whole feature hangs off this one flag — OFF hides the
	// profile switcher and My Profiles and 403s the switch/link endpoints, while existing links lie
	// dormant (never deleted, so re-enabling restores them intact). Absent → off (see isFeatureEnabled).
	String MULTI_PROFILE_ACCESS_ENABLED_KEY = "MULTI_PROFILE_ACCESS_ENABLED";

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
