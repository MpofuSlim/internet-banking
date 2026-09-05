package zw.co.innbucks.online.banking.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import zw.co.innbucks.core.jpa.JpaCrudService;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.dto.AccountBranchDto;
import zw.co.innbucks.online.banking.domain.dto.NotificationRecipients;
import zw.co.innbucks.online.banking.domain.dto.RtgsStpThresholdDto;
import zw.co.innbucks.online.banking.domain.enums.RecipientList;
import zw.co.innbucks.online.banking.domain.model.SystemSetting;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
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

	// NOTE: there is no global discount/fee rate setting. Rates are per supplier, set by credit on the
	// corporate's Invoice Discounting tab (Participant.discountingDiscountRate / discountingFeeRate) —
	// a global default would quietly re-price every supplier who had not been priced individually.
	BigDecimal getInvoiceDiscountingMaxInvoiceAmount();

	Integer getInvoiceDiscountingMaxInvoiceAgeDays();

	String getInvoiceDiscountingRecourseTerms();

	// --- Screen date-window ceilings -------------------------------------------------------------
	// One value per screen drives the picker's span, the search cap and the CSV download cap so
	// they can never disagree. Runtime-tunable from admin System Settings, read live — no restart.
	// Absent, disabled or invalid setting → the built-in default.

	/** STP messages screen + its CSV export. Key {@code STP_MESSAGES_MAX_RANGE_DAYS}; default one month. */
	int getStpMessagesMaxRangeDays();

	/** RTGS review queue + its CSV download. Key {@code RTGS_REVIEW_MAX_RANGE_DAYS}; default one month. */
	int getRtgsReviewMaxRangeDays();

	/**
	 * Telegraphic transfer queue + its CSV report. Key {@code TELEGRAPHIC_TRANSFER_MAX_RANGE_DAYS};
	 * default 92 days — the ceiling the screen shipped with, preserved so making it configurable
	 * does not silently narrow what International Banking can already export.
	 */
	int getTelegraphicTransferMaxRangeDays();

	/**
	 * Invoice discounting list + its CSV export. Key
	 * {@code INVOICE_DISCOUNTING_EXPORT_MAX_RANGE_DAYS}; default one month.
	 */
	int getInvoiceDiscountingExportMaxRangeDays();

	// --- Business rules moved off config-server ---------------------------------------------------
	// Each of these is a rule the business tunes on its own timescale (a limit raised, a mandate cap
	// changed by a regulator, a provider re-pricing airtime), and a config-server edit + restart was
	// the wrong lever for that. Read live from System Settings; an absent, disabled or invalid row
	// falls back to the matching serviceConfig value, so an environment with no row behaves exactly
	// as it did before (the config-server override, where one exists, keeps winning until an admin
	// creates the row). Booleans are the literal text "true"/"false" — anything else is
	// misconfiguration and falls back, never silently reads as OFF.
	//
	// What does NOT belong here: security posture (2FA, token expiry, sessions, proxy trust), money
	// routing (suspense accounts, participant ids, reversal codes) and anything bound at boot (cron
	// schedules, thread pools). A System Setting is a single-person edit with an audit record and
	// no maker-checker; those values need the change control a config-server release gives them.

	/** Active beneficiaries one client may hold. Key {@code MAX_BENEFICIARIES_PER_CLIENT}. */
	int getMaxBeneficiariesPerClient();

	/** Widest statement window a client may request, in days. Key {@code MAX_STATEMENT_DAYS}. */
	int getMaxStatementDays();

	/** Pending approval requests one user may have open at once. Key {@code MAX_USER_PENDING_ACTIONS}. */
	int getMaxUserPendingActions();

	/** Longest standing-order mandate, in months from start date. Key {@code STANDING_ORDER_MAX_MONTHS}. */
	int getStandingOrderMaxMonths();

	/** Most occurrences a standing order may schedule. Key {@code STANDING_ORDER_MAX_OCCURRENCES}. */
	int getStandingOrderMaxOccurrences();

	/**
	 * Back-office department segregation: when true an approver may only decide work initiated in
	 * their own department. Key {@code DEPARTMENT_SEGREGATION_ENABLED}. This is the emergency
	 * cross-department switch — the reason it lives here rather than config-server is that an
	 * emergency switch that needs a restart is not one.
	 */
	boolean isDepartmentSegregationEnabled();

	/** Whether a completed RTGS transfer queues a client notification. Key {@code RTGS_NOTIFICATIONS_ENABLED}. */
	boolean isRtgsNotificationsEnabled();

	/**
	 * Whether telegraphic transfers email the client and International Banking. Key
	 * {@code TELEGRAPHIC_TRANSFER_NOTIFICATIONS_ENABLED}.
	 */
	boolean isTelegraphicTransferNotificationsEnabled();

	/**
	 * Whether the initiator's transaction page names the approvers still to act. Key
	 * {@code SHOW_APPROVER_NAMES_TO_INITIATOR}.
	 */
	boolean isShowApproverNamesToInitiator();

	/**
	 * Airtime product catalogue keyed by provider name; a provider with products forces the client
	 * to pick one instead of typing an amount. Key {@code AIRTIME_PRODUCTS}, a JSON object of the
	 * same shape as {@code service-config.airtime-products}:
	 * {@code {"NetOne":[{"displayName":"$1 bundle","name":"BUNDLE_1","price":100}]}} (price in cents).
	 */
	Map<String, List<ServiceConfig.AirtimeProduct>> getAirtimeProducts();

	/**
	 * The To and Cc addresses for one notification family. Two rows per list ({@link RecipientList#key()}
	 * and {@link RecipientList#ccKey()}), each a comma-separated list of addresses — every address is
	 * validated when the row is saved, so a typo is refused on the screen instead of surfacing weeks later
	 * as "the report stopped arriving". A missing, disabled or blank row falls back to the matching
	 * {@code service-config} list. Never returns null; an empty To list means nobody is configured.
	 */
	NotificationRecipients getRecipients(RecipientList list);
}
