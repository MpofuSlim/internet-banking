package zw.co.innbucks.online.banking.controller.api;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.dto.ChangePasswordDto;
import zw.co.innbucks.online.banking.domain.model.AuthenticatedUser;
import zw.co.innbucks.online.banking.service.impl.UserService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.util.Map;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/user")
public class UserApiController {

	private final UserService userService;

	@PostMapping("/acceptTerms")
	ResponseEntity<Object> acceptTerms() {

		userService.acceptTerms(WebUtil.getParticipantId(), WebUtil.getUserId());
		return ResponseEntity.ok().build();
	}

	@PostMapping("/change-password")
	public ResponseEntity<Map<String, String>> changePassword(
			@Valid @RequestBody ChangePasswordDto dto) throws ValidationException {

		// Validate passwords match
		if (!dto.getNewPassword().equals(dto.getConfirmPassword())) {
			throw new ValidationException("New password and confirmation do not match.");
		}

		// Get authenticated user
		var authentication = SecurityContextHolder.getContext().getAuthentication();
		AuthenticatedUser authenticatedUser = (AuthenticatedUser) authentication.getPrincipal();

		userService.changePasswordForAuthenticatedUser(
				authenticatedUser.getId(),
				dto.getCurrentPassword(),
				dto.getNewPassword()
		);

		return ResponseEntity.ok(Map.of(
				"message", "Password changed successfully."
		));
	}
}
