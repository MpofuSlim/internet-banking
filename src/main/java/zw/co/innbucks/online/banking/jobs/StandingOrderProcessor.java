package zw.co.innbucks.online.banking.jobs;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.service.StandingOrderService;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

@Slf4j
@Service
@RequiredArgsConstructor
public class StandingOrderProcessor {

	private static final ZoneId HARARE = ZoneId.of("Africa/Harare");

	final StandingOrderService standingOrderService;
	final ServiceConfig        serviceConfig;

	private ExecutorService executor;

	@PostConstruct
	void initExecutor() {
		var counter = new AtomicInteger();
		executor = Executors.newFixedThreadPool(serviceConfig.getStandingOrderProcessorThreads(),
				r -> {
					var t = new Thread(r, "standing-order-processor-" + counter.incrementAndGet());
					t.setDaemon(true);
					return t;
				});
	}

	@PreDestroy
	void shutdownExecutor() {
		if (executor != null) {
			executor.shutdown();
		}
	}

	// Mon-Fri 07:00–17:59, every 5 minutes. 07:00 start gives ~2h cushion before
	// Trustlink's 09:00 RTGS dispatch window so same-day RTGS settlement is achievable.
	// 5-min cadence is plenty for a monthly schedule — retries on next-business-day
	// don't need sub-minute latency.
	@Scheduled(cron = "${app.job.schedule.standing-orders:0 */5 7-17 * * MON-FRI}")
	public void processStandingOrders() {

		LocalDate today = LocalDate.now(HARARE);
		int limit = serviceConfig.getStandingOrderPollerLimit();
		var dueOrders = standingOrderService.getDueOrders(today, limit);

		if (dueOrders.size() == limit) {
			log.warn("Standing order due-list hit poller limit ({}); remainder will run next tick", limit);
		}

		if (dueOrders.isEmpty()) {
			log.debug("No standing orders due on {}", today);
			return;
		}

		log.info("Processing {} due standing order(s) for {}", dueOrders.size(), today);

		var futures = dueOrders.stream().map(order -> CompletableFuture.runAsync(() -> {
			try {
				standingOrderService.executeOrder(order);
				log.info("Standing order dispatched: {} for client: {}",
						order.getId(), order.getClientId());
			} catch (Exception e) {
				// Per-order failures are normally handled inside executeOrder (retry logic).
				// This catch is a safety net for unexpected errors that escape that handling
				// — without it, one bad order would fail the whole CompletableFuture.allOf.
				log.error("Unexpected error processing standing order: {}", order.getId(), e);
			}
		}, executor)).toList();

		CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();
	}
}
