package zw.co.innbucks.online.banking.config;

import org.junit.jupiter.api.Test;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The @Async executor is the only piece of AppConfig that doesn't touch its injected services, so it
 * can be exercised standalone. Locks the bounded-queue + CallerRunsPolicy hardening — Boot's default
 * executor has an UNBOUNDED queue, which lets a burst of async work grow the heap without limit.
 */
class AppConfigTest {

	@Test
	void asyncExecutorIsBoundedWithCallerRunsBackpressure() {
		AppConfig config = new AppConfig(null, null, null, null, null, null, null);

		ThreadPoolTaskExecutor executor = (ThreadPoolTaskExecutor) config.getAsyncExecutor();

		assertThat(executor.getThreadPoolExecutor().getQueue().remainingCapacity())
				.as("queue must be bounded, not Integer.MAX_VALUE")
				.isEqualTo(100);
		assertThat(executor.getThreadPoolExecutor().getRejectedExecutionHandler())
				.isInstanceOf(ThreadPoolExecutor.CallerRunsPolicy.class);
		assertThat(executor.getCorePoolSize()).isEqualTo(4);
		assertThat(executor.getMaxPoolSize()).isEqualTo(8);
	}
}
