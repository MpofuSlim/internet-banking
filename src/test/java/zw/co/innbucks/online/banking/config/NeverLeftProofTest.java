package zw.co.innbucks.online.banking.config;

import feign.Retryer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cloud.openfeign.FeignClientFactory;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

// "The request never left" proves the upstream did nothing only while a request is sent ONCE. These tests pin
// what counts as a second attempt, and that anything unreadable means the proof does not hold.
class NeverLeftProofTest {

	private static String doubt(MockEnvironment settings) {
		return NeverLeftProof.doubtFrom(settings, name -> false);
	}

	// ---- what the settings say

	@Test
	void asShippedNothingGivesARequestASecondAttempt() {
		assertThat(doubt(new MockEnvironment())).isNull();
	}

	// Timeouts are not retries: the money rails' own timeouts are set in this very place.
	@Test
	void timeoutsAndOtherClientSettingsAreNotRetries() {
		var settings = new MockEnvironment()
				.withProperty("spring.cloud.openfeign.client.config.default.read-timeout", "60000")
				.withProperty("spring.cloud.openfeign.client.config.veengu-integration.read-timeout", "90000")
				.withProperty("spring.cloud.loadbalancer.retry.retry-on-all-operations", "false")
				.withProperty("spring.cloud.loadbalancer.retry.max-retries-on-next-service-instance", "1");

		assertThat(doubt(settings)).isNull();
	}

	// The load balancer retries only GETs unless it is told to retry everything. Told so — under any spelling
	// Spring accepts for the key — a POST that timed out is sent again.
	@ParameterizedTest
	@ValueSource(strings = {
			"spring.cloud.loadbalancer.retry.retry-on-all-operations",
			"spring.cloud.loadbalancer.retry.retryOnAllOperations",
			"spring.cloud.loadbalancer.clients.veengu-integration.retry.retry-on-all-operations",
			"spring.cloud.loadbalancer.clients.bankers-realm-integration.retry.retry-on-all-operations"})
	void aLoadBalancerToldToRetryEveryOperationSendsAPostAgain(String key) {
		assertThat(doubt(new MockEnvironment().withProperty(key, "true"))).contains("retries a POST");
	}

	// A retryer named for every client, or for either money rail, under today's prefix or the one it replaced.
	@ParameterizedTest
	@ValueSource(strings = {
			"spring.cloud.openfeign.client.config.default.retryer",
			"spring.cloud.openfeign.client.config.veengu-integration.retryer",
			"spring.cloud.openfeign.client.config.bankers-realm-integration.retryer",
			"feign.client.config.default.retryer",
			"feign.client.config.bankers-realm-integration.retryer"})
	void aRetryerNamedInTheSettingsMaySendARequestAgain(String key) {
		assertThat(doubt(new MockEnvironment().withProperty(key, "feign.Retryer.Default"))).contains(key);
	}

	// A retryer for some OTHER service is nobody's money.
	@Test
	void aRetryerForAnotherServiceIsNotADoubt() {
		assertThat(doubt(new MockEnvironment()
				.withProperty("spring.cloud.openfeign.client.config.auth-profile-interface.retryer", "feign.Retryer.Default")))
				.isNull();
	}

	// Feign's default client streams a request body, so the JDK cannot send it twice. Any other HTTP client has
	// its own rules (the Apache one re-sends on a 503), so its mere presence is a doubt.
	@Test
	void anotherHttpClientOnTheClasspathIsADoubt() {
		assertThat(NeverLeftProof.doubtFrom(new MockEnvironment(), "feign.hc5.ApacheHttp5Client"::equals))
				.contains("feign.hc5.ApacheHttp5Client");
	}

	// ---- what each client's own retryer says

	@Test
	void onlyFeignsNeverRetryIsBeyondDoubt() {
		assertThat(NeverLeftProof.doubtAbout("veengu-integration", Retryer.NEVER_RETRY)).isNull();
		assertThat(NeverLeftProof.doubtAbout("veengu-integration", new Retryer.Default())).contains("veengu-integration");
		assertThat(NeverLeftProof.doubtAbout("veengu-integration", null)).contains("could not be read");
	}

	// ---- the whole check, as it runs at start-up

	@SuppressWarnings("unchecked")
	private static NeverLeftProof proof(MockEnvironment settings, FeignClientFactory clients) {
		ObjectProvider<FeignClientFactory> provider = mock(ObjectProvider.class);
		when(provider.getIfAvailable()).thenReturn(clients);
		return new NeverLeftProof(settings, provider);
	}

	private static FeignClientFactory clientsWith(Retryer wallet, Retryer bank) {
		FeignClientFactory clients = mock(FeignClientFactory.class);
		when(clients.getInstance("veengu-integration", Retryer.class)).thenReturn(wallet);
		when(clients.getInstance("bankers-realm-integration", Retryer.class)).thenReturn(bank);
		return clients;
	}

	// Fails closed: nothing may be given back on a proof nobody has checked.
	@Test
	void itDoesNotHoldUntilItHasBeenChecked() {
		NeverLeftProof proof = proof(new MockEnvironment(), clientsWith(Retryer.NEVER_RETRY, Retryer.NEVER_RETRY));

		assertThat(proof.holds()).isFalse();
		assertThat(proof.doubt()).isNotBlank();
	}

	@Test
	void itHoldsWhenNothingRetries() {
		NeverLeftProof proof = proof(new MockEnvironment(), clientsWith(Retryer.NEVER_RETRY, Retryer.NEVER_RETRY));

		proof.afterSingletonsInstantiated();

		assertThat(proof.holds()).isTrue();
		assertThat(proof.doubt()).isNull();
	}

	@Test
	void aRetryerOnEitherMoneyRailMeansItDoesNotHold() {
		NeverLeftProof walletRetries = proof(new MockEnvironment(), clientsWith(new Retryer.Default(), Retryer.NEVER_RETRY));
		NeverLeftProof bankRetries = proof(new MockEnvironment(), clientsWith(Retryer.NEVER_RETRY, new Retryer.Default()));

		walletRetries.afterSingletonsInstantiated();
		bankRetries.afterSingletonsInstantiated();

		assertThat(walletRetries.holds()).isFalse();
		assertThat(walletRetries.doubt()).contains("veengu-integration");
		assertThat(bankRetries.holds()).isFalse();
		assertThat(bankRetries.doubt()).contains("bankers-realm-integration");
	}

	@Test
	void aSettingThatRetriesMeansItDoesNotHoldWhateverTheClientsSay() {
		NeverLeftProof proof = proof(new MockEnvironment()
						.withProperty("spring.cloud.loadbalancer.retry.retry-on-all-operations", "true"),
				clientsWith(Retryer.NEVER_RETRY, Retryer.NEVER_RETRY));

		proof.afterSingletonsInstantiated();

		assertThat(proof.holds()).isFalse();
	}

	// What cannot be read is not assumed to be safe.
	@Test
	void whatCannotBeReadDoesNotHold() {
		NeverLeftProof noClients = proof(new MockEnvironment(), null);
		FeignClientFactory broken = mock(FeignClientFactory.class);
		when(broken.getInstance("veengu-integration", Retryer.class)).thenThrow(new IllegalStateException("no context"));
		NeverLeftProof unreadable = proof(new MockEnvironment(), broken);

		noClients.afterSingletonsInstantiated();
		unreadable.afterSingletonsInstantiated();

		assertThat(noClients.holds()).isFalse();
		assertThat(noClients.doubt()).contains("could not be read");
		assertThat(unreadable.holds()).isFalse();
		assertThat(unreadable.doubt()).contains("could not be checked");
	}
}
