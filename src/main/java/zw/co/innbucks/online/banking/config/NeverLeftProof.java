package zw.co.innbucks.online.banking.config;

import feign.Retryer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.cloud.openfeign.FeignClientFactory;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.util.ClassUtils;

import java.util.List;
import java.util.function.Predicate;

/**
 * Is "the request never left" proof that the upstream did nothing?
 *
 * <p>That a call never left this service is read from its LAST failure (WalletLegOutcome.mayHaveLeft: no
 * instance, unknown host, connection refused). It proves the upstream did nothing only if the request was sent
 * ONCE. With a retry anywhere underneath, an attempt that reached the upstream and timed out can be followed by
 * one that could not connect, and the call then ends looking exactly as if it never left. Marking a transfer
 * failed on that reading was always wrong in such a set-up; giving its first leg BACK on it would pay the
 * customer twice.
 *
 * <p>As this service is built, a POST to a money rail is sent once: Feign's default Retryer never retries, Spring
 * Cloud LoadBalancer retries only GETs, and Feign's default client streams the request body, which keeps the JDK
 * from sending it again. None of that is pinned in this repo. A config server can change the first two, and
 * another HTTP client on the classpath changes the third. So this looks, once, at start-up — and anything that
 * gives a POST a second attempt, or that cannot be read, means the proof does NOT hold. It fails closed: the
 * give-back of an unsent second leg (TransactionServiceImpl.givesUnsentSecondLegBack) is then off, and the log
 * says why.
 */
@Slf4j
@Component
public class NeverLeftProof implements SmartInitializingSingleton {

	/** The services a two-leg transfer's legs are sent to, by the names their Feign clients are registered under. */
	static final List<String> MONEY_RAILS = List.of("veengu-integration", "bankers-realm-integration");

	/** Where a Feign client's settings are read from: today's prefix, and the one it replaced. */
	private static final List<String> FEIGN_CLIENT_SETTINGS =
			List.of("spring.cloud.openfeign.client.config.", "feign.client.config.");

	/** Feign HTTP clients other than its default. Each has its own rules for sending a request a second time. */
	private static final List<String> OTHER_HTTP_CLIENTS = List.of("feign.hc5.ApacheHttp5Client",
			"feign.httpclient.ApacheHttpClient", "feign.okhttp.OkHttpClient", "feign.http2client.Http2Client");

	private final Environment environment;
	private final ObjectProvider<FeignClientFactory> feignClients;

	/** Why the proof does not hold, or null when it does. It does not hold until it has been checked. */
	private volatile String doubt = "it has not been checked yet";

	public NeverLeftProof(Environment environment, ObjectProvider<FeignClientFactory> feignClients) {
		this.environment = environment;
		this.feignClients = feignClients;
	}

	/** May a request that never left be taken as one the upstream never saw? */
	public boolean holds() {
		return doubt == null;
	}

	/** Why not, in words for a log line. Null when it holds. */
	public String doubt() {
		return doubt;
	}

	@Override
	public void afterSingletonsInstantiated() {
		doubt = findDoubt();
		if (doubt == null) {
			log.info("A request to {} is sent once, so one that never left was never seen by the upstream: the first "
					+ "leg of a transfer whose second leg could not be sent can be given back", MONEY_RAILS);
		} else {
			log.error("A request to {} may be sent more than once: {}. A request that 'never left' may therefore have "
					+ "been carried out by an earlier attempt, so the first leg of a transfer whose second leg could "
					+ "not be sent is NOT given back automatically, whatever "
					+ "service-config.unsent-second-leg-give-back-enabled says", MONEY_RAILS, doubt);
		}
	}

	private String findDoubt() {
		try {
			var settings = doubtFrom(environment,
					name -> ClassUtils.isPresent(name, NeverLeftProof.class.getClassLoader()));
			if (settings != null) {
				return settings;
			}
			var factory = feignClients.getIfAvailable();
			if (factory == null) {
				return "the Feign clients' own settings could not be read";
			}
			for (String rail : MONEY_RAILS) {
				var doubtAboutRail = doubtAbout(rail, factory.getInstance(rail, Retryer.class));
				if (doubtAboutRail != null) {
					return doubtAboutRail;
				}
			}
			return null;
		} catch (RuntimeException e) {
			return "it could not be checked (" + e + ")";
		}
	}

	/** A client whose Retryer is anything but Feign's "never retry" may send a request again. */
	static String doubtAbout(String rail, Retryer retryer) {
		if (retryer == null) {
			return "the retryer of " + rail + " could not be read";
		}
		return retryer == Retryer.NEVER_RETRY ? null
				: rail + " is given the retryer " + retryer.getClass().getName();
	}

	/**
	 * What the settings alone say: null when nothing in them gives a POST to a money rail a second attempt.
	 * Read through Binder so that every spelling Spring accepts for a key is seen (retryOnAllOperations,
	 * RETRY_ON_ALL_OPERATIONS as an environment variable, …).
	 */
	static String doubtFrom(Environment environment, Predicate<String> onClasspath) {
		var binder = Binder.get(environment);

		var everyOperation = "spring.cloud.loadbalancer.retry.retry-on-all-operations";
		if (binder.bind(everyOperation, Boolean.class).orElse(false)) {
			return everyOperation + " is on, so the load balancer retries a POST";
		}
		for (String rail : MONEY_RAILS) {
			var forRail = "spring.cloud.loadbalancer.clients." + rail + ".retry.retry-on-all-operations";
			if (binder.bind(forRail, Boolean.class).orElse(false)) {
				return forRail + " is on, so the load balancer retries a POST";
			}
		}
		for (String prefix : FEIGN_CLIENT_SETTINGS) {
			for (String client : List.of("default", MONEY_RAILS.get(0), MONEY_RAILS.get(1))) {
				var retryer = prefix + client + ".retryer";
				if (binder.bind(retryer, String.class).isBound()) {
					return retryer + " is set, so Feign may retry a request";
				}
			}
		}
		for (String client : OTHER_HTTP_CLIENTS) {
			if (onClasspath.test(client)) {
				return "the HTTP client " + client + " is on the classpath, and may send a request again by itself";
			}
		}
		return null;
	}

}
