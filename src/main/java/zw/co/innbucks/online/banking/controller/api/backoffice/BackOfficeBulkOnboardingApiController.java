package zw.co.innbucks.online.banking.controller.api.backoffice;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import zw.co.innbucks.online.banking.domain.dto.bulk.BulkOnboardingReportDto;
import zw.co.innbucks.online.banking.domain.enums.BulkOnboardingType;
import zw.co.innbucks.online.banking.service.BulkOnboardingService;

import java.util.Locale;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

/**
 * Onboarding clients from a file: download the template, check a file, submit it. {clientType} is
 * {@code individuals} or {@code corporates}.
 *
 * <p>Every call here is an onboarding capture, gated in {@code SecurityConfig} on ONBOARDING_INITIATE
 * like the single captures. A submitted file is decided in the Client approvals queue like any other
 * request — this controller has no approve endpoint of its own.
 */
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/back-office/onboarding/bulk")
public class BackOfficeBulkOnboardingApiController {

	static final MediaType XLSX =
			MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

	private final BulkOnboardingService service;

	@GetMapping("/{clientType}/template")
	ResponseEntity<byte[]> template(@PathVariable String clientType,
	                                @RequestParam(value = "format", defaultValue = "xlsx") String format) {

		var type = type(clientType);
		var wanted = format.trim().toLowerCase(Locale.ROOT);
		if (!wanted.equals("csv") && !wanted.equals("xlsx")) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "format must be csv or xlsx");
		}
		var fileName = String.format("%s-onboarding-template.%s", type.path(), wanted);
		return ResponseEntity.ok()
				.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + fileName + "\"")
				.contentType(wanted.equals("csv") ? new MediaType("text", "csv") : XLSX)
				.body(service.template(type, wanted));
	}

	/** Reads and checks the file, row by row, without saving or sending anything. */
	@PostMapping(value = "/{clientType}/check", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	ResponseEntity<BulkOnboardingReportDto> check(@PathVariable String clientType,
	                                              @RequestParam("file") MultipartFile file) {

		return ResponseEntity.ok(service.check(type(clientType), file));
	}

	/** Checks the file again and, if every row is fine, submits it as one request for approval. */
	@PostMapping(value = "/{clientType}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	ResponseEntity<BulkOnboardingReportDto> submit(@PathVariable String clientType,
	                                               @RequestParam("file") MultipartFile file) {

		return ResponseEntity.ok(service.submit(type(clientType), file));
	}

	private static BulkOnboardingType type(String clientType) {
		return BulkOnboardingType.fromPath(clientType).orElseThrow(() ->
				new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown client type: use individuals or corporates"));
	}
}
