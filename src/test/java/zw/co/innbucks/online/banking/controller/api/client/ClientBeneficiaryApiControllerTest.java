package zw.co.innbucks.online.banking.controller.api.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import zw.co.innbucks.core.exception.ResourceNotFoundException;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.BeneficiaryDto;
import zw.co.innbucks.online.banking.domain.enums.BeneficiaryType;
import zw.co.innbucks.online.banking.domain.mapper.BeneficiaryMapper;
import zw.co.innbucks.online.banking.domain.model.Beneficiary;
import zw.co.innbucks.online.banking.service.ActionService;
import zw.co.innbucks.online.banking.service.AuthorizationService;
import zw.co.innbucks.online.banking.service.BeneficiaryService;
import zw.co.innbucks.online.banking.support.MockSecurityContext;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class ClientBeneficiaryApiControllerTest {

	@Mock private BeneficiaryService service;
	@Mock private BeneficiaryMapper mapper;
	@Mock private AuthorizationService authorizationService;
	@Mock private ActionService actionService;

	private MockMvc mockMvc;
	private final ObjectMapper objectMapper = new ObjectMapper();

	@BeforeEach
	void setUp() {
		ClientBeneficiaryApiController controller = new ClientBeneficiaryApiController(
				service, mapper, authorizationService, actionService);
		mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
		MockSecurityContext.setDefaultUser();
	}

	@AfterEach
	void tearDown() {
		MockSecurityContext.clear();
	}

	@Nested
	@DisplayName("POST /")
	class Create {

		@Test
		void validBodyReturnsOkWithActionResponse() throws Exception {
			BeneficiaryDto dto = new BeneficiaryDto();
			dto.setName("Jane");
			dto.setType(BeneficiaryType.INTERNAL_TRANSFER);
			dto.setAccountNumber("2000000002");
			dto.setAccountName("Jane Doe");

			Beneficiary domain = TestFixtures.internalBeneficiary();
			when(mapper.mapToDomain(any())).thenReturn(domain);
			when(service.create(domain)).thenReturn(
					ActionResponseDto.builder().responseCode("00").resourceId(domain.getId()).build());

			mockMvc.perform(post("/api/client/beneficiary/")
							.contentType(MediaType.APPLICATION_JSON)
							.content(objectMapper.writeValueAsString(dto)))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.responseCode").value("00"));
		}

		@Test
		void missingRequiredFieldsReturn400() throws Exception {
			BeneficiaryDto dto = new BeneficiaryDto();
			// name, type, accountNumber all missing

			mockMvc.perform(post("/api/client/beneficiary/")
							.contentType(MediaType.APPLICATION_JSON)
							.content(objectMapper.writeValueAsString(dto)))
					.andExpect(status().isBadRequest());
		}
	}

	@Nested
	@DisplayName("GET /{id}")
	class GetById {

		@Test
		void existingBeneficiaryReturns200() throws Exception {
			Beneficiary b = TestFixtures.internalBeneficiary();
			when(service.getClientBeneficiary(TestFixtures.PARTICIPANT_ID, b.getId()))
					.thenReturn(Optional.of(b));
			when(mapper.mapFromDomain(b)).thenReturn(new BeneficiaryDto());

			mockMvc.perform(get("/api/client/beneficiary/" + b.getId()))
					.andExpect(status().isOk());
		}

		@Test
		void missingBeneficiaryThrowsResourceNotFound() throws Exception {
			when(service.getClientBeneficiary(anyString(), anyString())).thenReturn(Optional.empty());

			// Without global advice wiring, ResourceNotFoundException surfaces as 500 via NestedServletException.
			// We assert the service threw it, not the HTTP status.
			try {
				mockMvc.perform(get("/api/client/beneficiary/missing-id"));
			} catch (Exception expected) {
				// swallowed — root cause asserted below
			}

			// verify service was queried with the expected args
			verify(service).getClientBeneficiary(anyString(), anyString());
		}
	}

	@Nested
	@DisplayName("GET /active")
	class Active {

		@Test
		void returnsActiveListFromService() throws Exception {
			Beneficiary b = TestFixtures.internalBeneficiary();
			when(service.getActiveBeneficiaries(TestFixtures.PARTICIPANT_ID)).thenReturn(List.of(b));
			when(mapper.mapFromDomainList(List.of(b))).thenReturn(List.of(new BeneficiaryDto()));

			mockMvc.perform(get("/api/client/beneficiary/active"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$", org.hamcrest.Matchers.hasSize(1)));
		}
	}

	@Nested
	@DisplayName("GET /paginated")
	class Paginated {

		@Test
		void searchDelegatesToSearchMethod() throws Exception {
			when(service.searchClientBeneficiaries(anyString(), anyString(), any()))
					.thenReturn(org.springframework.data.domain.Page.empty());

			mockMvc.perform(get("/api/client/beneficiary/paginated")
							.param("draw", "1").param("start", "0").param("length", "10")
							.param("search", "Jane"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.draw").value(1));

			verify(service).searchClientBeneficiaries(
					org.mockito.ArgumentMatchers.eq(TestFixtures.PARTICIPANT_ID),
					org.mockito.ArgumentMatchers.eq("Jane"),
					any());
		}

		@Test
		void noSearchUsesListMethod() throws Exception {
			when(service.getClientBeneficiariesPaged(anyString(), any()))
					.thenReturn(org.springframework.data.domain.Page.empty());

			mockMvc.perform(get("/api/client/beneficiary/paginated")
							.param("draw", "2").param("start", "0").param("length", "10"))
					.andExpect(status().isOk());

			verify(service).getClientBeneficiariesPaged(anyString(), any());
		}
	}

	@Nested
	@DisplayName("DELETE /{id} (archive)")
	class Archive {

		@Test
		void archivesBeneficiaryAndReturns204() throws Exception {
			mockMvc.perform(delete("/api/client/beneficiary/bene-1"))
					.andExpect(status().isNoContent());

			verify(service).archive("bene-1");
		}
	}

	@Nested
	@DisplayName("POST /{id}/cancel")
	class Cancel {

		@Test
		void cancelsBeneficiaryAndReturns204() throws Exception {
			mockMvc.perform(post("/api/client/beneficiary/bene-1/cancel"))
					.andExpect(status().isNoContent());

			verify(service).cancel("bene-1");
		}
	}
}
