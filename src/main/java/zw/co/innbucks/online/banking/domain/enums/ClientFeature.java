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
	TELEGRAPHIC_TRANSFER("Telegraphic transfers", "International SWIFT wires",
			true, false, true),
	STANDING_ORDERS("Standing orders", "Recurring scheduled payments",
			true, true, false),
	UTILITY_PAYMENTS("Airtime and utility payments", "Airtime, utility and ZIMRA payments",
			true, true, false);

	// Deliberately NOT in the matrix: beneficiaries. They have a second entry point
	// (createFromTransaction, invoked mid-transfer when the client ticks "save beneficiary"), where
	// refusing would abort the transfer itself rather than decline the save. A switch that only half
	// enforces is worse than no switch — add it here only alongside a safe guard at BOTH entry points.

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
