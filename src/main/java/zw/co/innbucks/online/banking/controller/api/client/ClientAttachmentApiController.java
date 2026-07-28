package zw.co.innbucks.online.banking.controller.api.client;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import zw.co.innbucks.online.banking.domain.dto.AttachmentCompleteResponse;
import zw.co.innbucks.online.banking.domain.dto.AttachmentDto;
import zw.co.innbucks.online.banking.domain.dto.AttachmentSessionRequest;
import zw.co.innbucks.online.banking.domain.dto.AttachmentSessionResponse;
import zw.co.innbucks.online.banking.domain.dto.AttachmentSessionStatusDto;
import zw.co.innbucks.online.banking.domain.enums.OwnerType;
import zw.co.innbucks.online.banking.domain.enums.UploadedRole;
import zw.co.innbucks.online.banking.domain.model.Attachment;
import zw.co.innbucks.online.banking.service.AttachmentService;
import zw.co.innbucks.online.banking.service.attachment.AttachmentAccessLogger;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

@Slf4j
@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/client/attachments")
public class ClientAttachmentApiController {

	private final AttachmentService       service;
	private final AttachmentAccessLogger  accessLogger;

	@PostMapping("/sessions")
	ResponseEntity<AttachmentSessionResponse> createSession(@Valid @RequestBody AttachmentSessionRequest req) {
		return ResponseEntity.status(HttpStatus.CREATED)
				.body(service.createSession(req, UploadedRole.CLIENT));
	}

	@GetMapping("/sessions/{sessionId}")
	ResponseEntity<AttachmentSessionStatusDto> getSession(@PathVariable String sessionId) {
		return ResponseEntity.ok(service.getSessionStatus(sessionId));
	}

	@PutMapping(value = "/sessions/{sessionId}/chunks/{chunkNumber}",
			consumes = MediaType.APPLICATION_OCTET_STREAM_VALUE)
	@SneakyThrows
	ResponseEntity<Void> uploadChunk(@PathVariable String sessionId,
	                                 @PathVariable int chunkNumber,
	                                 jakarta.servlet.http.HttpServletRequest httpRequest) {
		try (InputStream in = httpRequest.getInputStream()) {
			service.writeChunk(sessionId, chunkNumber, in, httpRequest.getContentLengthLong());
		}
		return ResponseEntity.noContent().build();
	}

	@PostMapping("/sessions/{sessionId}/complete")
	ResponseEntity<AttachmentCompleteResponse> completeSession(@PathVariable String sessionId) {
		return ResponseEntity.status(HttpStatus.CREATED).body(service.completeSession(sessionId));
	}

	@DeleteMapping("/sessions/{sessionId}")
	ResponseEntity<Void> cancelSession(@PathVariable String sessionId) {
		service.cancelSession(sessionId);
		return ResponseEntity.noContent().build();
	}

	@GetMapping
	ResponseEntity<List<AttachmentDto>> list(@RequestParam OwnerType ownerType,
	                                         @RequestParam String ownerId) {
		return ResponseEntity.ok(service.listFor(ownerType, ownerId, Optional.of(WebUtil.getParticipantId())));
	}

	@GetMapping("/{attachmentId}/download")
	@SneakyThrows
	ResponseEntity<InputStreamResource> download(@PathVariable String attachmentId,
	                                             @RequestParam(required = false, defaultValue = "false")
	                                             boolean preview,
	                                             HttpServletResponse response) {

		Attachment a = service.getForDownload(attachmentId, Optional.of(WebUtil.getParticipantId()));
		accessLogger.log(a, preview ? AttachmentAccessLogger.Kind.PREVIEW
				: AttachmentAccessLogger.Kind.DOWNLOAD);

		String disposition = preview ? "inline" : "attachment";
		String safeName    = URLEncoder.encode(a.getOriginalFileName(), StandardCharsets.UTF_8)
				.replace("+", "%20");

		HttpHeaders headers = new HttpHeaders();
		headers.add(HttpHeaders.CONTENT_DISPOSITION,
				disposition + "; filename*=UTF-8''" + safeName);
		headers.setContentType(MediaType.parseMediaType(a.getContentType()));
		headers.setContentLength(a.getSizeBytes());

		return ResponseEntity.ok()
				.headers(headers)
				.body(new InputStreamResource(service.openStream(a)));
	}

	@DeleteMapping("/{attachmentId}")
	ResponseEntity<Void> softDelete(@PathVariable String attachmentId) {
		service.softDelete(attachmentId, UploadedRole.CLIENT);
		return ResponseEntity.noContent().build();
	}
}
