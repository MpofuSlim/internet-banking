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
		executor.initialize();
		return executor;
	}
}
