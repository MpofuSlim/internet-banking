package zw.co.innbucks.online.banking.jobs;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.enums.StandingOrderStatus;
import zw.co.innbucks.online.banking.domain.model.StandingOrder;
import zw.co.innbucks.online.banking.service.StandingOrderService;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Collections;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StandingOrderProcessorTest {

	@Mock private StandingOrderService standingOrderService;

	private StandingOrderProcessor processor;

	@BeforeEach
	void setUp() {
		ServiceConfig serviceConfig = new ServiceConfig();
		serviceConfig.setStandingOrderProcessorThreads(2);
		serviceConfig.setStandingOrderPollerLimit(50);
		processor = new StandingOrderProcessor(standingOrderService, serviceConfig);
		processor.initExecutor();
	}

	@AfterEach
	void tearDown() {
		processor.shutdownExecutor();
	}

	@Nested
	@DisplayName("processStandingOrders()")
	class ProcessStandingOrders {

		@Test
		void queriesDueOrdersUsingHarareZonedTodayAndConfiguredLimit() {
			LocalDate harareToday = LocalDate.now(ZoneId.of("Africa/Harare"));
			when(standingOrderService.getDueOrders(eq(harareToday), eq(50))).thenReturn(Collections.emptyList());

			processor.processStandingOrders();

			verify(standingOrderService).getDueOrders(harareToday, 50);
			verify(standingOrderService, never()).executeOrder(any());
		}

		@Test
		void noDueOrdersIsNoOp() {
			when(standingOrderService.getDueOrders(any(), anyInt())).thenReturn(Collections.emptyList());

			processor.processStandingOrders();

			verify(standingOrderService, never()).executeOrder(any());
		}

		@Test
		void executesEachDueOrder() {
			// Use reference matchers (same()) — StandingOrder's @Data-generated equals
			// ignores superclass id, so two fixture orders test equal.
			StandingOrder a = TestFixtures.standingOrder(StandingOrderStatus.ACTIVE);
			StandingOrder b = TestFixtures.standingOrder(StandingOrderStatus.RETRYING);
			when(standingOrderService.getDueOrders(any(), anyInt())).thenReturn(List.of(a, b));

			processor.processStandingOrders();

			verify(standingOrderService).executeOrder(same(a));
			verify(standingOrderService).executeOrder(same(b));
		}

		@Test
		void perOrderExceptionIsCaughtSoSubsequentOrdersStillRun() {
			StandingOrder a = TestFixtures.standingOrder(StandingOrderStatus.ACTIVE);
			StandingOrder b = TestFixtures.standingOrder(StandingOrderStatus.ACTIVE);
			when(standingOrderService.getDueOrders(any(), anyInt())).thenReturn(List.of(a, b));

			doThrow(new RuntimeException("upstream blew up")).when(standingOrderService).executeOrder(same(a));

			processor.processStandingOrders();

			verify(standingOrderService, times(1)).executeOrder(same(a));
			verify(standingOrderService, times(1)).executeOrder(same(b));
		}
	}
}
