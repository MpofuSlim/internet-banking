package zw.co.innbucks.web.banking.controller.api;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.util.ObjectUtils;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.web.banking.domain.dto.PasswordResetDto;
import zw.co.innbucks.web.banking.service.SecurityService;

import java.util.Map;
import java.util.Objects;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/auth/")
public class AuthApiController {

	final SecurityService       securityService;
	final BCryptPasswordEncoder bCryptPasswordEncoder;

	@PostMapping(value = "initiate-password-reset")
	ResponseEntity<PasswordResetDto> initiatePasswordReset(@RequestBody Map<String, String> request) {

		String email = request.getOrDefault("email", null);

		if (ObjectUtils.isEmpty(email)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "email field is required");
		}

		String response = securityService.initiatePasswordReset(email);
		PasswordResetDto passwordResetDto = PasswordResetDto.builder()
				.message(response)
				.build();

		return ResponseEntity.ok(passwordResetDto);
	}

	@PostMapping(value = "change-password")
	ResponseEntity<PasswordResetDto> changePassword(@RequestBody Map<String, String> request) {

		String password = request.getOrDefault("password", null);
		String token = request.getOrDefault("token", null);

		if (Objects.isNull(password) || Objects.isNull(token)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "password and token fields are required");
		}

		try {
			String response = securityService.changePassword(token, bCryptPasswordEncoder.encode(password));

			PasswordResetDto passwordResetDto = PasswordResetDto.builder()
					.message(response)
					.build();

			return ResponseEntity.ok(passwordResetDto);
		} catch (ValidationException e) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "email field is required");
		}
	}

}
