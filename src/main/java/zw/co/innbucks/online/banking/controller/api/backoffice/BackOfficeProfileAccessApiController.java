package zw.co.innbucks.online.banking.controller.api.backoffice;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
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
import zw.co.innbucks.online.banking.domain.dto.ProfileAccessDto;
import zw.co.innbucks.online.banking.domain.dto.GrantProfileAccessDto;
import zw.co.innbucks.online.banking.domain.dto.DuplicateUserDto;
import zw.co.innbucks.online.banking.domain.dto.ProfileAccessStatusDto;
import zw.co.innbucks.online.banking.domain.dto.LinkableProfileDto;
import zw.co.innbucks.online.banking.domain.dto.UpdateUserPermissionsDto;
import zw.co.innbucks.online.banking.service.UserProfileAccessService;

import java.util.HashSet;
import java.util.List;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

/**
 * Back office grants, changes, suspends and removes a user's access to additional profiles — the
 * "activate multi-profile access on an existing profile" surface. Nobody is re-onboarded.
 *
 * Access is gated in SecurityConfig on PROFILE_ACCESS_VIEW (reads) / PROFILE_ACCESS_MANAGE (writes),
 * and every operation re-checks the feature flag in the service, so a disabled feature refuses the call
 * rather than merely hiding the button.
 */
@Slf4j
@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/back-office/client/{clientId}/user/{userId}/profile-access")
public class BackOfficeProfileAccessApiController {

	private final UserProfileAccessService profileAccessService;

	/** Default profile + every link, including suspended ones — the Profile Access card. */
	@GetMapping
	ResponseEntity<List<ProfileAccessDto>> getProfileAccess(@PathVariable String clientId,
	                                                      @PathVariable String userId) {

		return ResponseEntity.ok(profileAccessService.getProfileAccess(userId));
	}

	/**
	 * Users at the prospective profile who share this user's email or mobile — almost always the separate
	 * per-profile login this feature retires. Shown as a warning in the link modal; nothing is auto-merged.
	 */
	@GetMapping("/duplicates")
	ResponseEntity<List<DuplicateUserDto>> findDuplicates(@PathVariable String clientId,
	                                                      @PathVariable String userId,
	                                                      @RequestParam String participantId) {

		return ResponseEntity.ok(profileAccessService.findPossibleDuplicateUsers(userId, participantId));
	}

	/** The profiles still available to grant — active, non-back-office, not home, not already linked. */
	@GetMapping("/linkable-profiles")
	ResponseEntity<List<LinkableProfileDto>> getLinkableProfiles(@PathVariable String clientId,
	                                                              @PathVariable String userId) {

		return ResponseEntity.ok(profileAccessService.getLinkableProfiles(userId));
	}

	@SneakyThrows
	@PostMapping
	ResponseEntity<ProfileAccessDto> link(@PathVariable String clientId,
	                                    @PathVariable String userId,
	                                    @Valid @RequestBody GrantProfileAccessDto request) {

		return ResponseEntity.ok(profileAccessService.grantAccess(userId, request.getParticipantId(),
				new HashSet<>(request.getPermissions())));
	}

	/** Changes the mandate at ONE linked profile. The user's home mandate is edited on the page above. */
	@SneakyThrows
	@PutMapping("/{linkId}/permissions")
	ResponseEntity<ProfileAccessDto> updatePermissions(@PathVariable String clientId,
	                                                 @PathVariable String userId,
	                                                 @PathVariable String linkId,
	                                                 @Valid @RequestBody UpdateUserPermissionsDto request) {

		return ResponseEntity.ok(profileAccessService.updateAccess(userId, linkId,
				new HashSet<>(request.getPermissions())));
	}

	/** Suspend or restore access without losing the record that it once existed. */
	@SneakyThrows
	@PutMapping("/{linkId}/status")
	ResponseEntity<ProfileAccessDto> updateStatus(@PathVariable String clientId,
	                                            @PathVariable String userId,
	                                            @PathVariable String linkId,
	                                            @RequestBody ProfileAccessStatusDto request) {

		return ResponseEntity.ok(profileAccessService.setAccessActive(userId, linkId, request.isActive()));
	}

	@SneakyThrows
	@DeleteMapping("/{linkId}")
	ResponseEntity<Void> unlink(@PathVariable String clientId,
	                            @PathVariable String userId,
	                            @PathVariable String linkId) {

		profileAccessService.revokeAccess(userId, linkId);
		return ResponseEntity.ok().build();
	}
}
