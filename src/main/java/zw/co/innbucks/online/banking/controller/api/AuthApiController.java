package zw.co.innbucks.online.banking.controller.api;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.dto.PasswordResetDto;
import zw.co.innbucks.online.banking.service.SecurityService;

import java.util.Map;
import java.util.Objects;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/auth/")
public class AuthApiController {

	final SecurityService securityService;

	@PostMapping(value = "change-password")
	ResponseEntity<PasswordResetDto> changePassword(@RequestBody Map<String, String> request) {

		String password = request.getOrDefault("password", null);
		String token = request.getOrDefault("token", null);

		if (Objects.isNull(password) || Objects.isNull(token)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "password and token fields are required");
		}

		try {
			// Pass the RAW password — changeUserPassword encodes it (single, centralised BCrypt step).
			String response = securityService.changePassword(token, password);

			PasswordResetDto passwordResetDto = PasswordResetDto.builder()
					.message(response)
					.build();

			return ResponseEntity.ok(passwordResetDto);
		} catch (ValidationException e) {
			// The token validated but the linked user could not be resolved — surface a meaningful
			// reset message instead of the misleading "email field is required".
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Reset link is invalid or has expired");
		}
	}

}
