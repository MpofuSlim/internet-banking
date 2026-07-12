package zw.co.innbucks.online.banking.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * The audit trail's own thread pool, so a burst of audit writes cannot starve the shared
 * {@code ob-async-} executor that emails and transaction work depend on.
 *
 * No {@code @EnableAsync} here — AppConfig already enables it application-wide. This only adds a
 * NAMED executor, selected with {@code @Async("auditExecutor")}.
 *
 * CallerRunsPolicy is the deliberate choice for a full queue: the publishing thread writes the
 * record itself. That slows the caller slightly under extreme load, which is the right trade — the
 * alternative is silently dropping audit records exactly when the system is busiest.
 */
@Configuration
public class AuditConfig {

	@Bean("auditExecutor")
	public Executor auditExecutor() {

		ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
		executor.setCorePoolSize(2);
		executor.setMaxPoolSize(5);
		executor.setQueueCapacity(1000);
		executor.setThreadNamePrefix("ob-audit-");
		executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());

		// DRAIN THE QUEUE ON SHUTDOWN. Audit writes are asynchronous, so at any moment up to a
		// queueful of them are recorded-but-not-yet-written. The default is to bin them: every
		// deploy, restart and pod eviction would quietly take the last few seconds of the audit trail
		// with it — no exception, no fallback spill, nothing in the log, and a dashboard that still
		// reads green. That is precisely the silent loss this feature exists to make impossible, and
		// it would happen on the most routine event there is.
		executor.setWaitForTasksToCompleteOnShutdown(true);
		executor.setAwaitTerminationSeconds(30);

		executor.initialize();
		return executor;
	}
}
