package zw.co.innbucks.online.banking.controller.view.backoffice;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import zw.co.innbucks.online.banking.domain.dto.TransactionDto;
import zw.co.innbucks.online.banking.domain.mapper.TransactionMapper;
import zw.co.innbucks.online.banking.domain.model.Transaction;
import zw.co.innbucks.online.banking.service.SystemSettingService;
import zw.co.innbucks.online.banking.service.TransactionService;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.util.Optional;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

@ExtendWith(MockitoExtension.class)
class BackOfficeRtgsTransactionControllerTest {

	@Mock private TransactionService transactionService;
	@Mock private TransactionMapper transactionMapper;
	@Mock private SystemSettingService systemSettingService;

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.standaloneSetup(
				new BackOfficeRtgsTransactionController(transactionService, transactionMapper,
						systemSettingService)).build();
		Mockito.lenient().when(systemSettingService.getRtgsReviewMaxRangeDays()).thenReturn(31);
	}

	@Nested
	@DisplayName("GET /back-office/transactions/rtgs")
	class Index {

		@Test
		void rendersRtgsListingPageWithTheLiveRangeCeiling() throws Exception {
			mockMvc.perform(get("/back-office/transactions/rtgs"))
					.andExpect(status().isOk())
					.andExpect(view().name("backoffice/transactions/rtgs"))
					// The picker's span comes from this attribute — absent, the JS silently falls
					// back to its default and drifts from the server's cap.
					.andExpect(model().attribute("maxRangeDays", 31));
		}
	}

	@Nested
	@DisplayName("GET /back-office/transactions/rtgs/{id}")
	class Detail {

		@Test
		void rendersDetailsWhenTransactionFound() throws Exception {
			Transaction tx = TestFixtures.transferTransaction();
			TransactionDto dto = new TransactionDto();

			when(transactionService.get(tx.getId())).thenReturn(Optional.of(tx));
			when(transactionMapper.mapFromDomain(tx)).thenReturn(dto);

			mockMvc.perform(get("/back-office/transactions/rtgs/" + tx.getId()))
					.andExpect(status().isOk())
					.andExpect(view().name("backoffice/transactions/rtgs-details"))
					.andExpect(model().attribute("transaction", dto));
		}

		@Test
		void missingTransactionRedirectsToListing() throws Exception {
			when(transactionService.get("missing")).thenReturn(Optional.empty());

			mockMvc.perform(get("/back-office/transactions/rtgs/missing"))
					.andExpect(status().is3xxRedirection())
					.andExpect(view().name("redirect:/back-office/transactions/rtgs"));
		}
	}
}
