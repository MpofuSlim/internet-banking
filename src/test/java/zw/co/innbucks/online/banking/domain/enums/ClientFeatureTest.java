package zw.co.innbucks.online.banking.domain.enums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The seed defaults ARE the per-type policy the business asked for, so they are pinned here: a change to
 * a default is a change to who gets a feature on the next boot, and must be a deliberate edit to this test
 * too — not an accident. Resolution/override precedence lives in ClientFeatureServiceImplTest.
 */
class ClientFeatureTest {

	@Test
	@DisplayName("the matrix covers exactly the two client types — back office is not a client")
	void clientTypesAreCorporateAndIndividual() {

		assertThat(ClientFeature.clientTypes())
				.containsExactly(ParticipantType.CORPORATE, ParticipantType.INDIVIDUAL);
	}

	@Test
	@DisplayName("features migrated off SystemSetting flags ship dark — OFF for both types")
	void migratedFeaturesShipDark() {

		for (ClientFeature feature : new ClientFeature[]{
				ClientFeature.ZIPIT, ClientFeature.TELEGRAPHIC_TRANSFER, ClientFeature.MULTI_PROFILE_ACCESS}) {
			assertThat(feature.seedDefaultFor(ParticipantType.CORPORATE))
					.as("%s corporate default", feature).isFalse();
			assertThat(feature.seedDefaultFor(ParticipantType.INDIVIDUAL))
					.as("%s individual default", feature).isFalse();
		}
	}

	@Test
	@DisplayName("splitting utility payments keeps airtime live and leaves both ZIMRA products dark")
	void paymentSplitKeepsTheRightAudience() {

		// Airtime was split out of the old combined feature and must not vanish for anyone.
		assertThat(ClientFeature.AIRTIME.seedDefaultFor(ParticipantType.CORPORATE)).isTrue();
		assertThat(ClientFeature.AIRTIME.seedDefaultFor(ParticipantType.INDIVIDUAL)).isTrue();

		// ZIMRA is not live. Nothing but the absence of registered tax accounts keeps it out of reach
		// today, so it seeds dark and ops enables it at go-live — a registration must not be able to
		// expose an unproven payment rail on its own.
		for (ClientFeature feature : new ClientFeature[]{
				ClientFeature.ZIMRA_CUSTOMS_DUTY, ClientFeature.ZIMRA_DOMESTIC_TAX}) {
			assertThat(feature.seedDefaultFor(ParticipantType.CORPORATE))
					.as("%s corporate default", feature).isFalse();
			assertThat(feature.seedDefaultFor(ParticipantType.INDIVIDUAL))
					.as("%s individual default", feature).isFalse();
		}
	}

	@Test
	@DisplayName("invoice discounting ships dark and is grantable per client")
	void invoiceDiscountingShipsDarkAndOverridable() {

		// Not yet live: the matrix is the type-level kill switch layered above the per-client supplier
		// enablement the credit team manages. Dark until go-live; overridable so one corporate can trial it.
		assertThat(ClientFeature.INVOICE_DISCOUNTING.seedDefaultFor(ParticipantType.CORPORATE)).isFalse();
		assertThat(ClientFeature.INVOICE_DISCOUNTING.seedDefaultFor(ParticipantType.INDIVIDUAL)).isFalse();
		assertThat(ClientFeature.INVOICE_DISCOUNTING.isClientOverridable()).isTrue();
	}

	@Test
	@DisplayName("the USD cash-request widening ships dark and is grantable per client")
	void usdCashRequestsShipsDarkAndOverridable() {

		// A policy widening, not a page: OFF means cash requests stay custodial-only (the pre-feature
		// behaviour and the revert story). Overridable so one corporate can trial CIT deliveries before
		// the type-level rule is switched on.
		assertThat(ClientFeature.USD_CASH_REQUESTS.seedDefaultFor(ParticipantType.CORPORATE)).isFalse();
		assertThat(ClientFeature.USD_CASH_REQUESTS.seedDefaultFor(ParticipantType.INDIVIDUAL)).isFalse();
		assertThat(ClientFeature.USD_CASH_REQUESTS.isClientOverridable()).isTrue();
	}

	@Test
	@DisplayName("back office is seeded no client-feature cell")
	void backOfficeGetsNoCell() {

		for (ClientFeature feature : ClientFeature.values()) {
			assertThat(feature.seedDefaultFor(ParticipantType.BACK_OFFICE))
					.as("%s back-office default", feature).isFalse();
		}
	}

	@Test
	@DisplayName("only features that can be granted to one client are overridable")
	void overridableFeaturesAreTheGrantableOnes() {

		assertThat(ClientFeature.clientOverridableFeatures())
				.contains(ClientFeature.ZIPIT, ClientFeature.TELEGRAPHIC_TRANSFER,
						ClientFeature.ZIMRA_CUSTOMS_DUTY, ClientFeature.ZIMRA_DOMESTIC_TAX,
						ClientFeature.RTGS, ClientFeature.INTERNAL_TRANSFER,
						ClientFeature.OWN_ACCOUNT_TRANSFER, ClientFeature.WALLET_TRANSFER,
						ClientFeature.BENEFICIARIES)
				// Multi-profile is a type-level lever; airtime has no single-client exception either.
				.doesNotContain(ClientFeature.MULTI_PROFILE_ACCESS, ClientFeature.AIRTIME);
	}

	@Test
	@DisplayName("the transfer/beneficiary kill switches are live by default — ON for both types")
	void killSwitchFeaturesAreLiveByDefault() {

		// These gate features that already exist, so the matrix is a REACTIVE kill switch, not a dark
		// launch — they must default ON or every client loses a live capability on deploy.
		for (ClientFeature feature : new ClientFeature[]{
				ClientFeature.RTGS, ClientFeature.INTERNAL_TRANSFER, ClientFeature.OWN_ACCOUNT_TRANSFER,
				ClientFeature.WALLET_TRANSFER, ClientFeature.BENEFICIARIES}) {
			assertThat(feature.seedDefaultFor(ParticipantType.CORPORATE))
					.as("%s corporate default", feature).isTrue();
			assertThat(feature.seedDefaultFor(ParticipantType.INDIVIDUAL))
					.as("%s individual default", feature).isTrue();
		}
	}
}
