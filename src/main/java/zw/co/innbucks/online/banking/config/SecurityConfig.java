package zw.co.innbucks.online.banking.config;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.actuate.autoconfigure.security.servlet.EndpointRequest;
import org.springframework.boot.actuate.health.HealthEndpoint;
import org.springframework.boot.actuate.info.InfoEndpoint;
import org.springframework.boot.web.servlet.ServletListenerRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authorization.AuthorityAuthorizationManager;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import zw.co.innbucks.online.banking.security.StaffOnlyGate;
import zw.co.innbucks.online.banking.security.StaffOnlyRefusal;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.authentication.AuthenticationEventPublisher;
import org.springframework.security.authentication.DefaultAuthenticationEventPublisher;
import org.springframework.security.authentication.event.AuthenticationFailureBadCredentialsEvent;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.configurers.CsrfConfigurer;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.core.session.SessionRegistryImpl;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.web.DefaultRedirectStrategy;
import org.springframework.security.web.RedirectStrategy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.savedrequest.RequestCache;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import org.springframework.security.web.session.HttpSessionEventPublisher;
import org.springframework.security.web.session.InvalidSessionStrategy;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.audit.AuditEvent;
import zw.co.innbucks.online.banking.audit.AuditEventPublisher;
import zw.co.innbucks.online.banking.domain.enums.AuditAction;
import zw.co.innbucks.online.banking.domain.enums.AuditResult;
import zw.co.innbucks.online.banking.domain.model.AuthenticatedUser;
import org.springframework.security.web.session.SessionInformationExpiredEvent;
import zw.co.innbucks.online.banking.security.handlers.AccessDeniedHandlerImpl;
import zw.co.innbucks.online.banking.security.handlers.AjaxAwareAuthenticationEntryPoint;
import zw.co.innbucks.online.banking.security.handlers.AuditLogoutHandler;
import zw.co.innbucks.online.banking.security.handlers.CustomAuthenticationSuccessHandler;

import java.util.Map;
import java.util.ArrayList;
import java.util.Set;
import java.util.stream.Collectors;

@Configuration
@EnableWebSecurity
@RequiredArgsConstructor
@EnableMethodSecurity(securedEnabled = true, jsr250Enabled = true)
public class SecurityConfig {

	private final ServiceConfig                      serviceConfig;
	private final UserDetailsService                 userDetailsService;
	private final CustomAuthenticationSuccessHandler authenticationSuccessHandler;
	private final RequestCache                       requestCache;
	private final AuditEventPublisher                auditEventPublisher;
	private final AuditLogoutHandler                 auditLogoutHandler;

	private static final RedirectStrategy REDIRECT           = new DefaultRedirectStrategy();
	private static final String           LOGIN_INVALID_URL  = "/auth/login?expired=invalid";
	private static final String           LOGIN_EXPIRED_URL  = "/auth/login?expired=session";

	@Bean
	public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {

		// @formatter:off
		// Back office rules check ONE granular authority each (hasAnyAuthority — no implicit
		// ROLE_ prefix) plus the hardcoded ROLE_ADMIN break-glass bypass. GET maps to the
		// domain's _VIEW permission; mutations map to the matching act permission. Rule order
		// matters: specific paths MUST precede their catch-alls.
			http.authorizeHttpRequests(authorizeRequests -> authorizeRequests
						.requestMatchers("/auth/**",  "/api/auth/**", "/css/**", "/js/**",
								"/img/**","/svg/**", "/vendor/**")
							.permitAll()

						// ---- actuator (arrives transitively from core, served on the management port) ----
						// Health and info are what Spring Boot Admin and a load balancer probe, and neither
						// can sign in through the form, so they are open. EVERY other endpoint is denied
						// outright rather than authenticated: env/heapdump/loggers leak the whole configuration,
						// and a signed-in CLIENT is still an authenticated caller. EndpointRequest follows the
						// configured base path and management port, so a config-server change cannot strand
						// the probe on a hardcoded path string. Widening exposure in config-vault does
						// not widen access — this rule is the gate, and it is pinned by SecurityConfigCoverageTest.
						.requestMatchers(EndpointRequest.to(HealthEndpoint.class, InfoEndpoint.class))
							.permitAll()
						.requestMatchers(EndpointRequest.toAnyEndpoint())
							.denyAll()

						// ---- admin: back office users, roles, system settings ----
						.requestMatchers(HttpMethod.GET, "/admin/users/**", "/api/admin/user/paginated")
							.hasAnyAuthority("ROLE_ADMIN", "USERS_VIEW")
						.requestMatchers("/api/admin/user/**")
							.hasAnyAuthority("ROLE_ADMIN", "USERS_MANAGE")
						// the user form assigns roles, so USERS_MANAGE may also list them
						.requestMatchers(HttpMethod.GET, "/admin/roles", "/admin/permissions", "/api/admin/role/paginated", "/api/admin/permission/all")
							.hasAnyAuthority("ROLE_ADMIN", "ROLES_VIEW", "USERS_MANAGE")
						.requestMatchers("/api/admin/role/**")
							.hasAnyAuthority("ROLE_ADMIN", "ROLES_MANAGE")
						.requestMatchers(HttpMethod.GET, "/admin/departments", "/api/admin/department/paginated")
							.hasAnyAuthority("ROLE_ADMIN", "DEPARTMENTS_VIEW")
						.requestMatchers("/api/admin/department/**")
							.hasAnyAuthority("ROLE_ADMIN", "DEPARTMENTS_MANAGE")
						.requestMatchers(HttpMethod.GET, "/admin/system-settings", "/api/admin/system-settings/**")
							.hasAnyAuthority("ROLE_ADMIN", "SYSTEM_SETTINGS_VIEW")
						.requestMatchers("/api/admin/system-settings/**")
							.hasAnyAuthority("ROLE_ADMIN", "SYSTEM_SETTINGS_MANAGE")
						// the client feature matrix (per client type) and its single-client exceptions —
						// feature administration, so it rides the system settings permissions
						.requestMatchers(HttpMethod.GET, "/admin/client-features", "/api/admin/client-features/**")
							.hasAnyAuthority("ROLE_ADMIN", "SYSTEM_SETTINGS_VIEW")
						.requestMatchers("/api/admin/client-features/**")
							.hasAnyAuthority("ROLE_ADMIN", "SYSTEM_SETTINGS_MANAGE")

						// ---- audit trail. Taking a COPY away is a separate permission from reading on
						// screen, so the export rule must precede the search rule — a plain AUDIT_VIEW
						// holder can search but cannot walk out with the file. ----
						.requestMatchers(HttpMethod.GET, "/api/admin/audit/export")
							.hasAnyAuthority("ROLE_ADMIN", "AUDIT_EXPORT")
						.requestMatchers(HttpMethod.GET, "/admin/audit/**", "/api/admin/audit/**")
							.hasAnyAuthority("ROLE_ADMIN", "AUDIT_VIEW")

						// ---- RTGS review queue (client-submitted; must precede /back-office/transactions) ----
						.requestMatchers(HttpMethod.GET, "/back-office/transactions/rtgs/**", "/api/back-office/transactions/rtgs/**")
							.hasAnyAuthority("ROLE_ADMIN", "RTGS_VIEW")
						.requestMatchers("/api/back-office/transactions/rtgs/**")
							.hasAnyAuthority("ROLE_ADMIN", "RTGS_APPROVE")

						// ---- unconfirmed wallet transfers (must precede /back-office/transactions). One
						// permission reads AND settles; the service demands the officer's attestation. ----
						.requestMatchers("/back-office/transactions/wallet-outcomes/**", "/api/back-office/transactions/wallet-outcomes/**")
							.hasAnyAuthority("ROLE_ADMIN", "WALLET_OUTCOME_PROCESS")

						// ---- RTGS holiday calendar (STP ops config, proxied to trustlink-integration).
						// Future STP portal rules will claim the wider /back-office/stp/** space — keep
						// these holiday-specific matchers ABOVE any later STP catch-all. ----
						.requestMatchers(HttpMethod.GET, "/back-office/stp/holidays", "/api/back-office/stp/holidays/**")
							.hasAnyAuthority("ROLE_ADMIN", "RTGS_HOLIDAYS_VIEW")
						.requestMatchers("/api/back-office/stp/holidays/**")
							.hasAnyAuthority("ROLE_ADMIN", "RTGS_HOLIDAYS_MANAGE")

						// ---- STP message actions (maker-checker mutations on the MT103 traffic). Each
						// verb has its own explicit rule, ABOVE the GET rule — VIEW never grants a
						// mutation. Approve/reject/cancel share matchers so repair/reprocess can add
						// their APPROVE authorities here later. Cancel is the MAKER withdrawing their
						// own pending request, so the INITIATE authority gates it.
						// ROLE_ADMIN rides every rule as the house break-glass; AuthorizationServiceImpl
						// honours it too (hasBackOfficeInitiatePermission / hasBackOfficeApprovePermission),
						// so the URL gate and the service gate agree. ----
						.requestMatchers(HttpMethod.POST, "/api/back-office/stp/messages/*/resubmit")
							.hasAnyAuthority("ROLE_ADMIN", "STP_MESSAGE_RESUBMIT_INITIATE")
						.requestMatchers(HttpMethod.POST, "/api/back-office/stp/messages/*/repair")
							.hasAnyAuthority("ROLE_ADMIN", "STP_MESSAGE_REPAIR_INITIATE")
						.requestMatchers(HttpMethod.POST, "/api/back-office/stp/messages/*/reprocess")
							.hasAnyAuthority("ROLE_ADMIN", "STP_MESSAGE_REPROCESS_INITIATE")
						.requestMatchers(HttpMethod.POST, "/api/back-office/stp/message-actions/initiate/approval",
								"/api/back-office/stp/message-actions/approve", "/api/back-office/stp/message-actions/reject",
								"/api/back-office/stp/message-actions/resend-token",
								"/api/back-office/stp/message-actions/resendToken/alternateChannel")
							.hasAnyAuthority("ROLE_ADMIN", "STP_MESSAGE_RESUBMIT_APPROVE",
									"STP_MESSAGE_REPAIR_APPROVE", "STP_MESSAGE_REPROCESS_APPROVE")
						.requestMatchers(HttpMethod.POST, "/api/back-office/stp/message-actions/*/cancel")
							.hasAnyAuthority("ROLE_ADMIN", "STP_MESSAGE_RESUBMIT_INITIATE",
									"STP_MESSAGE_REPAIR_INITIATE", "STP_MESSAGE_REPROCESS_INITIATE")
						.requestMatchers(HttpMethod.GET, "/api/back-office/stp/message-actions/**")
							.hasAnyAuthority("ROLE_ADMIN", "STP_MESSAGES_VIEW")

						// ---- client change requests (dual control over onboarding and client maintenance).
						// Capturing a change and deciding it are different authorities and must never be
						// satisfiable by the same permission, or four eyes collapses back into two.
						// BackOfficeOnboardingApiController carries NO method annotations — these matchers
						// ARE the maker/checker gate, so deleting or reordering one silently removes it.
						//
						// The onboarding captures sit behind ONBOARDING_INITIATE; the maintenance captures
						// keep their own screens' rules further down (a maintenance capture is posted to the
						// endpoint it always was), and the decision endpoints below accept EITHER approve
						// authority because the queue mixes both families — the service still routes each
						// request to its own action's permission. Cancel is the MAKER withdrawing their own
						// capture, so the capture authorities gate it.
						// ROLE_ADMIN rides every rule as the house break-glass; the authorization service
						// honours it too, so the URL gate and the service gate agree. ----
						.requestMatchers(HttpMethod.POST, "/api/back-office/onboarding/client/*/user",
								"/api/back-office/onboarding/client/*/account")
							.hasAnyAuthority("ROLE_ADMIN", "ONBOARDING_INITIATE")
						// Onboarding from a file (template, check, submit) is the same capture, many rows at
						// once. The check also asks the bank about every account, so it is a capture's
						// authority, not a viewer's.
						.requestMatchers("/api/back-office/onboarding/bulk/**")
							.hasAnyAuthority("ROLE_ADMIN", "ONBOARDING_INITIATE")
						.requestMatchers(HttpMethod.POST, "/api/back-office/onboarding/requests/initiate/approval",
								"/api/back-office/onboarding/requests/approve",
								"/api/back-office/onboarding/requests/reject",
								"/api/back-office/onboarding/requests/resend-token",
								"/api/back-office/onboarding/requests/resendToken/alternateChannel")
							.hasAnyAuthority("ROLE_ADMIN", "ONBOARDING_APPROVE", "CLIENT_MAINTAIN_APPROVE")
						.requestMatchers(HttpMethod.POST, "/api/back-office/onboarding/requests/*/cancel")
							.hasAnyAuthority("ROLE_ADMIN", "ONBOARDING_INITIATE", "CLIENT_MAINTAIN_INITIATE")
						// Reading the queue is open to capturers as well as approvers: a maker needs to see
						// what became of their own captures, and the queue is the only place that says so.
						.requestMatchers(HttpMethod.GET, "/back-office/onboarding/approvals",
								"/back-office/onboarding/approvals/*",
								"/api/back-office/onboarding/requests/**")
							.hasAnyAuthority("ROLE_ADMIN", "ONBOARDING_VIEW", "ONBOARDING_APPROVE",
									"CLIENT_MAINTAIN_APPROVE", "ONBOARDING_INITIATE", "CLIENT_MAINTAIN_INITIATE")

						// ---- STP messages portal (read view of the MT103 traffic, proxied to
						// trustlink-integration). GET only on purpose: the non-GET methods deliberately
						// fall through to the back office backstop rather than being handed to a VIEW
						// authority — every mutation above carries its own explicit rule. ----
						// The export MUST stay above the view rule: the /messages/** GET pattern below
						// matches it too, and this ordering is the only thing keeping a viewer from
						// taking a copy of the traffic out of the bank.
						.requestMatchers(HttpMethod.GET, "/api/back-office/stp/messages/export")
							.hasAnyAuthority("ROLE_ADMIN", "STP_MESSAGES_EXPORT")
						.requestMatchers(HttpMethod.GET, "/back-office/stp/messages", "/back-office/stp/messages/**", "/api/back-office/stp/messages/**")
							.hasAnyAuthority("ROLE_ADMIN", "STP_MESSAGES_VIEW")

						// ---- invoice discounting review queue (client-submitted). Lists, suppliers
						// and debtors are read; review/hold/release are maker actions; approve/reject
						// are the supervisor decision. ----
						// ABOVE the view rule on purpose — first match wins, and taking a copy of
						// client names and settlement accounts out of the bank is its own permission.
						.requestMatchers(HttpMethod.GET, "/api/back-office/invoice-discounting/export")
							.hasAnyAuthority("ROLE_ADMIN", "INVOICE_DISCOUNTING_EXPORT")
						.requestMatchers(HttpMethod.GET,
								"/back-office/invoice-discounting/**", "/api/back-office/invoice-discounting/**",
								"/back-office/suppliers/**", "/api/back-office/suppliers/**",
								"/back-office/debtors/**", "/api/back-office/debtors/**")
							.hasAnyAuthority("ROLE_ADMIN", "INVOICE_DISCOUNTING_VIEW")
						.requestMatchers(HttpMethod.POST, "/api/back-office/invoice-discounting/*/approve")
							.hasAnyAuthority("ROLE_ADMIN", "INVOICE_DISCOUNTING_APPROVE")
						// Reject stays open to EITHER, mirroring telegraphic transfers below: dual control
						// exists to stop one person paying money OUT, not to stop one person refusing. An
						// officer who may hold an invoice may also turn it down outright — and before this,
						// the Reject button rendered for officers and answered them with Access denied.
						.requestMatchers(HttpMethod.POST, "/api/back-office/invoice-discounting/*/reject")
							.hasAnyAuthority("ROLE_ADMIN", "INVOICE_DISCOUNTING_PROCESS", "INVOICE_DISCOUNTING_APPROVE")
						.requestMatchers("/api/back-office/invoice-discounting/**")
							.hasAnyAuthority("ROLE_ADMIN", "INVOICE_DISCOUNTING_PROCESS")

						// ---- telegraphic transfer review queue (client-submitted, international;
						// must precede /back-office/transactions). Maker (process/request-info/
						// resume/notes) needs PROCESS; the supervisor decision needs APPROVE; reject
						// stays open to either, mirroring the review subsystem's reject gate. ----
						.requestMatchers(HttpMethod.GET, "/back-office/transactions/telegraphic-transfer/**", "/api/back-office/transactions/telegraphic-transfer/**")
							.hasAnyAuthority("ROLE_ADMIN", "TELEGRAPHIC_TRANSFER_VIEW")
						.requestMatchers(HttpMethod.POST, "/api/back-office/transactions/telegraphic-transfer/*/approve")
							.hasAnyAuthority("ROLE_ADMIN", "TELEGRAPHIC_TRANSFER_APPROVE")
						.requestMatchers(HttpMethod.POST, "/api/back-office/transactions/telegraphic-transfer/*/reject")
							.hasAnyAuthority("ROLE_ADMIN", "TELEGRAPHIC_TRANSFER_PROCESS", "TELEGRAPHIC_TRANSFER_APPROVE")
						.requestMatchers("/api/back-office/transactions/telegraphic-transfer/**")
							.hasAnyAuthority("ROLE_ADMIN", "TELEGRAPHIC_TRANSFER_PROCESS")

						// ---- back office initiated transfers ----
						.requestMatchers("/back-office/transfer/**")
							.hasAnyAuthority("ROLE_ADMIN", "TRANSFER_INITIATE")
						// ONE history and ONE detail page for every kind of back-office transaction
						// (BackOfficeTransactionKind), so these three reads open to the UNION of the kinds'
						// view permissions. That is only the door: the list returns each viewer the kinds
						// they may see, and the detail page answers not-found for a row of any other kind.
						// "/*" is one segment, so it reaches a detail page and nothing deeper; the queues
						// that share the prefix (rtgs, wallet-outcomes, telegraphic-transfer) are matched
						// above. A transfer's confirmation and every POST stay on the transfer permissions
						// below; a bank tax payment's are under /api/back-office/zimra/payments.
						.requestMatchers(HttpMethod.GET, "/back-office/transactions", "/back-office/transactions/*",
								"/api/back-office/transactions/paginated")
							.hasAnyAuthority("ROLE_ADMIN", "TRANSFER_VIEW", "ZIMRA_TAX_PAY_INITIATE", "ZIMRA_TAX_PAY_APPROVE")
						.requestMatchers(HttpMethod.GET, "/back-office/transactions/**", "/api/back-office/transactions/**")
							.hasAnyAuthority("ROLE_ADMIN", "TRANSFER_VIEW")
						.requestMatchers(HttpMethod.POST, "/api/back-office/transactions/initiate", "/api/back-office/transactions/cancel")
							.hasAnyAuthority("ROLE_ADMIN", "TRANSFER_INITIATE")
						.requestMatchers(HttpMethod.POST, "/api/back-office/transactions/initiate/approval",
								"/api/back-office/transactions/approve", "/api/back-office/transactions/reject")
							.hasAnyAuthority("ROLE_ADMIN", "TRANSFER_APPROVE")
						// token resends serve both the capture and approval 2FA flows
						.requestMatchers(HttpMethod.POST, "/api/back-office/transactions/resend-token",
								"/api/back-office/transactions/resendToken/alternateChannel")
							.hasAnyAuthority("ROLE_ADMIN", "TRANSFER_INITIATE", "TRANSFER_APPROVE")

						// ---- batch payments ----
						.requestMatchers(HttpMethod.GET, "/back-office/batch-payments/**", "/api/back-office/batch/**")
							.hasAnyAuthority("ROLE_ADMIN", "BATCH_VIEW")
						.requestMatchers(HttpMethod.POST, "/api/back-office/batch", "/api/back-office/batch/cancel")
							.hasAnyAuthority("ROLE_ADMIN", "BATCH_INITIATE")
						.requestMatchers(HttpMethod.POST, "/api/back-office/batch/initiate/approval",
								"/api/back-office/batch/approve", "/api/back-office/batch/reject")
							.hasAnyAuthority("ROLE_ADMIN", "BATCH_APPROVE")
						.requestMatchers(HttpMethod.POST, "/api/back-office/batch/resendToken",
								"/api/back-office/batch/resendToken/alternateChannel")
							.hasAnyAuthority("ROLE_ADMIN", "BATCH_INITIATE", "BATCH_APPROVE")

						// ---- the bank's own ZIMRA tax (register the bank's accounts, pay the bank's tax),
						// at the addresses the client side uses: /back-office/zimra/registration and
						// /back-office/zimra/domestic, API under /api/back-office/zimra/**.
						// ⚠️ These rules MUST stay ABOVE the front-counter rule below. The two pages share
						// its prefix, and "/back-office/zimra/**" answers to ZIMRA_VIEW, which tellers hold:
						// beneath it, a teller opens the bank's tax pages. Exact paths only, so the
						// front-counter pages (tin-verification, customs) still fall through to ZIMRA_VIEW.
						// The API tree is this feature's alone (the front counter's API is
						// /api/back-office/utility/**), so it is closed whole: POSTs per verb, GETs to either
						// half of the pair, and anything else to an administrator only. The services re-check
						// the capture and the cancel, and the approval engine every decision; these rules are
						// the first gate, not the only one. ----
						.requestMatchers(HttpMethod.POST, "/api/back-office/zimra/registration/**")
							.hasAnyAuthority("ROLE_ADMIN", "ZIMRA_TAX_PAY_INITIATE")
						.requestMatchers(HttpMethod.POST, "/api/back-office/zimra/payments/initiate",
								"/api/back-office/zimra/payments/cancel")
							.hasAnyAuthority("ROLE_ADMIN", "ZIMRA_TAX_PAY_INITIATE")
						.requestMatchers(HttpMethod.POST, "/api/back-office/zimra/payments/initiate/approval",
								"/api/back-office/zimra/payments/approve", "/api/back-office/zimra/payments/reject",
								"/api/back-office/zimra/payments/resend-token",
								"/api/back-office/zimra/payments/resendToken/alternateChannel")
							.hasAnyAuthority("ROLE_ADMIN", "ZIMRA_TAX_PAY_APPROVE")
						.requestMatchers(HttpMethod.GET, "/back-office/zimra/registration", "/back-office/zimra/domestic")
							.hasAnyAuthority("ROLE_ADMIN", "ZIMRA_TAX_PAY_INITIATE")
						.requestMatchers(HttpMethod.GET, "/api/back-office/zimra/**")
							.hasAnyAuthority("ROLE_ADMIN", "ZIMRA_TAX_PAY_INITIATE", "ZIMRA_TAX_PAY_APPROVE")
						// Anything else under the API tree (a verb nobody defined) is shut, rather than
						// falling to the backstop where any back-office view holder would reach it.
						.requestMatchers("/api/back-office/zimra/**")
							.hasAuthority("ROLE_ADMIN")

						// ---- ZIMRA front counter (utility inquiry serves the ZIMRA lookups) ----
						.requestMatchers(HttpMethod.GET, "/back-office/zimra/**")
							.hasAnyAuthority("ROLE_ADMIN", "ZIMRA_VIEW")
						.requestMatchers("/api/back-office/utility/standing-orders/run-now")
							.hasAnyAuthority("ROLE_ADMIN", "SYSTEM_SETTINGS_MANAGE")
						// The endpoint itself is additionally config-gated (qaInvoiceDisbursementRunNowEnabled,
						// default OFF) so production 404s it even for an admin.
						.requestMatchers("/api/back-office/utility/invoice-disbursement/run-now")
							.hasAnyAuthority("ROLE_ADMIN", "SYSTEM_SETTINGS_MANAGE")
						.requestMatchers("/api/back-office/utility/**")
							.hasAnyAuthority("ROLE_ADMIN", "ZIMRA_PROCESS")

						// ---- corporates: per-tab pages (specific tabs before the bare corporate landing) ----
						.requestMatchers(HttpMethod.GET, "/back-office/clients/corporates/*/transactions")
							.hasAnyAuthority("ROLE_ADMIN", "CORPORATE_TRANSACTIONS_VIEW")
						.requestMatchers(HttpMethod.GET, "/back-office/clients/corporates/*/authorizations")
							.hasAnyAuthority("ROLE_ADMIN", "CORPORATE_AUTHORIZATIONS_VIEW")
						.requestMatchers(HttpMethod.GET, "/back-office/clients/corporates/*/approval-tiers")
							.hasAnyAuthority("ROLE_ADMIN", "APPROVAL_TIERS_VIEW")
						.requestMatchers(HttpMethod.GET, "/back-office/clients/corporates/*/users/**")
							.hasAnyAuthority("ROLE_ADMIN", "CORPORATE_USERS_VIEW")
						.requestMatchers(HttpMethod.GET, "/back-office/clients/corporates/*/beneficiaries/**")
							.hasAnyAuthority("ROLE_ADMIN", "CORPORATE_BENEFICIARIES_VIEW")
						.requestMatchers(HttpMethod.GET, "/back-office/clients/corporates/*/standing-orders/**")
							.hasAnyAuthority("ROLE_ADMIN", "CORPORATE_STANDING_ORDERS_VIEW")
						.requestMatchers(HttpMethod.GET, "/back-office/clients/corporates/*/details")
							.hasAnyAuthority("ROLE_ADMIN", "CORPORATE_DETAILS_VIEW")
						.requestMatchers(HttpMethod.GET, "/back-office/clients/corporates/*/invoice-discounting")
							.hasAnyAuthority("ROLE_ADMIN", "INVOICE_DISCOUNTING_VIEW")
						// the bare corporate landing renders the accounts tab
						.requestMatchers(HttpMethod.GET, "/back-office/clients/corporates/*/accounts",
								"/back-office/clients/corporates/*")
							.hasAnyAuthority("ROLE_ADMIN", "CORPORATE_ACCOUNTS_VIEW")
						// ---- individuals (retail): pages. MUST precede the /back-office/clients/** catch-all
						// below, which would otherwise hand the whole individuals area to CORPORATES_VIEW ----
						.requestMatchers(HttpMethod.GET, "/back-office/clients/individuals",
								"/back-office/clients/individuals/**")
							.hasAnyAuthority("ROLE_ADMIN", "INDIVIDUALS_VIEW")

						.requestMatchers(HttpMethod.GET, "/back-office/clients/**")
							.hasAnyAuthority("ROLE_ADMIN", "CORPORATES_VIEW")

						// ---- client mutations that now CAPTURE a change instead of applying one. Each needs
						// the capture authority rather than the screen's old manage permission, because
						// capturing and deciding must be separately grantable — if one permission satisfied
						// both, four eyes would collapse back into two for anyone holding it. These rules
						// sit ABOVE the per-screen rules below, which still gate everything else on those
						// screens (reads, and the password reset that is deliberately not captured).
						//
						// The old manage permissions no longer reach these paths, so the people who hold
						// them need the capture authority granted before this deploys, or the screens they
						// use every day answer Access denied. See
						// docs/db/client-dual-control-role-grants.sql. ----
						.requestMatchers(HttpMethod.PUT, "/api/back-office/client/*/approval-tiers")
							.hasAnyAuthority("ROLE_ADMIN", "ONBOARDING_INITIATE")
						.requestMatchers(HttpMethod.POST, "/api/back-office/client/*/user/*/profile-access")
							.hasAnyAuthority("ROLE_ADMIN", "CLIENT_MAINTAIN_INITIATE")
						.requestMatchers(HttpMethod.PUT, "/api/back-office/client/*/user/*/profile-access/*/permissions",
								"/api/back-office/client/*/user/*/profile-access/*/status")
							.hasAnyAuthority("ROLE_ADMIN", "CLIENT_MAINTAIN_INITIATE")
						.requestMatchers(HttpMethod.DELETE, "/api/back-office/client/*/user/*/profile-access/*")
							.hasAnyAuthority("ROLE_ADMIN", "CLIENT_MAINTAIN_INITIATE")
						.requestMatchers(HttpMethod.PUT, "/api/back-office/client/*/user/status",
								"/api/back-office/client/*/user/*/details",
								"/api/back-office/client/*/user/*/permissions")
							.hasAnyAuthority("ROLE_ADMIN", "CLIENT_MAINTAIN_INITIATE")
						.requestMatchers(HttpMethod.DELETE, "/api/back-office/client/*/user/*/delete")
							.hasAnyAuthority("ROLE_ADMIN", "CLIENT_MAINTAIN_INITIATE")
						.requestMatchers(HttpMethod.PUT, "/api/back-office/client/*/details",
								"/api/back-office/client/status")
							.hasAnyAuthority("ROLE_ADMIN", "CLIENT_MAINTAIN_INITIATE")
						.requestMatchers(HttpMethod.POST, "/api/back-office/client/*/convert-to-individual")
							.hasAnyAuthority("ROLE_ADMIN", "CLIENT_MAINTAIN_INITIATE")
						.requestMatchers(HttpMethod.DELETE, "/api/back-office/accounts/client/*/account/*")
							.hasAnyAuthority("ROLE_ADMIN", "CLIENT_MAINTAIN_INITIATE")
						// Creating an individual issues that person login credentials in the same call, so
						// it is a capture like any other onboarding step, not an individual-admin action.
						.requestMatchers(HttpMethod.POST, "/api/back-office/individual")
							.hasAnyAuthority("ROLE_ADMIN", "ONBOARDING_INITIATE")
						.requestMatchers(HttpMethod.PUT, "/api/back-office/individual/*/details",
								"/api/back-office/individual/*/status",
								"/api/back-office/individual/*/user/status")
							.hasAnyAuthority("ROLE_ADMIN", "CLIENT_MAINTAIN_INITIATE")
						.requestMatchers(HttpMethod.DELETE, "/api/back-office/individual/*")
							.hasAnyAuthority("ROLE_ADMIN", "CLIENT_MAINTAIN_INITIATE")

						// ---- corporates: APIs (per-resource before the generic client API catch-alls) ----
						.requestMatchers(HttpMethod.GET, "/api/back-office/client/*/approval-tiers/**")
							.hasAnyAuthority("ROLE_ADMIN", "APPROVAL_TIERS_VIEW")
						.requestMatchers("/api/back-office/client/*/approval-tiers/**")
							.hasAnyAuthority("ROLE_ADMIN", "APPROVAL_TIERS_MANAGE")
						// Profile access (multi-profile) sits UNDER /user/**, so it must be matched BEFORE the
						// generic user rules below — first match wins, and granting a user access to a second
						// profile is a bigger deal than editing their own details.
						.requestMatchers(HttpMethod.GET, "/api/back-office/client/*/user/*/profile-access",
								"/api/back-office/client/*/user/*/profile-access/**")
							.hasAnyAuthority("ROLE_ADMIN", "PROFILE_ACCESS_VIEW")
						.requestMatchers("/api/back-office/client/*/user/*/profile-access",
								"/api/back-office/client/*/user/*/profile-access/**")
							.hasAnyAuthority("ROLE_ADMIN", "PROFILE_ACCESS_MANAGE")
						.requestMatchers(HttpMethod.GET, "/api/back-office/client/*/user/**")
							.hasAnyAuthority("ROLE_ADMIN", "CORPORATE_USERS_VIEW")
						.requestMatchers("/api/back-office/client/*/user/**")
							.hasAnyAuthority("ROLE_ADMIN", "CORPORATE_USERS_MANAGE")
						.requestMatchers(HttpMethod.GET, "/api/back-office/client/*/beneficiary/**")
							.hasAnyAuthority("ROLE_ADMIN", "CORPORATE_BENEFICIARIES_VIEW")
						.requestMatchers(HttpMethod.GET, "/api/back-office/client/*/standing-order/**")
							.hasAnyAuthority("ROLE_ADMIN", "CORPORATE_STANDING_ORDERS_VIEW")
						// An anchor's approved supplier list. Reading it is part of the tab (same authority as
						// the tab's own GET); adding to or removing from it decides who may draw against the
						// debtor, so it is a LIMITS decision like the facility size below.
						.requestMatchers(HttpMethod.GET, "/api/back-office/client/*/invoice-discounting/suppliers/**")
							.hasAnyAuthority("ROLE_ADMIN", "INVOICE_DISCOUNTING_VIEW")
						.requestMatchers("/api/back-office/client/*/invoice-discounting/suppliers/**")
							.hasAnyAuthority("ROLE_ADMIN", "INVOICE_DISCOUNTING_LIMITS_MANAGE")
						// Corporate invoice discounting config update (limit, expiry, bank client id). PUT-only
						// controller, so this matcher gates the write and nothing else — the tab's own GET is
						// matched above on INVOICE_DISCOUNTING_VIEW and is unaffected. LIMITS rather than
						// PROCESS is the whole credit-team separation: sizing a facility and reviewing the
						// invoices drawn against it are different people.
						.requestMatchers("/api/back-office/client/*/invoice-discounting")
							.hasAnyAuthority("ROLE_ADMIN", "INVOICE_DISCOUNTING_LIMITS_MANAGE")
						// ---- individuals (retail): APIs. The list reuses the type-parameterised client API, so
						// its INDIVIDUAL path must precede the CORPORATES_VIEW catch-all below. Onboarding and
						// individual administration live on their own /back-office/individual endpoints — the
						// shared client APIs are gated on the CORPORATE_* permissions, and reusing them would
						// either hand individual staff the corporate permissions or let them edit corporates ----
						.requestMatchers(HttpMethod.GET, "/api/back-office/client/INDIVIDUAL/**")
							.hasAnyAuthority("ROLE_ADMIN", "INDIVIDUALS_VIEW")
						.requestMatchers(HttpMethod.GET, "/api/back-office/individual/**")
							.hasAnyAuthority("ROLE_ADMIN", "INDIVIDUALS_VIEW")
						.requestMatchers("/api/back-office/individual/**")
							.hasAnyAuthority("ROLE_ADMIN", "INDIVIDUALS_MANAGE")

						.requestMatchers(HttpMethod.GET, "/api/back-office/client/**")
							.hasAnyAuthority("ROLE_ADMIN", "CORPORATES_VIEW")
						// remaining client API mutations: corporate details + status updates
						.requestMatchers("/api/back-office/client/**")
							.hasAnyAuthority("ROLE_ADMIN", "CORPORATE_DETAILS_MANAGE")
						// account inquiry also serves the transfer capture form, and the bank's own tax
						// registration (finance look an account up before nominating it)
						.requestMatchers(HttpMethod.GET, "/api/back-office/accounts/*/details")
							.hasAnyAuthority("ROLE_ADMIN", "TRANSFER_INITIATE", "CORPORATE_ACCOUNTS_VIEW",
									"ZIMRA_TAX_PAY_INITIATE")
						.requestMatchers(HttpMethod.GET, "/api/back-office/accounts/**")
							.hasAnyAuthority("ROLE_ADMIN", "CORPORATE_ACCOUNTS_VIEW")
						.requestMatchers("/api/back-office/accounts/**")
							.hasAnyAuthority("ROLE_ADMIN", "CORPORATE_ACCOUNTS_MANAGE")

						// ---- backstop: any back office page/API not matched above needs at least one
						// back office view authority (every role grants one); blocks client users ----
						.requestMatchers("/back-office/**", "/api/back-office/**")
							.hasAnyAuthority(backOfficeViewAuthorities())
						// ---- admin backstop: an unmatched /admin path requires an admin-section
						// authority, NOT the whole back office population. Keeps a future unmatched
						// admin endpoint from being reachable by any back office _VIEW holder (e.g. a
						// teller). All current admin paths are matched explicitly above. ----
						.requestMatchers("/admin/**", "/api/admin/**")
							.hasAnyAuthority(adminViewAuthorities())

						// Every client page tree belongs here. A tree left out does not become public, but it
						// does fall through to anyRequest().authenticated() — reachable by ANY signed-in user,
						// back office included. /exchange-rates is deliberately NOT in this list: it is shared
						// with the back office sidebar and serves a public view to an anonymous caller.
						// A staff-only deployment (the admin portal) refuses all of them, to anyone: no customer
						// can sign in there (StaffOnlyGate), and these are refused as well, not merely unreachable.
						.requestMatchers("/accounts/**","/batch-payments/**","/service-request-batches/**","/service-requests/**","/standing-orders/**", "/transactions/**","/transfer/**","/beneficiaries/**","/payment/**","/invoice-discounting/**","/invoice-confirmations/**","/profiles/**","/api/client/**")
							.access(serviceConfig.isStaffOnly() ? NOBODY : AuthorityAuthorizationManager.hasRole("CLIENT"))
						.anyRequest()
							.authenticated())
				.csrf(csrfPolicy())
				.formLogin( config -> config
								.loginPage("/auth/login")
								.loginProcessingUrl("/auth/login")
								.successHandler(authenticationSuccessHandler)
								.permitAll())
				.logout(config -> config
						.logoutUrl("/auth/logout")
						// Records LOGOUT while the principal is still in hand — Spring's own handler clears
						// the context, and the session-destroyed event cannot tell a sign-out from a timeout.
						.addLogoutHandler(auditLogoutHandler)
						.clearAuthentication(true)
						.invalidateHttpSession(true)
						.logoutSuccessUrl("/auth/login?logout=success")
						.deleteCookies("JSESSIONID", "remember-me"))
				// Save the page the user was on BEFORE bouncing them to login, so they can be returned to it.
				// Spring's HttpSessionRequestCache keeps the saved request IN the session, so a plain
				// invalidSessionUrl/expiredUrl redirect would destroy it along with the session.
				.requestCache(config -> config.requestCache(requestCache))
				.sessionManagement( config -> config
						.invalidSessionStrategy(saveTargetThenRedirect(LOGIN_INVALID_URL))
						.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED)
						.sessionFixation().newSession() // SECURITY: Use newSession() to prevent session attribute poisoning
						.maximumSessions(serviceConfig.getUserMaxConcurrentSessions())
						.sessionRegistry(sessionRegistry())
						// The ONLY place a concurrent-login eviction is knowable. The session-destroyed
						// listener sees a dead session and cannot tell why it died; here we still hold the
						// victim — who they were, and which session was taken from them — so this is where
						// it gets recorded, before the redirect.
						.expiredSessionStrategy(event -> {
							recordConcurrentSessionTermination(event);
							saveTargetThenRedirect(LOGIN_EXPIRED_URL)
									.onInvalidSessionDetected(event.getRequest(), event.getResponse());
						}))
					.exceptionHandling(config -> config
						.accessDeniedHandler(accessDeniedHandler())
						.authenticationEntryPoint(new AjaxAwareAuthenticationEntryPoint("/auth/login?error=unauth"))
					)
				.headers(headers -> headers
						.frameOptions(HeadersConfigurer.FrameOptionsConfig::sameOrigin)
				);
		return http.build();
	}

	/**
	 * CSRF protection on every endpoint except the password-reset submit.
	 * <p>
	 * That POST is anonymous and carries its own secret — the one-time reset token from the email —
	 * so a forged request gains an attacker nothing, and there is no signed-in session to ride. The
	 * session-held CSRF token, meanwhile, made it fail for real users: opening the reset link logs out
	 * and mints a fresh session, so a page left open past the session timeout, opened in a second tab,
	 * or a sign-in in the same browser left the page holding a dead token, and the submit answered
	 * a bare "Access denied" with the reset token still unused. Exact path, POST only — a wider
	 * pattern would quietly take protection off whatever is added under /api/auth later.
	 */
	static Customizer<CsrfConfigurer<HttpSecurity>> csrfPolicy() {

		return csrf -> csrf.ignoringRequestMatchers(
				AntPathRequestMatcher.antMatcher(HttpMethod.POST, "/api/auth/change-password"));
	}

	/**
	 * Stashes the requested page in the request cache, then sends the user to login. Used for both a dead
	 * session and one expired by a concurrent login, so that after signing in they resume where they were.
	 * <p>
	 * The {@code getSession(true)} is NOT optional. Spring's default SimpleRedirectInvalidSessionStrategy
	 * mints a fresh session before redirecting; a custom strategy that omits it lets the browser carry the
	 * dead session id into the redirect, so the login page is itself judged to have an invalid session and
	 * redirects again — ERR_TOO_MANY_REDIRECTS. saveRequest cannot create the session for us either: the
	 * cache matcher deliberately excludes /auth/**, so on the login page it saves nothing.
	 * <p>
	 * An AJAX caller gets 401 JSON carrying the same URL instead of the 302: an XHR follows a redirect
	 * silently, so its success callback would receive the login page's HTML and the reason-specific
	 * banner (timeout vs concurrent-login eviction) would never be seen. The fresh session matters on
	 * this path too — the frontend navigates to the login URL, and without it that navigation carries
	 * the dead session id and gets re-bounced to the generic {@code ?expired=invalid}.
	 */
	private InvalidSessionStrategy saveTargetThenRedirect(String loginUrl) {

		return (request, response) -> {
			requestCache.saveRequest(request, response);
			request.getSession(true);
			if (AjaxAwareAuthenticationEntryPoint.isAjaxRequest(request)) {
				AjaxAwareAuthenticationEntryPoint.writeUnauthorizedJson(response, loginUrl);
				return;
			}
			REDIRECT.sendRedirect(request, response, loginUrl);
		};
	}

	/**
	 * Somebody's session was taken from them because they (or someone using their credentials) signed in
	 * elsewhere. Recorded as its own action, not as a plain session end: "you were signed out because
	 * your account was used on another device" is a security signal — the same account in two places —
	 * while an ordinary timeout is not, and a trail that renders them identically hides exactly the one
	 * an investigator is looking for.
	 *
	 * The victim is still in hand here, which is the whole reason this lives at the eviction point: by
	 * the time the session-destroyed event fires, all that is left is a dead session id.
	 */
	private void recordConcurrentSessionTermination(SessionInformationExpiredEvent event) {

		var information = event.getSessionInformation();

		var auditEvent = AuditEvent.builder()
				.action(AuditAction.CONCURRENT_SESSION_TERMINATED)
				.result(AuditResult.SUCCESS)
				.sessionId(information.getSessionId())
				.build();

		if (information.getPrincipal() instanceof AuthenticatedUser user) {
			auditEvent.setUserId(user.getId());
			auditEvent.setUsername(user.getUsername());
			auditEvent.setUserFullName(user.getFullName());
			auditEvent.setParticipantId(user.getParticipantId());
			auditEvent.setParticipantName(user.getParticipantName());
		}

		auditEventPublisher.publish(auditEvent);
	}

	/**
	 * Backstop authority list: ROLE_ADMIN plus every back office _VIEW permission.
	 * Built from the enum so new domains are covered without touching this class.
	 * Any back office role grants at least one view, so this admits exactly the
	 * back office population while excluding client users.
	 */
	private static String[] backOfficeViewAuthorities() {

		var authorities = SystemPermission.backOfficePermissions().stream()
				.map(Enum::name)
				.filter(name -> name.endsWith("_VIEW"))
				.collect(Collectors.toCollection(ArrayList::new));
		authorities.add("ROLE_ADMIN");
		return authorities.toArray(String[]::new);
	}

	// Administration-section domains (the /admin pages: back office users, roles, departments,
	// system settings). Mirrors the SystemPermission domain labels for that section.
	private static final Set<String> ADMIN_DOMAINS =
			Set.of("Back office users", "Roles", "Departments", "System settings");

	private static String[] adminViewAuthorities() {

		var authorities = SystemPermission.backOfficePermissions().stream()
				.filter(permission -> ADMIN_DOMAINS.contains(permission.getDomain()))
				.map(Enum::name)
				.filter(name -> name.endsWith("_VIEW"))
				.collect(Collectors.toCollection(ArrayList::new));
		authorities.add("ROLE_ADMIN");
		return authorities.toArray(String[]::new);
	}

	/**
	 * Spring announces a failed sign-in only for the exception classes it knows, and says nothing at all about any
	 * other — so StaffOnlyRefusal, being our own, would leave no LOGIN_FAILED record (seen live, 2026-12-01). It is
	 * announced as the wrong password it looks like; AuthenticationEventListener tells the two apart. Replaces the
	 * publisher Spring Boot would otherwise make, which is the same one without this line.
	 */
	@Bean
	public AuthenticationEventPublisher authenticationEventPublisher(ApplicationEventPublisher events) {

		var publisher = new DefaultAuthenticationEventPublisher(events);
		publisher.setAdditionalExceptionMappings(
				Map.of(StaffOnlyRefusal.class, AuthenticationFailureBadCredentialsEvent.class));
		return publisher;
	}

	/** Refuses everyone. The customer pages of a staff-only deployment. */
	private static final AuthorizationManager<RequestAuthorizationContext> NOBODY =
			(authentication, context) -> new AuthorizationDecision(false);

	@Bean
	public AuthenticationProvider daoAuthenticationProvider(StaffOnlyGate staffOnlyGate) {

		// The password first, then the staff-only gate: a wrong password is refused and counted as it always was,
		// and only someone who gave the right one is ever asked whether they may sign in HERE.
		DaoAuthenticationProvider provider = new DaoAuthenticationProvider() {
			@Override
			protected void additionalAuthenticationChecks(UserDetails userDetails,
			                                              UsernamePasswordAuthenticationToken authentication) {
				super.additionalAuthenticationChecks(userDetails, authentication);
				staffOnlyGate.check(userDetails);
			}
		};
		provider.setPasswordEncoder(bCryptPasswordEncoder());
		provider.setUserDetailsService(userDetailsService);
		return provider;
	}

	@Bean
	public BCryptPasswordEncoder bCryptPasswordEncoder() {
		// SECURITY: Strength 12 provides ~4x more resistance to brute-force than default (10)
		// Backward compatible - existing passwords hashed with lower strength still verify correctly
		return new BCryptPasswordEncoder(12);
	}
	@Bean
	public AccessDeniedHandler accessDeniedHandler(){
		return new AccessDeniedHandlerImpl(auditEventPublisher);
	}

	@Bean
	public SessionRegistry sessionRegistry() {
		return new SessionRegistryImpl();
	}

	@Bean
	public static ServletListenerRegistrationBean httpSessionEventPublisher() {
		return new ServletListenerRegistrationBean(new HttpSessionEventPublisher());
	}
}
