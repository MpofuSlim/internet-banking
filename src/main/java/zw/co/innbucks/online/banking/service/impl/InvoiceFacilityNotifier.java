package zw.co.innbucks.online.banking.service.impl;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.domain.enums.RecipientList;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.model.DebtorSupplier;
import zw.co.innbucks.online.banking.domain.model.InvoiceDiscountingFacility;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.repository.DebtorSupplierRepository;
import zw.co.innbucks.online.banking.repository.ParticipantRepository;
import zw.co.innbucks.online.banking.repository.UserRepository;
import zw.co.innbucks.online.banking.service.ClientFeatureService;
import zw.co.innbucks.online.banking.service.NotificationService;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static zw.co.innbucks.online.banking.util.ServiceUtils.escapeEmailHtml;

/**
 * Tells both sides when credit changes an invoice discounting set-up: a corporate enabled or disabled as
 * a supplier or an anchor, a limit / expiry / rate applied, a supplier added to or removed from an
 * anchor's approved list.
 *
 * <p>The set-up screen is a single-person edit (LIMITS_MANAGE, no maker-checker), so the client's own
 * approvers reading back what was captured is the check that catches a mis-keyed limit. The bank's copy
 * goes to its own recipient list ({@link RecipientList#INVOICE_FACILITY_NOTIFICATION}), kept apart from
 * the review mailbox so set-up traffic does not bury invoices waiting for a decision.
 *
 * <p>Repositories, not services, on purpose: {@code ParticipantServiceImpl} calls this, and UserService /
 * DebtorSupplierService both depend on ParticipantService — going through either closes a constructor
 * cycle.
 *
 * <p>EVERYTHING — the recipient reads as much as the send — runs after the caller's transaction commits.
 * Two reasons: a save can still roll back after this is called (the audit write, the commit itself), and
 * an email announcing a limit the bank never kept is worse than no email; and the limit sync to core
 * banking has already happened by then, so a failed read INSIDE the transaction would mark it
 * rollback-only and undo our row while the bank kept its limit.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class InvoiceFacilityNotifier {

	private final UserRepository           userRepository;
	private final ParticipantRepository    participantRepository;
	private final DebtorSupplierRepository debtorSupplierRepository;
	private final ClientFeatureService     clientFeatureService;
	private final SystemSettingService     systemSettingService;
	private final NotificationService      notificationService;
	private final ServiceConfig            serviceConfig;

	/**
	 * The client-visible terms of a facility, captured before and after a save. Bank identifiers (client
	 * id, facility account, limit ids) are deliberately absent: they are core-banking plumbing, and a
	 * change to them alone tells the client nothing they can act on.
	 */
	public record FacilityTerms(boolean supplierEnabled, boolean debtorEnabled, BigDecimal supplierLimit,
	                            LocalDate supplierLimitExpiry, BigDecimal discountRate, BigDecimal feeRate,
	                            BigDecimal debtorLimit) {

		public static FacilityTerms of(InvoiceDiscountingFacility facility) {
			return new FacilityTerms(facility.isSupplierEnabled(), facility.isDebtorEnabled(),
					facility.getSupplierLimit(), facility.getSupplierLimitExpiry(), facility.getDiscountRate(),
					facility.getFeeRate(), facility.getDebtorLimit());
		}

		boolean supplierSideChanged(FacilityTerms other) {
			return supplierEnabled != other.supplierEnabled
					|| !sameAmount(supplierLimit, other.supplierLimit)
					|| !Objects.equals(supplierLimitExpiry, other.supplierLimitExpiry)
					|| !sameAmount(discountRate, other.discountRate)
					|| !sameAmount(feeRate, other.feeRate);
		}

		boolean debtorSideChanged(FacilityTerms other) {
			return debtorEnabled != other.debtorEnabled || !sameAmount(debtorLimit, other.debtorLimit);
		}
	}

	// ─── Facility set-up ─────────────────────────────────────────────────

	/**
	 * One email per save, stating the terms now in force for each side that changed. A side that is off
	 * and stays off says nothing — editing a dormant limit announces a product the client cannot use.
	 */
	public void facilityChanged(Participant participant, FacilityTerms before, FacilityTerms after) {
		afterCommit(() -> announceFacility(participant, before, after));
	}

	private void announceFacility(Participant participant, FacilityTerms before, FacilityTerms after) {

		boolean supplierSection = before.supplierSideChanged(after) && (before.supplierEnabled || after.supplierEnabled);
		boolean debtorSection = before.debtorSideChanged(after) && (before.debtorEnabled || after.debtorEnabled);
		if (!supplierSection && !debtorSection) {
			return;
		}

		boolean anyOn = (!before.supplierEnabled && after.supplierEnabled) || (!before.debtorEnabled && after.debtorEnabled);
		boolean anyOff = (before.supplierEnabled && !after.supplierEnabled) || (before.debtorEnabled && !after.debtorEnabled);
		var headline = anyOn && !anyOff ? "Enabled" : anyOff && !anyOn ? "Disabled" : "Facility Updated";
		var subject = String.format("Invoice Discounting %s | %s", headline, participant.getName());

		var company = escapeEmailHtml(participant.getName());
		var body = new StringBuilder(open())
				.append(String.format("The bank has updated the invoice discounting set-up for %s. What is now " +
						"in force is shown below:", company));

		if (supplierSection) {
			body.append(supplierSection(participant, before, after));
		}
		if (debtorSection) {
			body.append(debtorSection(participant, before, after));
		}

		var clientBody = body + clientClose();
		var bankBody = body + changedBy() + close();

		// The anchor's confirmers act on this product without necessarily approving payments, so they
		// hear about the anchor side too.
		var clientRecipients = debtorSection
				? approversAndConfirmers(participant.getId())
				: approvers(participant.getId());

		sendClient(participant, clientRecipients, subject, clientBody);
		sendBank(subject, bankBody);
	}

	private String supplierSection(Participant participant, FacilityTerms before, FacilityTerms after) {

		var company = escapeEmailHtml(participant.getName());
		var section = new StringBuilder("<h3>As a supplier</h3>");

		if (!after.supplierEnabled) {
			return section.append(String.format("<p>%s can no longer submit new invoices for discounting. " +
					"Please contact your relationship manager about any invoice already in progress.</p>",
					company)).toString();
		}

		if (!before.supplierEnabled) {
			var anchors = anchorNames(participant.getId());
			section.append(anchors.isEmpty()
					? String.format("<p>%s can now submit invoices for discounting.</p>", company)
					: String.format("<p>%s can now submit invoices for discounting against: %s.</p>", company,
							escapeEmailHtml(String.join(", ", anchors))));
		}

		return section
				.append(line("Facility Limit", amount(after.supplierLimit), amount(before.supplierLimit), before.supplierEnabled))
				.append(line("Facility Expiry", WebUtil.formatEmailDate(after.supplierLimitExpiry),
						WebUtil.formatEmailDate(before.supplierLimitExpiry), before.supplierEnabled))
				.append(line("Discount Rate", rate(after.discountRate, " per annum"),
						rate(before.discountRate, " per annum"), before.supplierEnabled))
				.append(line("Processing Fee", rate(after.feeRate, ""), rate(before.feeRate, ""), before.supplierEnabled))
				.append("<p>The discount and fee are deducted when an invoice is paid out; each invoice shows " +
						"its own estimate before you submit it.</p>")
				.toString();
	}

	private String debtorSection(Participant participant, FacilityTerms before, FacilityTerms after) {

		var company = escapeEmailHtml(participant.getName());
		var section = new StringBuilder("<h3>As an anchor (debtor)</h3>");

		if (!after.debtorEnabled) {
			return section.append(String.format("<p>Suppliers can no longer submit new invoices against %s.</p>",
					company)).toString();
		}

		if (!before.debtorEnabled) {
			section.append(String.format("<p>Approved suppliers can now submit invoices against %s. Your users " +
					"who approve transactions or hold the Confirm Invoice permission will be asked to confirm " +
					"each one under Supplier Invoices.</p>", company));
		}

		return section
				.append(line("Anchor Limit", amount(after.debtorLimit), amount(before.debtorLimit), before.debtorEnabled))
				.append("<p>The anchor limit is the most that invoices against your company may total at any one time.</p>")
				.toString();
	}

	// ─── Approved-supplier list ──────────────────────────────────────────

	/** A supplier was added to an anchor's approved list: the anchor, the supplier and the bank are told. */
	public void supplierLinked(DebtorSupplier entry, Participant anchor, Participant supplier,
	                           boolean supplierFacilityReady) {
		afterCommit(() -> announceLink(entry, anchor, supplier, supplierFacilityReady));
	}

	private void announceLink(DebtorSupplier entry, Participant anchor, Participant supplier,
	                          boolean supplierFacilityReady) {

		var anchorName = escapeEmailHtml(anchor.getName());
		var supplierName = escapeEmailHtml(supplier.getName());

		// The anchor sees only what it suggested itself. The supplier's actual pricing is the supplier's
		// arrangement with the bank, which the anchor never sees anywhere else either.
		var suggested = new StringBuilder();
		if (entry.getSuggestedDiscountRate() != null) {
			suggested.append(String.format("<h4>Suggested Discount Rate: %s</h4>",
					rate(entry.getSuggestedDiscountRate(), " per annum")));
		}
		if (entry.getSuggestedFeeRate() != null) {
			suggested.append(String.format("<h4>Suggested Processing Fee: %s</h4>", rate(entry.getSuggestedFeeRate(), "")));
		}

		var anchorBody = open() + String.format("%s has been added to the approved supplier list of %s for invoice " +
				"discounting. %s, and your confirmers will be asked to confirm each one under Supplier Invoices.",
				supplierName, anchorName, supplierFacilityReady
						? String.format("They can now submit invoices against %s", anchorName)
						: String.format("Once the bank has set up their facility, they can submit invoices against %s",
								anchorName))
				+ suggested + clientClose();
		sendClient(anchor, approversAndConfirmers(anchor.getId()),
				String.format("Supplier Added to Your Approved List | %s", supplier.getName()), anchorBody);

		var supplierBody = open() + String.format("%s has named %s as an approved supplier for invoice discounting. ",
				anchorName, supplierName)
				+ (supplierFacilityReady
						? String.format("You can now submit invoices against %s under Invoice Discounting.", anchorName)
						: String.format("You can submit invoices against %s once the bank has set up your invoice " +
								"discounting facility.", anchorName))
				+ clientClose();
		sendClient(supplier, approvers(supplier.getId()),
				String.format("Approved as a Supplier of %s", anchor.getName()), supplierBody);

		var bankBody = open() + "A supplier has been added to an anchor's approved supplier list:"
				+ String.format("<h4>Anchor: %s</h4>", anchorName)
				+ String.format("<h4>Supplier: %s</h4>", supplierName)
				+ suggested
				+ String.format("<h4>Supplier Facility: %s</h4>", supplierFacilityReady ? "Set up" : "Not set up yet")
				+ changedBy() + close();
		sendBank(String.format("Supplier Linked to Anchor | %s - %s", supplier.getName(), anchor.getName()), bankBody);
	}

	/** A supplier was removed from an anchor's approved list. In-flight invoices carry on; new ones stop. */
	public void supplierUnlinked(Participant anchor, Participant supplier) {
		afterCommit(() -> announceUnlink(anchor, supplier));
	}

	private void announceUnlink(Participant anchor, Participant supplier) {

		var anchorName = escapeEmailHtml(anchor.getName());
		var supplierName = escapeEmailHtml(supplier.getName());
		var inFlight = "Invoices already submitted continue through confirmation and the bank's review as normal.";

		sendClient(anchor, approversAndConfirmers(anchor.getId()),
				String.format("Supplier Removed From Your Approved List | %s", supplier.getName()),
				open() + String.format("%s has been removed from the approved supplier list of %s for invoice discounting " +
						"and can no longer submit new invoices against %s. %s", supplierName, anchorName, anchorName,
						inFlight) + clientClose());

		sendClient(supplier, approvers(supplier.getId()),
				String.format("Removed as a Supplier of %s", anchor.getName()),
				open() + String.format("%s has removed %s from its approved supplier list for invoice discounting. " +
						"You can no longer submit new invoices against %s. %s", anchorName, supplierName, anchorName,
						inFlight) + clientClose());

		sendBank(String.format("Supplier Unlinked From Anchor | %s - %s", supplier.getName(), anchor.getName()),
				open() + "A supplier has been removed from an anchor's approved supplier list:"
						+ String.format("<h4>Anchor: %s</h4>", anchorName)
						+ String.format("<h4>Supplier: %s</h4>", supplierName)
						+ changedBy() + close());
	}

	// ─── Recipients and sending ──────────────────────────────────────────

	private List<String> approvers(String participantId) {
		return emails(participantId, List.of(SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION));
	}

	/** The same set the approval engine lets confirm an invoice ({@code isClientApprover}). */
	private List<String> approversAndConfirmers(String participantId) {
		return emails(participantId, List.of(SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION,
				SystemPermission.ROLE_CLIENT_CONFIRM_INVOICE));
	}

	private List<String> emails(String participantId, List<SystemPermission> permissions) {

		Set<String> emails = new LinkedHashSet<>();
		for (var permission : permissions) {
			userRepository.findUsersByParticipantIdAndPermission(participantId, permission).stream()
					.map(User::getEmail)
					.filter(Objects::nonNull)
					.forEach(emails::add);
		}
		return new ArrayList<>(emails);
	}

	private List<String> anchorNames(String supplierParticipantId) {
		return debtorSupplierRepository.findAllBySupplierParticipantIdOrderByCreatedAsc(supplierParticipantId).stream()
				.map(entry -> participantRepository.findById(entry.getDebtorParticipantId())
						.map(Participant::getName).orElse(null))
				.filter(Objects::nonNull)
				.toList();
	}

	/**
	 * Skipped while invoice discounting is switched off for the client: credit may set a facility up ahead
	 * of go-live, and an email about a menu the client cannot see only generates calls. The bank's copy
	 * still goes.
	 */
	private void sendClient(Participant client, List<String> recipients, String subject, String body) {

		if (!clientFeatureService.isEnabled(ClientFeature.INVOICE_DISCOUNTING, client)) {
			log.info("Invoice discounting is off for {} — set-up email '{}' not sent to the client",
					client.getName(), subject);
			return;
		}
		if (recipients.isEmpty()) {
			log.warn("{} has no approver to tell about '{}'", client.getName(), subject);
			return;
		}
		guarded(() -> notificationService.sendEmail(recipients.toArray(String[]::new), subject, body, true));
	}

	private void sendBank(String subject, String body) {

		var recipients = systemSettingService.getRecipients(RecipientList.INVOICE_FACILITY_NOTIFICATION);
		if (!recipients.hasTo()) {
			log.warn("No invoice facility notification recipients configured — the bank was not sent '{}'", subject);
			return;
		}
		guarded(() -> notificationService.sendEmail(recipients.toArray(), recipients.ccArray(), subject, body, true));
	}

	/** One failed send never stops the next one, and nothing ever reaches the caller. */
	private static void guarded(Runnable work) {
		try {
			work.run();
		} catch (Exception exception) {
			log.error("Failed to send invoice facility notification", exception);
		}
	}

	/**
	 * Runs the whole announcement once the caller's transaction has committed (immediately when there is
	 * none). The sends inside it MUST NOT register synchronizations of their own: one registered from inside
	 * an afterCommit callback never fires.
	 */
	private void afterCommit(Runnable announcement) {

		if (TransactionSynchronizationManager.isSynchronizationActive()) {
			TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
				@Override
				public void afterCommit() {
					guarded(announcement);
				}
			});
		} else {
			guarded(announcement);
		}
	}

	// ─── Formatting ──────────────────────────────────────────────────────

	/** "Facility Limit: USD 60,000.00 (was USD 50,000.00)" — the previous value only when it was in force. */
	private static String line(String label, String now, String was, boolean wasInForce) {

		var previous = wasInForce && !Objects.equals(now, was) && !was.isEmpty()
				? String.format(" <span style='color:#6b7280'>(was %s)</span>", was) : "";
		return String.format("<h4>%s: %s%s</h4>", label, now.isEmpty() ? "Not set" : now, previous);
	}

	/** Facility and anchor limits are held in the configured overdraft limit currency (USD by default). */
	private String amount(BigDecimal value) {
		return value == null ? "" : WebUtil.formatAmount(value, serviceConfig.getOverdraftFacilityLimitCurrency());
	}

	private static String rate(BigDecimal value, String suffix) {
		return value == null ? "" : WebUtil.formatRate(value) + " %" + suffix;
	}

	private static boolean sameAmount(BigDecimal a, BigDecimal b) {
		return a == null ? b == null : b != null && a.compareTo(b) == 0;
	}

	private static String changedBy() {
		var name = WebUtil.getUserFullName();
		return StringUtils.hasText(name) ? String.format("<p>Changed by: %s</p>", escapeEmailHtml(name)) : "";
	}

	private static String open() {
		return "<div style='padding-right:30px;padding-left:30px;padding-bottom:20px;width:75%;padding-top:20px;" +
				"font-family:Verdana'>Good day,<br/><br/>";
	}

	private static String clientClose() {
		return "<br/><p>If anything above is not what you agreed with the bank, please contact your relationship " +
				"manager.</p>" +
				"<p>For your security, do not share your login credentials or any verification codes with " +
				"anyone.<br/>InnBucks will never call, email, or text you asking for this information.</p>" +
				close();
	}

	private static String close() {
		return "<p>https://banking.innbucks.co.zw</p>" +
				"<img style='margin-top: 15px;' width='50%' height='50%' " +
				"src='https://banking.innbucks.co.zw/img/logo/innbucks-logo-md.jpeg' alt='Logo'/>" +
				"</div>";
	}
}
