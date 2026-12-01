package zw.co.innbucks.online.banking.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Data
@Configuration
@ConfigurationProperties("service-config")
public class ServiceConfig {

	private String       appName                            = "InnBucks Online Banking";
	private String       appBaseUrl                         = "http://3.214.51.211:7095/";
	private int          userMaxConcurrentSessions          = 1;
	// A staff-only deployment — the admin portal, on the bank's own network: customers cannot sign in
	// (security/StaffOnlyGate), and every customer page and customer API is refused (SecurityConfig). Off: one
	// deployment serves both, as it always has. Read at start-up; changing it needs a restart.
	private boolean      staffOnly                          = false;
	// (fallback) — the live value is the MAX_USER_PENDING_ACTIONS System Setting when a row exists.
	// Same for every field marked (fallback) below: see SystemSettingService "business rules".
	private int          maxUserPendingActions              = 5;
	private int          maxTokenVerificationAttempts       = 5;
	private int          maxTokenResendAttempts             = 5;
	private int          maxStatementDays                   = 365; // (fallback) MAX_STATEMENT_DAYS
	private long         defaultTokenExpiry                 = 10;
	private long         authTokenExpiry                    = 15;
	private long         passwordResetTokenExpiry           = 60;
	private int          tranPollerLimit                    = 200;
	private int          batchProcessorThreads              = 10;
	private int          partitionSize                      = 50;
	private boolean      logClearToken                      = false; // SECURITY: Never enable in production
	// Where audit records spill when the database write fails; AuditFallbackRetryJob replays them.
	// Sits beside the application logs (dev on Windows resolves this to C:\var\log\apps\).
	private String       auditFallbackFile                  = "/var/log/apps/audit-fallback.jsonl";
	// How long audit history is kept. AuditPartitionManagementJob only REPORTS partitions older than
	// this — a human drops them (see the job). Tunable from config-server so lengthening the window
	// never waits for a release: the day someone needs older history is the day they cannot wait.
	private int          auditRetentionMonths               = 6;
	// Password for the seeded default admin. NO in-source default on purpose: a missing value must fail
	// loud at seed time rather than silently create the admin with a public, source-controlled password.
	// Must be supplied via config-server (service-config.defaultAdminPassword). Only read when seeding a
	// fresh DB (no existing admin); harmless/null on already-provisioned environments.
	private String       defaultAdminPassword;
	// QA/ops back-door: enables POST /api/back-office/utility/standing-orders/run-now, which executes
	// the standing-order processor for an arbitrary (incl. back-dated) date and can DOUBLE-EXECUTE
	// orders. Default OFF; never enable in production.
	private boolean      qaStandingOrderRunNowEnabled       = false;
	private boolean      twoFactorAuthEnabled               = true;
	// TEMP: upstream account inquiry for business wallet accounts (e.g. 2001102335023) is broken.
	// When true, back-office account linking returns a synthesized response (USD/WALLET, name from
	// the corporate participant) instead of calling upstream. Remove once upstream is fixed.
	private boolean      mockBusinessWalletAccountInquiry   = true;
	private String       notificationSenderEmail            = "banking@innbucks.co.zw";
	private String       notificationSenderName             = "Online Banking";
	private String       tokenCleanerCronSchedule           = "0 0/20 * * * ?";
	private String       batchAccountValidationCronSchedule = "0 0/2 * * * ?";
	private String       walletToRtgsSuspense               = "2002256793030";
	private String       bankToWalletSuspense               = "2005888155805";
	private String       bankToWalletParticipantId          = "910730e8-8126-4f55-a6f4-1e3ba84faa8a";
	private String       walletToBankParticipantId          = "910730e8-8126-4f55-a6f4-1e3ba84faa8a";
	// Which wallet answers to a failed bank-to-wallet credit get the bank debit given back, and which
	// answers to that give-back end the retrying (see TransactionProcessor). Empty, never null: these
	// had no default, so an environment that did not set them had the reversal sweep throw on every
	// failed transfer. Empty still means NOTHING is given back automatically, because a code that is
	// not listed is deliberately left for a person — TransactionProcessor says so at start-up.
	// An ArrayList, not List.of(): the sweep asks these lists about a credit that never answered, whose code
	// is null, and an immutable list throws on contains(null) where the lists a config server binds do not.
	private List<String> reverseCreditResponseCodes         = new ArrayList<>();
	private List<String> reverseDebitOnlyResponseCodes      = new ArrayList<>();
	private List<String> reversalFinalResponseCodes         = new ArrayList<>();
	private int          maxReversalAttempts                = 25;
	private int          reversalWindowHours                = 1;
	private boolean      rtgsNotificationsEnabled           = true; // (fallback) RTGS_NOTIFICATIONS_ENABLED
	// Whether ZIPIT is available to a client is the ClientFeature.ZIPIT matrix cell, NOT a serviceConfig
	// value — so back office can withdraw it per client type (or per client) without a restart.
	// ZIPIT reconciliation poller: only re-check sends that have been PROCESSING longer than the grace
	// window (gives the synchronous two-leg call time to land), and escalate (loud log for back office)
	// once a send stays unresolved past the escalation window.
	private int          zipitReconciliationGraceMinutes    = 2;
	private int          zipitReconciliationEscalationHours = 24;
	// Stop enquiring after this many attempts and park the transaction for manual back-office
	// reconciliation. zimswitch answers 009 indefinitely for a DEBIT_FAILED row, so an unresolvable send
	// would otherwise be enquired forever at the head of the oldest-first, page-limited poller queue.
	// Each enquiry stamps `updated`, and the grace window gates re-checks off `updated`, so the effective
	// interval between enquiries is the grace window (2 min) rather than the 60s cron: 1440 ≈ 48h —
	// deliberately well past zipitReconciliationEscalationHours so back office is warned long before we
	// give up on the row.
	private int          zipitReconciliationMaxAttempts     = 1440;
	// Held wallet-line enquiry (TransactionProcessor.reconcileHeldWalletTransactions). Ships OFF: the wallet
	// platform's side of this enquiry is not released yet, and while it is off held lines wait for back office.
	private boolean      walletOutcomeEnquiryEnabled        = false;
	// A held line is asked at most once per interval (the claim stamps `updated` and gates on it), and at most
	// maxAttempts times: 45 × 60 s ≈ 45 min. Short on purpose — a wallet consent lives about 30 minutes, so
	// whatever it has not become by then it will not become, and asking for two days as ZIPIT does is pointless.
	private int          walletOutcomeEnquiryIntervalSeconds = 60;
	private int          walletOutcomeEnquiryMaxAttempts    = 45;
	// Holding a transfer whose request to the bank (or the wallet platform) may have left and was never answered
	// (SingleLegOutcome — an internal, own-account or RTGS transfer; and a bank-to-wallet's bank debit), instead
	// of calling it failed about money that may have moved. Ships ON: nothing new is asked of any upstream, and
	// a held transfer waits on Unconfirmed Payments for back office to settle against the bank's own records.
	// This is a kill switch, not a feature flag: turned off, such a transfer is marked failed at once, as it was
	// before, and whatever is already held stays held until someone settles it.
	private boolean      unansweredTransferHoldEnabled      = true;
	// How long after a held payment last changed back office must wait before answering "it did not go
	// through". That answer is the ABSENCE of something, and straight after a send absence proves nothing: the
	// second leg a colleague or the enquiry sent seconds ago may still be in flight, or the upstream may simply
	// not have finished. It must be longer than the money rails' Feign read timeout (90 s). "It went through"
	// is an observation and never waits.
	private int          heldDeclineGraceSeconds            = 180;
	// Giving the first leg of a bank-to-wallet or wallet-to-bank back when the money was taken and the SECOND leg
	// was then never handed to its upstream at all: the request provably never left (no instance, unknown host,
	// connection refused — WalletLegOutcome.mayHaveLeft), or something failed here before it could be sent. Such
	// a transfer was marked failed with the money gone and nothing to give it back. Ships ON: the second leg
	// cannot have happened, so nobody has to be asked, and the give-back itself is the one each direction
	// already has (a bank debit's reversal; a batch entry's refund and a wallet debit's reversal only while their
	// own switches are on). This is a kill switch: turned off, nothing is queued and the refund owed is logged.
	private boolean      unsentSecondLegGiveBackEnabled     = true;
	// Handing back the money of a batch entry that was paid for by the batch's single debit and then not paid
	// out (BulkEntryRefund). Ships OFF: the refund is a payout from the bank's bulk disbursement pool to the
	// paying account, and bankers-realm has to accept one. While it is off nothing changes — such an entry's
	// money stays in the pool until back office moves it by hand. Switched off again later, anything already
	// queued is aborted for back office rather than sent.
	private boolean      bulkEntryRefundEnabled             = false;
	// Which answers FROM THE BANK to an entry's payout mean "definitely not paid", and so hand its money back.
	// Empty means none. As with every such list, an ambiguous answer (096, a 009 of the bank's own) must never
	// be on it: after one the payout may still have landed, and a refund on top of it pays twice. An ArrayList
	// because it is asked about replies that carry no code at all.
	private List<String> bulkEntryRefundResponseCodes       = new ArrayList<>();
	// Giving a wallet-to-bank's WALLET debit back once its bank credit is known not to have happened
	// (TransactionServiceImpl.refundsWalletDebit, TransactionProcessor.reverseWalletDebit). Ships OFF: it posts a
	// REVERSAL of the withdrawal to the wallet platform, and that platform has to support one first. While it is
	// off nothing changes — the refund stays back office's to make by hand. Switched off again later, anything
	// already queued is aborted for back office rather than sent.
	private boolean      walletDebitReversalEnabled         = false;
	// Which answers FROM THE BANK to that credit mean "definitely not credited", and so refund the wallet. Empty
	// means none. An answer that is not listed is left for a person on purpose: after an ambiguous one (096, a
	// 009 of the bank's own) the credit may still have landed, and a refund on top of it pays the customer twice.
	// Back office's own "the bank account was not credited" carries no code and is not subject to this list.
	// An ArrayList for the reason the reversal lists above are one: it must answer "no" about a missing code.
	private List<String> reverseWalletDebitResponseCodes    = new ArrayList<>();
	// Held utility-payment enquiry (TransactionProcessor.reconcileHeldUtilityPayments). Ships ON. The
	// utility-aggregator build that answers 025/009 — and 000 only for a payment the provider accepted — MUST be
	// live first: a retired "004" is read as "ask again", but an older aggregator answers 000 for a payment some
	// billers refused, and this side cannot tell.
	private boolean      utilityOutcomeEnquiryEnabled       = true;
	// No enquiry before a payment is this old: the aggregator may still be saving its own row, and an early
	// "not found" would fail a payment it is about to record.
	private int          utilityOutcomeEnquiryGraceMinutes  = 10;
	// At most one enquiry per interval (the claim stamps `updated` and gates on it), at most maxAttempts times:
	// 432 × 5 min = 2,160 min ≈ 36 h — long enough for ZIMRA, which resolves just after midnight, whatever time
	// the payment was made. A repeated "outcome unknown" (096) reaches the cap after two enquiries instead.
	private int          utilityOutcomeEnquiryIntervalMinutes = 5;
	private int          utilityOutcomeEnquiryMaxAttempts   = 432;
	private int          maxBeneficiariesPerClient          = 30; // (fallback) MAX_BENEFICIARIES_PER_CLIENT
	private List<String> paymentAllowedCurrencies           = List.of("USD");
	private List<String> multiSourceBatchCurrencies         = List.of("USD", "ZWG");

	// Invoice discounting — BR disbursement pipeline
	private int          invoiceDisbursementMaxAttempts     = 5;
	// QA/ops back-door: enables POST /api/back-office/utility/invoice-disbursement/run-now, which
	// drives disbursement of BANK_APPROVED invoices outside the scheduled job's cron window.
	// Default OFF; never enable in production — prod disburses via the scheduled job only.
	private boolean      qaInvoiceDisbursementRunNowEnabled = false;
	// Currency of the BR overdraft facility (the supplier limit carries no currency locally)
	private String       overdraftFacilityLimitCurrency    = "USD";

	// (fallback) AIRTIME_PRODUCTS — same JSON shape as a System Setting.
	// Airtime provider products — keyed by provider name (e.g., "NetOne")
	// Providers with products require the user to select from the list instead of entering a custom amount
	private Map<String, List<AirtimeProduct>> airtimeProducts = Map.of();

	@Data
	public static class AirtimeProduct {
		private String displayName;
		private String name;
		private int    price; // in cents
	}

	// SECURITY: IP address resolution configuration
	// Set to true if application is behind CloudFlare (trusts CF-Connecting-IP header)
	private boolean      behindCloudFlare                   = true;
	// Set to true if application is behind a reverse proxy (uses X-Forwarded-For rightmost IP)
	private boolean      behindReverseProxy                 = true;

	// Report email subscriptions — every list below is a (fallback): the live value is the matching
	// RecipientList System Setting row when one exists (see SystemSettingService.getRecipients).
	private List<String> payrollReportRecipients                  = List.of();
	private List<String> payrollReportCcRecipients                = List.of();
	private List<String> transactionsReportRecipients             = List.of();
	private List<String> transactionsReportCcRecipients           = List.of();
	private List<String> rtgsReportRecipients                     = List.of();
	private List<String> rtgsReportCcRecipients                   = List.of();
	private List<String> privateBankingActivityReportRecipients   = List.of();
	private List<String> privateBankingActivityReportCcRecipients = List.of();
	private List<String> transactionSummaryReportRecipients       = List.of();
	private List<String> transactionSummaryReportCcRecipients     = List.of();

	// Service request notification recipients
	private List<String> serviceRequestNotificationRecipients   = List.of();
	private List<String> serviceRequestNotificationCcRecipients = List.of();

	// RTGS review notification recipients
	private List<String> rtgsReviewNotificationRecipients   = List.of();
	private List<String> rtgsReviewNotificationCcRecipients = List.of();

	// Standing Orders — tunable retry / cap rules.
	// Defaults match the original hardcoded values in StandingOrderServiceImpl.
	// Override via config-server for env-specific tuning (e.g. extending limits
	// when a regulator changes maximum mandate length).
	private int standingOrderMaxRetries          = 2;   // retries WITHIN one occurrence
	private int standingOrderAutoPauseThreshold  = 3;   // consecutive failed occurrences before auto-pause
	private int standingOrderMaxOccurrences      = 12;  // (fallback) STANDING_ORDER_MAX_OCCURRENCES — cap on totalOccurrences
	private int standingOrderMaxMonths           = 12;  // (fallback) STANDING_ORDER_MAX_MONTHS — cap on (endDate − startDate) in months
	private int standingOrderExecutionDayCap     = 28;  // cap day-of-month to dodge Feb / short months
	private int standingOrderProcessorThreads    = 5;   // parallelism for due-order execution; lower than batchProcessorThreads since SO load is monthly
	private int standingOrderPollerLimit         = 200; // cap on getDueOrders result per tick — defends against RETRYING backlog growth

	// Invoice discounting — numeric/risk parameters live in SystemSetting (runtime-tunable);
	// only the email recipient lists stay in config-server.
	private List<String> invoiceReviewNotificationRecipients   = List.of();
	private List<String> invoiceReviewNotificationCcRecipients = List.of();
	private List<String> invoiceDisbursementRegisterRecipients   = List.of();
	private List<String> invoiceDisbursementRegisterCcRecipients = List.of();
	private List<String> invoiceFacilityNotificationRecipients   = List.of();
	private List<String> invoiceFacilityNotificationCcRecipients = List.of();

	// Tiered approval — whether the initiator's transaction-detail page exposes the names of
	// pending-tier approvers. Per-participant override may follow if a large corporate requires anonymity.
	private boolean showApproverNamesToInitiator = true; // (fallback) SHOW_APPROVER_NAMES_TO_INITIATOR

	// Telegraphic transfers — recipient lists and form option lists come from config-server;
	// defaults keep dev environments working without it.
	private boolean      telegraphicTransferNotificationsEnabled    = true; // (fallback) TELEGRAPHIC_TRANSFER_NOTIFICATIONS_ENABLED
	private List<String> telegraphicTransferNotificationRecipients  = List.of();
	private List<String> telegraphicTransferNotificationCcRecipients = List.of();
	private List<String> telegraphicTransferSupportedCurrencies     = List.of("USD", "GBP", "EUR", "ZAR");
	// ISO 20022 / RBZ purpose codes; the form hides the purpose-code dropdown while empty.
	private List<String> telegraphicTransferPurposeCodes            = List.of();
	// TT reference — International Banking use a running number matching their internal register
	// (YYMMDD + "INNTT" + sequence, e.g. 260722INNTT01). The seed is the LAST number already used in
	// that register; the first system-issued reference is seed + 1. ⚠️ Set the real seed from IB in
	// config-server before go-live, otherwise numbering restarts from 1.
	private long telegraphicTransferReferenceSeed       = 0L;
	private int  telegraphicTransferReferencePadWidth   = 2;   // minimum digits; grows naturally past 99

	// Back office department segregation — when true, a back office approver may only approve work
	// initiated within their own department (layered on top of the granular approve permission and
	// maker-checker). Global kill-switch: set false to let any approver decide cross-department
	// without unassigning departments from every user — for an emergency where cross-team approval
	// is needed. The per-user null-department skip already covers gradual rollout.
	// (fallback) DEPARTMENT_SEGREGATION_ENABLED — the emergency flip happens on the System Setting, no restart.
	private boolean departmentSegregationEnabled = true;

	// Back office dual control on client onboarding and maintenance. When true every gated mutation
	// is captured as a BackOfficeChangeRequest and applied only after a second officer approves —
	// credentials included. Set false and the capture endpoints apply immediately again, which is
	// the agreed rollback: if dual control ever blocks onboarding, ops restores the previous
	// behaviour with a config flip instead of waiting for a redeploy.
	//
	// Ships OFF (house rule for a new control): a release with no config-server entry must not
	// switch dual control on in production before ops has named the checkers — a forgotten entry
	// then does nothing, rather than silently changing how the onboarding team works. Ops turns it
	// on per environment when the approver roles are staffed. Note the PERMISSION rules are not
	// behind this flag: the role-grant deploy script must run regardless, or the screens go dark.
	//
	// Deliberately a ServiceConfig flag and NOT a ClientFeature: the matrix gates CLIENT-facing
	// capabilities per participant type, whereas this changes how back office staff work.
	private boolean onboardingMakerCheckerEnabled = false;
}
