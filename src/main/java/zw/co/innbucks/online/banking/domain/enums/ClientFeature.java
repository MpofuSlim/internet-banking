package zw.co.innbucks.online.banking.domain.enums;

import java.util.Arrays;
import java.util.List;

/**
 * A client-facing capability that back office can switch on or off per client type — so enabling
 * batch payments for individuals, or withdrawing telegraphic transfers from them, is an admin toggle
 * rather than a code change.
 *
 * <p>Each value declares the default it is SEEDED with (never what it resolves to at runtime): on
 * boot every feature × type cell is inserted if absent, from {@code corporateDefault} /
 * {@code individualDefault}. Resolution itself is strict — a missing row reads as OFF — so the
 * defaults exist to make a fresh or upgraded database land on today's behaviour, not to paper over a
 * deleted row.
 *
 * <p><strong>This is the canonical way to gate any client-facing feature</strong> — nav hiding plus a
 * service-entry refusal, both reading this one service. A new feature belongs here, NOT behind a fresh
 * {@code SystemSetting} boolean (those are legacy; ZIPIT / telegraphic / multi-profile were migrated
 * off them). <strong>Seed a new feature OFF for both types</strong> — it ships dark and back office
 * turns it on per environment. The genuine system switches that are NOT per-client-type (e.g. the
 * {@code AUDIT_ENABLED} kill switch) stay {@code SystemSetting}.
 *
 * <p>{@code clientOverridable} marks the features business grants as one-off exceptions to a single
 * client (cash instructions being the motivating case). Only these appear on a client's detail page;
 * the rest are type-level only.
 */
public enum ClientFeature {

	BATCH_PAYMENTS("Batch payments", "Upload and approve CSV batch payments",
			true, false, false),
	SERVICE_REQUESTS("Service requests", "Cash instructions and other service requests",
			true, false, true),
	CASH_REQUEST_BATCHES("Cash request batches", "Upload a CSV of cash instructions as one batch",
			true, false, true),
	// Widens cash-request eligibility from read-only custodial accounts to full-access USD (FCA)
	// BANK accounts as well — wallets stay excluded, they have their own rails. A POLICY switch
	// layered on SERVICE_REQUESTS / CASH_REQUEST_BATCHES, not a page of its own: with it OFF,
	// eligibility is custodial-only, byte-for-byte the pre-feature behaviour — which is also the
	// revert story if business withdraws the widening. Ships dark; overridable so a single corporate
	// can trial CIT deliveries before the type-level rule is switched on.
	USD_CASH_REQUESTS("Cash requests on USD accounts", "Allow cash requests from full-access USD bank accounts",
			false, false, true),
	// Telegraphic, ZIPIT and multi-profile were migrated off standalone SystemSetting rollout flags onto
	// the matrix, so they carry the "ships dark" seed the flags used to give them: OFF for both types
	// until back office switches them on per environment. Do NOT change these to a true default — a money
	// rail (ZIPIT / telegraphic) or a session-switching capability must not turn itself on for everyone on
	// a deploy. (Telegraphic's intended live state is corporate-only; ops sets that AFTER the migration.)
	TELEGRAPHIC_TRANSFER("Telegraphic transfers", "International SWIFT wires",
			false, false, true),
	ZIPIT("ZIPIT transfers", "Instant interbank transfers via ZimSwitch",
			false, false, true),
	// The everyday transfer rails. All live, so seeded ON/ON — the toggle here is a REACTIVE kill switch
	// (flip a misbehaving rail off for a client type, or one client, without a deploy), not a dark-launch
	// gate. Enforced server-side in TransactionServiceImpl.featureGate(), which maps every ExtendedType to
	// its feature — so a wallet-resolved transfer answers to WALLET_TRANSFER even though it has no own page.
	RTGS("RTGS transfers", "Local bank-to-bank transfers via RTGS",
			true, true, true),
	INTERNAL_TRANSFER("Internal transfers", "Transfers between InnBucks accounts",
			true, true, true),
	OWN_ACCOUNT_TRANSFER("Own account transfers", "Moving money between your own accounts",
			true, true, true),
	WALLET_TRANSFER("Wallet transfers", "Moving money between bank accounts and wallets",
			true, true, true),
	STANDING_ORDERS("Standing orders", "Recurring scheduled payments",
			true, true, false),
	// Airtime and the two ZIMRA products were one "utility payments" feature; split so each toggles on its
	// own. These are NEW constants, so their cells seed fresh on boot and the migration clears the dead
	// UTILITY_PAYMENTS rows.
	//
	// Airtime is live, so it keeps the ON/ON seed — splitting a live capability must not withdraw it.
	// ZIMRA is NOT live: the client flows are unreleased, and the only thing holding them back today is
	// that no client has ZIMRA-registered tax accounts. That is an incidental gate, not a decision — a
	// single back-office account registration would expose an unproven payment rail with nothing in the
	// matrix to stop it. So both ZIMRA products seed OFF for both types and ops turns them on at ZIMRA
	// go-live, exactly like telegraphic transfers. The corporate-only rule for domestic tax (individuals
	// file customs, not domestic) is preserved by the overridable per-type cells, not by the seed.
	AIRTIME("Airtime", "Buy prepaid airtime and bundles",
			true, true, false),
	ZIMRA_CUSTOMS_DUTY("ZIMRA customs duty", "Pay ZIMRA customs duty assessments",
			false, false, true),
	ZIMRA_DOMESTIC_TAX("ZIMRA domestic tax", "Pay ZIMRA domestic tax",
			false, false, true),
	// Not yet live, so it ships dark and ops turns it on at go-live (corporate-only — suppliers are
	// companies). This is the TYPE-level kill switch; whether a particular corporate may actually
	// submit stays with the per-client supplier enablement the credit team manages on the client's
	// Invoice Discounting tab. Overridable so business can trial a single corporate before the
	// type-level rule is switched on.
	INVOICE_DISCOUNTING("Invoice discounting", "Turn unpaid invoices into cash before the due date",
			false, false, true),
	// Beneficiaries has TWO entry points and both honour this switch, or it would half-enforce: the
	// standalone Beneficiaries page (BeneficiaryService.create — refused when off) and the mid-transfer
	// "save beneficiary" tick (createFromTransaction — SILENTLY SKIPPED when off, so the transfer itself
	// is never aborted just because the save was declined). Live today, so seeded ON/ON.
	BENEFICIARIES("Beneficiaries", "Saving and managing payment beneficiaries",
			true, true, true),
	MULTI_PROFILE_ACCESS("Multi-profile access", "One login reaching several companies",
			false, false, false);

	private final String  label;
	private final String  description;
	private final boolean corporateDefault;
	private final boolean individualDefault;
	private final boolean clientOverridable;

	ClientFeature(String label, String description, boolean corporateDefault, boolean individualDefault,
	              boolean clientOverridable) {

		this.label = label;
		this.description = description;
		this.corporateDefault = corporateDefault;
		this.individualDefault = individualDefault;
		this.clientOverridable = clientOverridable;
	}

	public String getLabel() {

		return label;
	}

	public String getDescription() {

		return description;
	}

	/** True when this feature can be granted or withdrawn for a single client, not just a whole type. */
	public boolean isClientOverridable() {

		return clientOverridable;
	}

	/**
	 * The value this feature's cell is SEEDED with for the given type. Back office overrides it from the
	 * Client Features screen; the stored row is what resolution reads from then on.
	 */
	public boolean seedDefaultFor(ParticipantType participantType) {

		return switch (participantType) {
			case CORPORATE -> corporateDefault;
			case INDIVIDUAL -> individualDefault;
			// Back office staff never transact as a client — no cell is seeded for them.
			case BACK_OFFICE -> false;
		};
	}

	/** The types the matrix covers — back office is not a client and holds no feature cells. */
	public static List<ParticipantType> clientTypes() {

		return List.of(ParticipantType.CORPORATE, ParticipantType.INDIVIDUAL);
	}

	/** The features business can grant to one client as an exception to its type's rule. */
	public static List<ClientFeature> clientOverridableFeatures() {

		return Arrays.stream(values()).filter(ClientFeature::isClientOverridable).toList();
	}
}
