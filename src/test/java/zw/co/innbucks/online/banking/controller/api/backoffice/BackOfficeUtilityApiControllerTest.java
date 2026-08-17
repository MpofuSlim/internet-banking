package zw.co.innbucks.online.banking.controller.api.backoffice;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.service.InvoiceDiscountingService;
import zw.co.innbucks.online.banking.service.StandingOrderService;
import zw.co.innbucks.online.banking.service.UtilityService;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class BackOfficeUtilityApiControllerTest {

	@Mock private UtilityService utilityService;
	@Mock private StandingOrderService standingOrderService;
	@Mock private InvoiceDiscountingService invoiceDiscountingService;
	@Mock private ServiceConfig serviceConfig;

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.standaloneSetup(
				new BackOfficeUtilityApiController(utilityService, standingOrderService, invoiceDiscountingService, serviceConfig)).build();
	}

	@Test
	void runNowIsHiddenWhenTheQaFlagIsOff() throws Exception {
		when(serviceConfig.isQaStandingOrderRunNowEnabled()).thenReturn(false);

		mockMvc.perform(post("/api/back-office/utility/standing-orders/run-now"))
				.andExpect(status().isNotFound());

		// gated before any processing — the back-door cannot run in prod (flag default off)
		verify(standingOrderService, never()).getDueOrders(any(), anyInt());
	}

	@Test
	void runNowProcessesDueOrdersWhenTheQaFlagIsOn() throws Exception {
		when(serviceConfig.isQaStandingOrderRunNowEnabled()).thenReturn(true);
		when(serviceConfig.getStandingOrderPollerLimit()).thenReturn(50);
		when(standingOrderService.getDueOrders(any(), eq(50))).thenReturn(List.of());

		mockMvc.perform(post("/api/back-office/utility/standing-orders/run-now"))
				.andExpect(status().isOk());

		verify(standingOrderService).getDueOrders(any(), eq(50));
	}

	@Test
	void invoiceDisbursementRunNowIsHiddenWhenTheQaFlagIsOff() throws Exception {
		when(serviceConfig.isQaInvoiceDisbursementRunNowEnabled()).thenReturn(false);

		mockMvc.perform(post("/api/back-office/utility/invoice-disbursement/run-now"))
				.andExpect(status().isNotFound());

		// gated before any processing — the back-door cannot disburse in prod (flag default off)
		verify(invoiceDiscountingService, never()).processPendingDisbursements();
	}

	@Test
	void invoiceDisbursementRunNowTriggersTheProcessorWhenTheQaFlagIsOn() throws Exception {
		when(serviceConfig.isQaInvoiceDisbursementRunNowEnabled()).thenReturn(true);

		mockMvc.perform(post("/api/back-office/utility/invoice-disbursement/run-now"))
				.andExpect(status().isOk());

		verify(invoiceDiscountingService).processPendingDisbursements();
	}
}
