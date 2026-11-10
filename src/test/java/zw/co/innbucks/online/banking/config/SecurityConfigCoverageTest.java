package zw.co.innbucks.online.banking.config;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Locks the SecurityConfig URL rules to their granular authorities by reading
 * the source. A failure means a rule was removed, renamed or reordered —
 * decide deliberately, then update both the config and this test.
 *
 * Source-based on purpose: booting the real filter chain needs the full
 * context (config server, Hazelcast); string assertions catch the same
 * regressions at a fraction of the cost.
 */
class SecurityConfigCoverageTest {

	private static String source;

	/**
	 * {@link #source} with every run of whitespace collapsed to a single space. Pinning a whole rule
	 * — matcher AND authorities together — is the only way to catch an authority being swapped on an
	 * existing matcher, but a literal multi-line snippet would then fail on indentation or on whether
	 * this checkout landed CRLF or LF. Assert against this instead.
	 */
	private static String flatSource;

	@BeforeAll
	static void readSource() throws Exception {
		source = Files.readString(Path.of(
				"src/main/java/zw/co/innbucks/online/banking/config/SecurityConfig.java"));
		flatSource = source.replaceAll("\\s+", " ");
	}

	private static int positionOf(String snippet) {
		int index = source.indexOf(snippet);
		assertThat(index).as("SecurityConfig must contain: %s", snippet).isNotNegative();
		return index;
	}

	private void assertRule(String pattern, String authority) {
		int patternIndex = positionOf(pattern);
		String afterPattern = source.substring(patternIndex);
		int authorityIndex = afterPattern.indexOf(authority);
		assertThat(authorityIndex)
				.as("rule for %s must grant %s", pattern, authority)
				.isNotNegative();
	}

	@Test
	void noLegacyRoleBundlesRemain() {
		assertThat(source).doesNotContain("BACK_OFFICE_TELLER", "BACK_OFFICE_OPERATIONS",
				"BACK_OFFICE_SYSTEM_SUPPORT", "\"BACK_OFFICE\"", "BACK_OFFICE_TT_", "BACK_OFFICE_CREDIT_");
	}

	@Test
	void adminRulesUseGranularAuthorities() {
		assertRule("\"/api/admin/user/paginated\"", "USERS_VIEW");
		assertRule("\"/api/admin/user/**\"", "USERS_MANAGE");
		assertRule("\"/api/admin/role/paginated\"", "ROLES_VIEW");
		assertRule("\"/api/admin/role/**\"", "ROLES_MANAGE");
		assertRule("\"/api/admin/system-settings/**\"", "SYSTEM_SETTINGS_MANAGE");
	}

	@Test
	void rtgsReviewSplitsViewFromApprove() {
		assertRule("HttpMethod.GET, \"/back-office/transactions/rtgs/**\"", "RTGS_VIEW");
		assertRule(".requestMatchers(\"/api/back-office/transactions/rtgs/**\")", "RTGS_APPROVE");
	}

	@Test
	void invoiceDiscountingReviewSplitsViewProcessApprove() {
		assertRule("\"/back-office/invoice-discounting/**\"", "INVOICE_DISCOUNTING_VIEW");
		assertRule("\"/api/back-office/invoice-discounting/*/approve\"", "INVOICE_DISCOUNTING_APPROVE");
		assertRule(".requestMatchers(\"/api/back-office/invoice-discounting/**\")", "INVOICE_DISCOUNTING_PROCESS");

		// Reject is open to EITHER authority, mirroring telegraphic transfers: dual control stops one
		// person paying money out, not one person refusing. Pinned as the whole rule — assertRule only
		// searches FORWARD, so it would happily pass on an authority belonging to a later rule.
		assertThat(flatSource).contains(
				".requestMatchers(HttpMethod.POST, \"/api/back-office/invoice-discounting/*/reject\") "
						+ ".hasAnyAuthority(\"ROLE_ADMIN\", \"INVOICE_DISCOUNTING_PROCESS\", "
						+ "\"INVOICE_DISCOUNTING_APPROVE\")");

		// The CSV export is matched by the invoice-discounting GET view pattern too, so its own rule
		// must sit ABOVE the view rule — that ordering is the only thing keeping a viewer from taking
		// a copy of client names and settlement accounts out of the bank.
		assertRule("HttpMethod.GET, \"/api/back-office/invoice-discounting/export\"",
				"INVOICE_DISCOUNTING_EXPORT");
		assertThat(positionOf("HttpMethod.GET, \"/api/back-office/invoice-discounting/export\""))
				.isLessThan(positionOf("\"/api/back-office/invoice-discounting/**\""));
	}

	@Test
	void unconfirmedWalletTransfersAnswerOnlyToTheirOwnPermission() {
		// The controller carries no @PreAuthorize, so this rule is the whole gate — on reading the queue AND on
		// settling a line. Pinned as the whole rule so an authority cannot be swapped or widened unnoticed.
		assertThat(flatSource).contains(
				".requestMatchers(\"/back-office/transactions/wallet-outcomes/**\", "
						+ "\"/api/back-office/transactions/wallet-outcomes/**\") "
						+ ".hasAnyAuthority(\"ROLE_ADMIN\", \"WALLET_OUTCOME_PROCESS\")");
		// Both paths are inside /back-office/transactions/**: below the catch-all, TRANSFER_VIEW would read the
		// queue and the POST would fall to whichever transaction rule matched first.
		assertThat(positionOf("\"/back-office/transactions/wallet-outcomes/**\""))
				.isLessThan(positionOf("HttpMethod.GET, \"/back-office/transactions/**\""));
	}

	/**
	 * The bank's own ZIMRA tax. Pinned as whole rules: the capture half and the approve half must stay
	 * separately grantable, and neither may drift onto a permission the front counter already holds.
	 */
	@Test
	void bankTaxSplitsTheMakerFromTheCheckerOnItsOwnPermissions() {
		assertThat(flatSource).contains(
				".requestMatchers(HttpMethod.POST, \"/api/back-office/bank-tax/registration/**\") "
						+ ".hasAnyAuthority(\"ROLE_ADMIN\", \"ZIMRA_TAX_PAY_INITIATE\")");
		assertThat(flatSource).contains(
				".requestMatchers(HttpMethod.POST, \"/api/back-office/bank-tax/payments/initiate\", "
						+ "\"/api/back-office/bank-tax/payments/cancel\") "
						+ ".hasAnyAuthority(\"ROLE_ADMIN\", \"ZIMRA_TAX_PAY_INITIATE\")");
		assertThat(flatSource).contains(
				".requestMatchers(HttpMethod.POST, \"/api/back-office/bank-tax/payments/initiate/approval\", "
						+ "\"/api/back-office/bank-tax/payments/approve\", "
						+ "\"/api/back-office/bank-tax/payments/reject\", "
						+ "\"/api/back-office/bank-tax/payments/resend-token\", "
						+ "\"/api/back-office/bank-tax/payments/resendToken/alternateChannel\") "
						+ ".hasAnyAuthority(\"ROLE_ADMIN\", \"ZIMRA_TAX_PAY_APPROVE\")");
		assertThat(flatSource).contains(
				".requestMatchers(HttpMethod.GET, \"/back-office/bank-tax/registration\", "
						+ "\"/back-office/bank-tax/payments/new\") "
						+ ".hasAnyAuthority(\"ROLE_ADMIN\", \"ZIMRA_TAX_PAY_INITIATE\")");
		assertThat(flatSource).contains(
				".requestMatchers(HttpMethod.GET, \"/back-office/bank-tax/**\", \"/api/back-office/bank-tax/**\") "
						+ ".hasAnyAuthority(\"ROLE_ADMIN\", \"ZIMRA_TAX_PAY_INITIATE\", \"ZIMRA_TAX_PAY_APPROVE\")");
		assertThat(flatSource).contains(
				".requestMatchers(\"/back-office/bank-tax/**\", \"/api/back-office/bank-tax/**\") "
						+ ".hasAuthority(\"ROLE_ADMIN\")");

		// Order: every specific rule above the read rule, the read rule above the shut-everything-else
		// rule, and all of it above the back office backstop.
		int read = positionOf("HttpMethod.GET, \"/back-office/bank-tax/**\"");
		assertThat(positionOf("HttpMethod.POST, \"/api/back-office/bank-tax/registration/**\"")).isLessThan(read);
		assertThat(positionOf("HttpMethod.POST, \"/api/back-office/bank-tax/payments/initiate\"")).isLessThan(read);
		assertThat(positionOf("\"/api/back-office/bank-tax/payments/initiate/approval\"")).isLessThan(read);
		assertThat(positionOf("HttpMethod.GET, \"/back-office/bank-tax/registration\"")).isLessThan(read);
		int shut = positionOf(".requestMatchers(\"/back-office/bank-tax/**\"");
		assertThat(read).isLessThan(shut);
		assertThat(shut).isLessThan(positionOf("\"/back-office/**\", \"/api/back-office/**\""));

		// Outside the trees the front-counter ZIMRA permissions open.
		assertThat(source).doesNotContain("/back-office/zimra/bank-tax", "/api/back-office/utility/bank-tax");
		// And the front-counter permissions open nothing here.
		int from = positionOf("HttpMethod.POST, \"/api/back-office/bank-tax/registration/**\"");
		int to = source.indexOf(".hasAuthority(\"ROLE_ADMIN\")", shut);
		assertThat(source.substring(from, to))
				.doesNotContain("\"ZIMRA_VIEW\"", "\"ZIMRA_PROCESS\"", "TRANSFER_");
	}

	/** Finance look an account up before nominating it: the inquiry rule gains that one authority and no other. */
	@Test
	void accountInquiryAlsoServesTheBankTaxRegistrationAndNothingElseNew() {
		assertThat(flatSource).contains(
				".requestMatchers(HttpMethod.GET, \"/api/back-office/accounts/*/details\") "
						+ ".hasAnyAuthority(\"ROLE_ADMIN\", \"TRANSFER_INITIATE\", \"CORPORATE_ACCOUNTS_VIEW\", "
						+ "\"ZIMRA_TAX_PAY_INITIATE\")");
	}

	@Test
	void rtgsHolidayCalendarSplitsViewFromManage() {
		assertRule("HttpMethod.GET, \"/back-office/stp/holidays\"", "RTGS_HOLIDAYS_VIEW");
		assertRule(".requestMatchers(\"/api/back-office/stp/holidays/**\")", "RTGS_HOLIDAYS_MANAGE");
		// The GET rule must stay first, or every read would demand the manage authority.
		assertThat(positionOf("HttpMethod.GET, \"/back-office/stp/holidays\""))
				.isLessThan(positionOf(".requestMatchers(\"/api/back-office/stp/holidays/**\")"));
	}

	@Test
	void stpMessagesPortalIsGetOnlyAndReadOnly() {
		assertRule("HttpMethod.GET, \"/back-office/stp/messages\"", "STP_MESSAGES_VIEW");

		// The CSV export is matched by the /messages/** GET view pattern too, so its own rule must
		// sit ABOVE the view rule — that ordering is the only thing keeping a viewer from taking a
		// copy of the traffic out of the bank.
		assertRule("HttpMethod.GET, \"/api/back-office/stp/messages/export\"", "STP_MESSAGES_EXPORT");
		assertThat(positionOf("HttpMethod.GET, \"/api/back-office/stp/messages/export\""))
				.isLessThan(positionOf("\"/api/back-office/stp/messages/**\""));

		// The portal rule itself stays READ-only. The message traffic does now carry mutations
		// (resubmit and the maker-checker actions below), but each arrives with its own explicit
		// verb-scoped rule — a verb-less matcher here would silently hand one of them an authority
		// written for reading.
		assertThat(source).doesNotContain(".requestMatchers(\"/api/back-office/stp/messages/**\")");

		// Holiday rules stay above the messages rules; neither may sit under a /back-office/stp/** catch-all.
		assertThat(positionOf("HttpMethod.GET, \"/back-office/stp/holidays\""))
				.isLessThan(positionOf("HttpMethod.GET, \"/back-office/stp/messages\""));
		assertThat(source).doesNotContain("\"/back-office/stp/**\"", "\"/api/back-office/stp/**\"");
	}

	/**
	 * The STP resubmit path re-sends a real RTGS payment to the central bank, and
	 * BackOfficeStpMessageActionApiController carries NO method annotations — these matchers ARE
	 * the maker/checker gate. Delete or reorder one and nothing else in the app complains.
	 */
	@Test
	void stpMessageActionsSplitTheMakerFromTheChecker() {
		// makers: each verb raises under its OWN initiate authority; cancel (withdraw your own
		// request) is open to any of the three
		assertRule("HttpMethod.POST, \"/api/back-office/stp/messages/*/resubmit\"", "STP_MESSAGE_RESUBMIT_INITIATE");
		assertRule("HttpMethod.POST, \"/api/back-office/stp/messages/*/repair\"", "STP_MESSAGE_REPAIR_INITIATE");
		assertRule("HttpMethod.POST, \"/api/back-office/stp/messages/*/reprocess\"", "STP_MESSAGE_REPROCESS_INITIATE");
		assertRule("HttpMethod.POST, \"/api/back-office/stp/message-actions/*/cancel\"", "STP_MESSAGE_RESUBMIT_INITIATE");
		assertRule("HttpMethod.POST, \"/api/back-office/stp/message-actions/*/cancel\"", "STP_MESSAGE_REPAIR_INITIATE");
		assertRule("HttpMethod.POST, \"/api/back-office/stp/message-actions/*/cancel\"", "STP_MESSAGE_REPROCESS_INITIATE");

		// checkers: the decision endpoints are shared, so any verb's APPROVE authority opens them
		// (the service still routes each request to ITS action's permission)
		assertRule("\"/api/back-office/stp/message-actions/initiate/approval\"", "STP_MESSAGE_RESUBMIT_APPROVE");
		assertRule("\"/api/back-office/stp/message-actions/initiate/approval\"", "STP_MESSAGE_REPAIR_APPROVE");
		assertRule("\"/api/back-office/stp/message-actions/initiate/approval\"", "STP_MESSAGE_REPROCESS_APPROVE");
		assertRule("\"/api/back-office/stp/message-actions/approve\"", "STP_MESSAGE_RESUBMIT_APPROVE");
		assertRule("\"/api/back-office/stp/message-actions/reject\"", "STP_MESSAGE_RESUBMIT_APPROVE");
		assertRule("\"/api/back-office/stp/message-actions/resend-token\"", "STP_MESSAGE_RESUBMIT_APPROVE");
		assertRule("\"/api/back-office/stp/message-actions/resendToken/alternateChannel\"", "STP_MESSAGE_RESUBMIT_APPROVE");

		// reads are the VIEW permission's, and its GET rule MUST stay below every mutation rule —
		// hoisted above them it would swallow nothing (they are POSTs), but a later verb-less
		// variant of it would hand approve/reject to anyone who can read the queue.
		assertRule("HttpMethod.GET, \"/api/back-office/stp/message-actions/**\"", "STP_MESSAGES_VIEW");
		assertThat(positionOf("HttpMethod.POST, \"/api/back-office/stp/messages/*/resubmit\""))
				.isLessThan(positionOf("HttpMethod.GET, \"/api/back-office/stp/message-actions/**\""));
		assertThat(positionOf("HttpMethod.POST, \"/api/back-office/stp/messages/*/repair\""))
				.isLessThan(positionOf("HttpMethod.GET, \"/api/back-office/stp/message-actions/**\""));
		assertThat(positionOf("HttpMethod.POST, \"/api/back-office/stp/messages/*/reprocess\""))
				.isLessThan(positionOf("HttpMethod.GET, \"/api/back-office/stp/message-actions/**\""));
		assertThat(positionOf("HttpMethod.POST, \"/api/back-office/stp/message-actions/*/cancel\""))
				.isLessThan(positionOf("HttpMethod.GET, \"/api/back-office/stp/message-actions/**\""));

		// and none of them may be reduced to a verb-less catch-all over the action endpoints
		assertThat(source).doesNotContain(".requestMatchers(\"/api/back-office/stp/message-actions/**\")");

	}

	/**
	 * Capturing a client change and deciding one must never be satisfiable by the same permission, or
	 * the four-eyes rule collapses back into two for anybody holding it. The onboarding controller
	 * carries NO method annotations — these matchers ARE the maker/checker gate, so removing or
	 * reordering one takes the gate with it and nothing else in the app complains.
	 */
	@Test
	void clientChangeCapturesAreSplitFromTheirApprovals() {

		// makers: onboarding captures behind the capture authority
		// Pinned as whole rule text: both capture paths and their authority together, so neither the
		// account path being dropped nor the authority being swapped can pass. Approval tiers and
		// individual onboarding are captured on their own screens' existing endpoints, so there is
		// deliberately no capture route for either here.
		assertThat(flatSource).contains(
				".requestMatchers(HttpMethod.POST, \"/api/back-office/onboarding/client/*/user\", "
						+ "\"/api/back-office/onboarding/client/*/account\") "
						+ ".hasAnyAuthority(\"ROLE_ADMIN\", \"ONBOARDING_INITIATE\")");

		// checkers: the decision endpoints take EITHER approve authority — the queue mixes both
		// families and the service routes each request to its own action's permission
		assertRule("\"/api/back-office/onboarding/requests/initiate/approval\"", "ONBOARDING_APPROVE");
		assertRule("\"/api/back-office/onboarding/requests/approve\"", "CLIENT_MAINTAIN_APPROVE");

		// The decision rule must NOT admit a capture authority. Pinned as whole rule text because
		// assertRule only searches forward and would happily pass on a later rule's authority.
		assertThat(flatSource).contains(
				".requestMatchers(HttpMethod.POST, \"/api/back-office/onboarding/requests/initiate/approval\", "
						+ "\"/api/back-office/onboarding/requests/approve\", "
						+ "\"/api/back-office/onboarding/requests/reject\", "
						+ "\"/api/back-office/onboarding/requests/resend-token\", "
						+ "\"/api/back-office/onboarding/requests/resendToken/alternateChannel\") "
						+ ".hasAnyAuthority(\"ROLE_ADMIN\", \"ONBOARDING_APPROVE\", \"CLIENT_MAINTAIN_APPROVE\")");

		// cancel is the MAKER withdrawing their own capture, so it takes the capture authorities
		assertRule("HttpMethod.POST, \"/api/back-office/onboarding/requests/*/cancel\"", "ONBOARDING_INITIATE");
		assertRule("HttpMethod.POST, \"/api/back-office/onboarding/requests/*/cancel\"", "CLIENT_MAINTAIN_INITIATE");

		// the GET rule must stay BELOW every decision rule, and must never become verb-less — a
		// verb-less variant of it would hand approve and reject to anyone who can read the queue
		assertThat(positionOf("HttpMethod.POST, \"/api/back-office/onboarding/requests/initiate/approval\""))
				.isLessThan(positionOf("\"/api/back-office/onboarding/requests/**\""));
		assertThat(source).doesNotContain(".requestMatchers(\"/api/back-office/onboarding/**\")",
				".requestMatchers(\"/api/back-office/onboarding/requests/**\")");

		// The request DETAILS page is where a decision is actually taken, and it is the address the
		// approvers' notification links to. Drop this path and every one of those links lands on a
		// login redirect for a user who is already signed in and entitled to be there.
		assertRule("\"/back-office/onboarding/approvals/*\"", "ONBOARDING_APPROVE");
		assertRule("\"/back-office/onboarding/approvals/*\"", "CLIENT_MAINTAIN_APPROVE");
		assertRule("\"/back-office/onboarding/approvals/*\"", "ONBOARDING_VIEW");

		// The whole READ rule, pinned as one string. It is the only gate on every onboarding GET —
		// the queue, one request, the header counts, and the per-client banner feed
		// (/requests/for-client/*), which is covered by the requests/** pattern rather than by a rule
		// of its own. Narrow that pattern, or drop an authority from it, and a read silently either
		// falls through to the back office backstop or shuts out the makers it is meant to serve.
		assertThat(flatSource).contains(
				".requestMatchers(HttpMethod.GET, \"/back-office/onboarding/approvals\", "
						+ "\"/back-office/onboarding/approvals/*\", "
						+ "\"/api/back-office/onboarding/requests/**\") "
						+ ".hasAnyAuthority(\"ROLE_ADMIN\", \"ONBOARDING_VIEW\", \"ONBOARDING_APPROVE\", "
						+ "\"CLIENT_MAINTAIN_APPROVE\", \"ONBOARDING_INITIATE\", \"CLIENT_MAINTAIN_INITIATE\")");
	}

	/**
	 * The rerouted mutations now demand the capture authority instead of the screen's old manage
	 * permission, and each rule must sit ABOVE the per-screen catch-all that would otherwise claim it.
	 * Lose the ordering and a plain manage holder applies a client change with no second officer.
	 */
	@Test
	void rerouteMutationsDemandTheCaptureAuthority() {

		assertRule("HttpMethod.PUT, \"/api/back-office/client/*/approval-tiers\")", "ONBOARDING_INITIATE");
		assertRule("HttpMethod.POST, \"/api/back-office/client/*/user/*/profile-access\")", "CLIENT_MAINTAIN_INITIATE");
		assertRule("HttpMethod.PUT, \"/api/back-office/client/*/user/status\"", "CLIENT_MAINTAIN_INITIATE");
		assertRule("HttpMethod.DELETE, \"/api/back-office/client/*/user/*/delete\"", "CLIENT_MAINTAIN_INITIATE");
		assertRule("HttpMethod.PUT, \"/api/back-office/client/*/details\"", "CLIENT_MAINTAIN_INITIATE");
		assertRule("HttpMethod.POST, \"/api/back-office/client/*/convert-to-individual\"", "CLIENT_MAINTAIN_INITIATE");
		assertRule("HttpMethod.DELETE, \"/api/back-office/accounts/client/*/account/*\"", "CLIENT_MAINTAIN_INITIATE");
		assertRule("HttpMethod.POST, \"/api/back-office/individual\")", "ONBOARDING_INITIATE");
		assertRule("HttpMethod.DELETE, \"/api/back-office/individual/*\")", "CLIENT_MAINTAIN_INITIATE");

		// The four rules below each carry MORE THAN ONE path, and assertRule only searches FORWARD
		// from the first path it finds — so it would still pass on a later rule's authority after a
		// path was quietly dropped from the list. Pinned as whole rule text instead: the matcher,
		// every path in it and the authority together.

		// Individual maintenance. All three paths share one rule, and each is the only gate on its
		// screen's mutation — the profile's details, whether the profile is active, and whether its
		// single login is. Drop /user/status from the list and deactivating that login falls through
		// to the INDIVIDUALS_MANAGE catch-all below, which is the very permission this reroute took
		// it off: one officer would suspend somebody's access with nobody checking.
		assertThat(flatSource).contains(
				".requestMatchers(HttpMethod.PUT, \"/api/back-office/individual/*/details\", "
						+ "\"/api/back-office/individual/*/status\", "
						+ "\"/api/back-office/individual/*/user/status\") "
						+ ".hasAnyAuthority(\"ROLE_ADMIN\", \"CLIENT_MAINTAIN_INITIATE\")");

		// Profile access: re-mandating and suspending a link. A link is what lets somebody act — and
		// move money — at a company they do not belong to, so both must demand the capture authority
		// rather than the PROFILE_ACCESS_MANAGE that the verb-less rule further down still grants.
		assertThat(flatSource).contains(
				".requestMatchers(HttpMethod.PUT, "
						+ "\"/api/back-office/client/*/user/*/profile-access/*/permissions\", "
						+ "\"/api/back-office/client/*/user/*/profile-access/*/status\") "
						+ ".hasAnyAuthority(\"ROLE_ADMIN\", \"CLIENT_MAINTAIN_INITIATE\")");

		// ...and revoking one.
		assertThat(flatSource).contains(
				".requestMatchers(HttpMethod.DELETE, \"/api/back-office/client/*/user/*/profile-access/*\") "
						+ ".hasAnyAuthority(\"ROLE_ADMIN\", \"CLIENT_MAINTAIN_INITIATE\")");

		// The corporate client mutations. /client/status names the client in the BODY, not the path,
		// so no narrower rule can key on it — this matcher is the whole of what stands between a
		// plain CORPORATE_DETAILS_MANAGE holder and deactivating a company single-handed.
		assertThat(flatSource).contains(
				".requestMatchers(HttpMethod.PUT, \"/api/back-office/client/*/details\", "
						+ "\"/api/back-office/client/status\") "
						+ ".hasAnyAuthority(\"ROLE_ADMIN\", \"CLIENT_MAINTAIN_INITIATE\")");

		// each capture rule precedes the per-screen rule that would otherwise swallow it
		assertThat(positionOf("HttpMethod.PUT, \"/api/back-office/client/*/user/status\""))
				.isLessThan(positionOf(".requestMatchers(\"/api/back-office/client/*/user/**\")"));
		assertThat(positionOf("HttpMethod.PUT, \"/api/back-office/client/*/approval-tiers\")"))
				.isLessThan(positionOf(".requestMatchers(\"/api/back-office/client/*/approval-tiers/**\")"));
		assertThat(positionOf("HttpMethod.POST, \"/api/back-office/client/*/user/*/profile-access\")"))
				.isLessThan(positionOf(".requestMatchers(\"/api/back-office/client/*/user/*/profile-access\","));
		assertThat(positionOf("HttpMethod.DELETE, \"/api/back-office/accounts/client/*/account/*\""))
				.isLessThan(positionOf(".requestMatchers(\"/api/back-office/accounts/**\")"));
		assertThat(positionOf("HttpMethod.POST, \"/api/back-office/individual\")"))
				.isLessThan(positionOf(".requestMatchers(\"/api/back-office/individual/**\")"));
		// individual maintenance ahead of the INDIVIDUALS_MANAGE catch-all it was taken off
		assertThat(positionOf("HttpMethod.PUT, \"/api/back-office/individual/*/details\""))
				.isLessThan(positionOf(".requestMatchers(\"/api/back-office/individual/**\")"));
		// both profile-access mutation rules ahead of the verb-less PROFILE_ACCESS_MANAGE rule
		assertThat(positionOf("HttpMethod.PUT, \"/api/back-office/client/*/user/*/profile-access/*/permissions\""))
				.isLessThan(positionOf(".requestMatchers(\"/api/back-office/client/*/user/*/profile-access\","));
		assertThat(positionOf("HttpMethod.DELETE, \"/api/back-office/client/*/user/*/profile-access/*\""))
				.isLessThan(positionOf(".requestMatchers(\"/api/back-office/client/*/user/*/profile-access\","));
		// and the client details/status rule ahead of the CORPORATE_DETAILS_MANAGE catch-all
		assertThat(positionOf("HttpMethod.PUT, \"/api/back-office/client/*/details\""))
				.isLessThan(positionOf(".requestMatchers(\"/api/back-office/client/**\")"));
	}

	@Test
	void telegraphicTransferReviewSplitsViewProcessApprove() {
		assertRule("HttpMethod.GET, \"/back-office/transactions/telegraphic-transfer/**\"", "TELEGRAPHIC_TRANSFER_VIEW");
		assertRule("\"/api/back-office/transactions/telegraphic-transfer/*/approve\"", "TELEGRAPHIC_TRANSFER_APPROVE");
		assertRule(".requestMatchers(\"/api/back-office/transactions/telegraphic-transfer/**\")", "TELEGRAPHIC_TRANSFER_PROCESS");
	}

	@Test
	void transferRulesSplitCaptureFromApproval() {
		assertRule("\"/back-office/transfer/**\"", "TRANSFER_INITIATE");
		assertRule("\"/api/back-office/transactions/initiate\",", "TRANSFER_INITIATE");
		assertRule("\"/api/back-office/transactions/initiate/approval\"", "TRANSFER_APPROVE");
	}

	@Test
	void batchRulesSplitUploadFromApproval() {
		assertRule("HttpMethod.POST, \"/api/back-office/batch\",", "BATCH_INITIATE");
		assertRule("\"/api/back-office/batch/initiate/approval\"", "BATCH_APPROVE");
	}

	@Test
	void corporateTabsAreIndividuallyGated() {
		assertRule("corporates/*/transactions\"", "CORPORATE_TRANSACTIONS_VIEW");
		assertRule("corporates/*/authorizations\"", "CORPORATE_AUTHORIZATIONS_VIEW");
		assertRule("corporates/*/users/**\"", "CORPORATE_USERS_VIEW");
		assertRule("corporates/*/beneficiaries/**\"", "CORPORATE_BENEFICIARIES_VIEW");
		assertRule("corporates/*/standing-orders/**\"", "CORPORATE_STANDING_ORDERS_VIEW");
		assertRule("corporates/*/details\"", "CORPORATE_DETAILS_VIEW");
		assertRule("corporates/*/invoice-discounting\"", "INVOICE_DISCOUNTING_VIEW");
	}

	/**
	 * The credit-team separation (UAT round 1, J1): sizing a client's facility and reviewing the
	 * invoices drawn against it are different people. This one matcher IS the separation — pinned as
	 * whole rule text so a "tidy" back to INVOICE_DISCOUNTING_PROCESS cannot pass silently.
	 */
	@Test
	void invoiceDiscountingLimitsAreSeparatedFromInvoiceReview() {
		assertThat(flatSource).contains(
				".requestMatchers(\"/api/back-office/client/*/invoice-discounting\") "
						+ ".hasAnyAuthority(\"ROLE_ADMIN\", \"INVOICE_DISCOUNTING_LIMITS_MANAGE\")");
	}

	/**
	 * An anchor's approved supplier list decides who may draw against that debtor — a facility-sizing
	 * decision, so its writes sit with LIMITS_MANAGE and never with the reviewer's PROCESS. Reading the
	 * list is part of the tab and shares the tab's VIEW authority. Both must precede the generic
	 * client-API catch-alls, or CORPORATES_VIEW / CORPORATE_DETAILS_MANAGE would match first.
	 */
	@Test
	void approvedSupplierListIsGatedLikeTheFacilityLimits() {
		assertThat(flatSource).contains(
				".requestMatchers(HttpMethod.GET, \"/api/back-office/client/*/invoice-discounting/suppliers/**\") "
						+ ".hasAnyAuthority(\"ROLE_ADMIN\", \"INVOICE_DISCOUNTING_VIEW\")");
		assertThat(flatSource).contains(
				".requestMatchers(\"/api/back-office/client/*/invoice-discounting/suppliers/**\") "
						+ ".hasAnyAuthority(\"ROLE_ADMIN\", \"INVOICE_DISCOUNTING_LIMITS_MANAGE\")");
		assertThat(positionOf("HttpMethod.GET, \"/api/back-office/client/*/invoice-discounting/suppliers/**\""))
				.isLessThan(positionOf(".requestMatchers(\"/api/back-office/client/*/invoice-discounting/suppliers/**\")"));
		assertThat(positionOf("\"/api/back-office/client/*/invoice-discounting/suppliers/**\""))
				.isLessThan(positionOf("HttpMethod.GET, \"/api/back-office/client/**\""));
	}

	/**
	 * Every client page tree must sit in the ROLE_CLIENT list, or it falls through to
	 * anyRequest().authenticated() — reachable by any signed-in back office user. The debtor's
	 * invoice-confirmation pages are a client tree like the supplier's.
	 */
	@Test
	void debtorConfirmationPagesAreInTheClientTree() {
		assertThat(flatSource).contains("\"/invoice-discounting/**\",\"/invoice-confirmations/**\"");
	}

	@Test
	void everyBackOfficeRuleCarriesTheAdminBypass() {
		// every hasAnyAuthority rule must list ROLE_ADMIN, except the enum-built backstop
		source.lines()
				.filter(line -> line.contains(".hasAnyAuthority(\""))
				.forEach(line -> assertThat(line)
						.as("rule missing the ROLE_ADMIN break-glass bypass: %s", line.trim())
						.contains("\"ROLE_ADMIN\""));
	}

	@Test
	void specificRulesPrecedeTheirCatchAlls() {
		// RTGS before the transactions catch-all (or tellers would match transfers first)
		assertThat(positionOf("\"/back-office/transactions/rtgs/**\""))
				.isLessThan(positionOf("HttpMethod.GET, \"/back-office/transactions/**\""));
		// telegraphic transfers before the transactions catch-all (else TRANSFER_VIEW would match first)
		assertThat(positionOf("\"/back-office/transactions/telegraphic-transfer/**\""))
				.isLessThan(positionOf("HttpMethod.GET, \"/back-office/transactions/**\""));
		// run-now before the utility catch-all
		assertThat(positionOf("\"/api/back-office/utility/standing-orders/run-now\""))
				.isLessThan(positionOf(".requestMatchers(\"/api/back-office/utility/**\")"));
		// per-resource client APIs before the generic client API catch-alls
		assertThat(positionOf("\"/api/back-office/client/*/user/**\""))
				.isLessThan(positionOf("HttpMethod.GET, \"/api/back-office/client/**\""));
		// the corporate invoice-discounting config API before the generic client API catch-alls
		assertThat(positionOf("\"/api/back-office/client/*/invoice-discounting\""))
				.isLessThan(positionOf("HttpMethod.GET, \"/api/back-office/client/**\""));
		// backstop comes last among back office rules
		assertThat(positionOf("backOfficeViewAuthorities()"))
				.isGreaterThan(positionOf("\"/api/back-office/accounts/**\""));
	}

	/**
	 * Actuator arrives transitively from core and config-vault exposes every endpoint on the
	 * management port, so THIS rule is the only thing between the internet and /actuator/env.
	 * Health and info are open for Spring Boot Admin and the load balancer; everything else is
	 * denied outright (not "authenticated" — a signed-in client is authenticated too).
	 */
	@Test
	void actuatorOpensOnlyHealthAndInfoAndDeniesTheRest() {
		assertThat(flatSource).contains(
				".requestMatchers(EndpointRequest.to(HealthEndpoint.class, InfoEndpoint.class)) .permitAll()");
		assertThat(flatSource).contains(
				".requestMatchers(EndpointRequest.toAnyEndpoint()) .denyAll()");
		// the health/info permit must sit before the deny-all, or the deny swallows the probe
		assertThat(positionOf("EndpointRequest.to(HealthEndpoint.class, InfoEndpoint.class)"))
				.isLessThan(positionOf("EndpointRequest.toAnyEndpoint()"));
		// and a bare "/actuator/**" permit must never come back
		assertThat(source).doesNotContain("\"/actuator/**\"");
	}

	/**
	 * The production chain must take its CSRF rules from csrfPolicy() — CsrfPolicyTest proves what
	 * that policy exempts, which is worth nothing if the chain stops using it.
	 */
	@Test
	void csrfComesFromTheTestedPolicyAndIsNeverDisabled() {
		assertThat(flatSource).contains(".csrf(csrfPolicy())");
		assertThat(flatSource).doesNotContain("AbstractHttpConfigurer::disable");
		assertThat(source).containsOnlyOnce("ignoringRequestMatchers(");
	}

	@Test
	void clientRulesAreUntouched() {
		assertRule("\"/api/client/**\"", "hasRole(\"CLIENT\")");
	}

	@Test
	void everyClientPageTreeRequiresTheClientRole() {
		// A client page tree left out of this rule does not become public — it falls through to
		// anyRequest().authenticated(), which means ANY signed-in user reaches it, back office included.
		// /service-requests and /standing-orders were missing exactly that way.
		int clientRule = positionOf("hasRole(\"CLIENT\")");
		String clientRuleLine = source.substring(source.lastIndexOf(".requestMatchers(", clientRule), clientRule);

		assertThat(clientRuleLine)
				.as("every client-only page tree must sit in the hasRole(\"CLIENT\") matcher")
				.contains("/accounts/**")
				.contains("/batch-payments/**")
				.contains("/service-request-batches/**")
				.contains("/service-requests/**")
				.contains("/standing-orders/**")
				.contains("/transactions/**")
				.contains("/transfer/**")
				.contains("/beneficiaries/**")
				.contains("/payment/**")
				.contains("/profiles/**");

		// /exchange-rates is deliberately NOT client-gated: the back office sidebar links to it too, and
		// the controller serves a public view to an anonymous caller. Gating it would lock out back office.
		assertThat(clientRuleLine)
				.as("/exchange-rates is shared with the back office — it must NOT require ROLE_CLIENT")
				.doesNotContain("/exchange-rates");
	}

	@Test
	void adminBackstopIsSeparateFromTheBackOfficeBackstop() {
		// /admin paths get their own admin-scoped backstop, not the broad back office one.
		assertRule(".requestMatchers(\"/admin/**\", \"/api/admin/**\")", "adminViewAuthorities()");
		// the back office backstop must no longer lump the admin paths in with it.
		int boBackstop = positionOf(".requestMatchers(\"/back-office/**\", \"/api/back-office/**\")");
		String boBackstopLine = source.substring(boBackstop, source.indexOf('\n', boBackstop));
		assertThat(boBackstopLine)
				.as("back office backstop must not also match /admin paths")
				.doesNotContain("/admin/**");
		// admin backstop comes after the explicit admin rules (so they win).
		assertThat(positionOf(".requestMatchers(\"/admin/**\", \"/api/admin/**\")"))
				.isGreaterThan(positionOf("\"/api/admin/system-settings/**\""));
	}
}
