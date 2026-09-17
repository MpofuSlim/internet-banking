package zw.co.innbucks.online.banking.controller.view.client;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import zw.co.innbucks.core.exception.ResourceNotFoundException;
import zw.co.innbucks.online.banking.domain.dto.InvoiceDto;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.ClientFeature;
import zw.co.innbucks.online.banking.domain.mapper.InvoiceMapper;
import zw.co.innbucks.online.banking.domain.model.Invoice;
import zw.co.innbucks.online.banking.service.ClientFeatureService;
import zw.co.innbucks.online.banking.service.InvoiceDiscountingService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.support.MockSecurityContext;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

@ExtendWith(MockitoExtension.class)
class ClientInvoiceConfirmationControllerTest {

	@Mock private InvoiceMapper             invoiceMapper;
	@Mock private InvoiceDiscountingService invoiceService;
	@Mock private ParticipantService        participantService;
	@Mock private ClientFeatureService      clientFeatureService;

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.standaloneSetup(new ClientInvoiceConfirmationController(
				invoiceMapper, invoiceService, participantService, clientFeatureService)).build();
		// the pages are for the people who confirm: a transaction approver (or CONFIRM_INVOICE holder)
		MockSecurityContext.setUserWithPermissions(zw.co.innbucks.online.banking.domain.enums.SystemPermission.ROLE_CLIENT,
				zw.co.innbucks.online.banking.domain.enums.SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION);
	}

	@AfterEach
	void tearDown() {
		MockSecurityContext.clear();
	}

	private void debtorEnabled(boolean enabled) {
		var participant = TestFixtures.participant(AuthType.BASIC);
		participant.setInvoiceDiscountingDebtorEnabled(enabled);
		when(participantService.get(TestFixtures.PARTICIPANT_ID)).thenReturn(Optional.of(participant));
	}

	/** The matrix guard sits ABOVE the debtor gate — with the feature off, the participant is never asked. */
	@Test
	void featureOffRedirectsHomeWithAToast() throws Exception {
		when(clientFeatureService.isEnabledForCurrentClient(ClientFeature.INVOICE_DISCOUNTING)).thenReturn(false);

		mockMvc.perform(get("/invoice-confirmations"))
				.andExpect(status().is3xxRedirection())
				.andExpect(redirectedUrl("/"))
				.andExpect(flash().attribute("flashError", "Invoice discounting is not available on your profile."));
		mockMvc.perform(get("/invoice-confirmations/inv-1"))
				.andExpect(status().is3xxRedirection())
				.andExpect(redirectedUrl("/"));

		verify(participantService, never()).get(any());
	}

	/** A debtor user who can neither approve transactions nor confirm invoices has nothing to do here. */
	@Test
	void aUserWhoCannotConfirmIsDenied() throws Exception {
		when(clientFeatureService.isEnabledForCurrentClient(ClientFeature.INVOICE_DISCOUNTING)).thenReturn(true);
		MockSecurityContext.setDefaultUser();   // ROLE_CLIENT + INITIATE_TRANSACTION only

		mockMvc.perform(get("/invoice-confirmations"))
				.andExpect(status().isOk())
				.andExpect(view().name("error/access-denied"));
	}

	/** A client credit has not enabled as a DEBTOR gets access denied — supplier enablement is irrelevant here. */
	@Test
	void nonDebtorIsDenied() throws Exception {
		when(clientFeatureService.isEnabledForCurrentClient(ClientFeature.INVOICE_DISCOUNTING)).thenReturn(true);
		debtorEnabled(false);

		mockMvc.perform(get("/invoice-confirmations"))
				.andExpect(status().isOk())
				.andExpect(view().name("error/access-denied"));

		verify(invoiceService, never()).getDebtorInvoice(any());
	}

	@Test
	void listServesTheDebtorsPage() throws Exception {
		when(clientFeatureService.isEnabledForCurrentClient(ClientFeature.INVOICE_DISCOUNTING)).thenReturn(true);
		debtorEnabled(true);

		mockMvc.perform(get("/invoice-confirmations"))
				.andExpect(status().isOk())
				.andExpect(view().name("client/invoice-confirmations"))
				.andExpect(model().attributeExists("clientId"));
	}

	/** The page renders the DEBTOR's copy of the invoice — pricing and settlement withheld by the mapper. */
	@Test
	void detailsUseTheDebtorMapper() throws Exception {
		when(clientFeatureService.isEnabledForCurrentClient(ClientFeature.INVOICE_DISCOUNTING)).thenReturn(true);
		debtorEnabled(true);
		var invoice = new Invoice();
		when(invoiceService.getDebtorInvoice("inv-1")).thenReturn(invoice);
		when(invoiceMapper.mapForDebtor(invoice)).thenReturn(new InvoiceDto());

		mockMvc.perform(get("/invoice-confirmations/inv-1"))
				.andExpect(status().isOk())
				.andExpect(view().name("client/invoice-confirmation-details"))
				.andExpect(model().attributeExists("invoice"));

		verify(invoiceMapper, never()).mapFromDomain(any(Invoice.class));
	}

	/** An invoice raised against another debtor is not found — never access-denied, which would confirm it exists. */
	@Test
	void anotherDebtorsInvoiceIsNotFound() throws Exception {
		when(clientFeatureService.isEnabledForCurrentClient(ClientFeature.INVOICE_DISCOUNTING)).thenReturn(true);
		debtorEnabled(true);
		// the service throws a CHECKED exception (via @SneakyThrows), which Mockito's thenThrow refuses to
		// stub on an interface method that does not declare it — sneak it through an Answer instead
		when(invoiceService.getDebtorInvoice("inv-9")).thenAnswer(i -> {
			throw new ResourceNotFoundException("Invoice not found");
		});

		mockMvc.perform(get("/invoice-confirmations/inv-9"))
				.andExpect(status().isOk())
				.andExpect(view().name("error/page-not-found"));
	}
}
