package zw.co.innbucks.online.banking.controller.api.backoffice;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;
import zw.co.innbucks.online.banking.domain.dto.bulk.BulkOnboardingReportDto;
import zw.co.innbucks.online.banking.domain.enums.BulkOnboardingType;
import zw.co.innbucks.online.banking.service.BulkOnboardingService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The bulk endpoints only route: the path names the client type, and the service does the rest. */
@ExtendWith(MockitoExtension.class)
class BackOfficeBulkOnboardingApiControllerTest {

	@Mock private BulkOnboardingService service;
	@InjectMocks private BackOfficeBulkOnboardingApiController controller;

	private final MockMultipartFile file = new MockMultipartFile("file", "f.csv", "text/csv", new byte[]{1});

	@Test
	@DisplayName("the template downloads as a named attachment of the asked-for type")
	void template() {
		when(service.template(BulkOnboardingType.CORPORATES, "csv")).thenReturn(new byte[]{1, 2});
		when(service.template(BulkOnboardingType.INDIVIDUALS, "xlsx")).thenReturn(new byte[]{3});

		var csv = controller.template("Corporates", "CSV");
		assertThat(csv.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION))
				.isEqualTo("attachment; filename=\"corporates-onboarding-template.csv\"");
		assertThat(csv.getHeaders().getContentType()).hasToString("text/csv");
		assertThat(csv.getBody()).containsExactly(1, 2);

		var xlsx = controller.template("individuals", "xlsx");
		assertThat(xlsx.getHeaders().getContentType()).isEqualTo(BackOfficeBulkOnboardingApiController.XLSX);
	}

	@Test
	@DisplayName("an unknown client type is a 404, an unknown format a 400")
	void refusesUnknowns() {
		assertThatThrownBy(() -> controller.check("banks", file))
				.isInstanceOfSatisfying(ResponseStatusException.class,
						e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
		assertThatThrownBy(() -> controller.template("individuals", "pdf"))
				.isInstanceOfSatisfying(ResponseStatusException.class,
						e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
	}

	@Test
	@DisplayName("check and submit hand the file to the service for the type the path names")
	void delegates() {
		var checked = BulkOnboardingReportDto.builder().responseCode("00").build();
		var submitted = BulkOnboardingReportDto.builder().responseCode("003").build();
		when(service.check(BulkOnboardingType.INDIVIDUALS, file)).thenReturn(checked);
		when(service.submit(BulkOnboardingType.CORPORATES, file)).thenReturn(submitted);

		assertThat(controller.check("individuals", file).getBody()).isSameAs(checked);
		assertThat(controller.submit("corporates", file).getBody()).isSameAs(submitted);
		verify(service).submit(BulkOnboardingType.CORPORATES, file);
	}
}
