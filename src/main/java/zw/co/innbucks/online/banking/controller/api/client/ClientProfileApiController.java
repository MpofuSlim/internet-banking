package zw.co.innbucks.online.banking.controller.api.client;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import zw.co.innbucks.online.banking.domain.dto.ProfileAccessDto;
import zw.co.innbucks.online.banking.domain.dto.SwitchProfileDto;
import zw.co.innbucks.online.banking.service.ProfileSwitchService;
import zw.co.innbucks.online.banking.service.UserProfileAccessService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.util.List;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

/**
 * The client's own multi-profile surface: which profiles they can act at, and switching between them.
 *
 * Both endpoints are scoped to the CALLER — the user id comes from the principal, never from the request —
 * so there is no profile list to enumerate and no other user's session to switch.
 */
@Slf4j
@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/client/profiles/")
public class ClientProfileApiController {

	private final UserProfileAccessService profileAccessService;
	private final ProfileSwitchService       profileSwitchService;

	/**
	 * The profiles this user can switch into right now (home first). Read live rather than off the
	 * principal: a link granted or suspended mid-session must show up without a re-login.
	 */
	@GetMapping("profiles")
	ResponseEntity<List<ProfileAccessDto>> getProfiles() {

		return ResponseEntity.ok(profileAccessService.getSwitchableProfiles(WebUtil.getUserId()));
	}

	/**
	 * Makes {@code participantId} the session's active profile. The service re-validates the link against the
	 * database on every call, so this is safe to expose even though the UI only ever offers linked profiles.
	 */
	@SneakyThrows
	@PostMapping("switch")
	ResponseEntity<ProfileAccessDto> switchProfile(@Valid @RequestBody SwitchProfileDto request) {

		return ResponseEntity.ok(profileSwitchService.switchProfile(request.getParticipantId()));
	}
}
