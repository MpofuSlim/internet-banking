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

import java.util.Map;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.dto.IndividualOnboardingDto;
import zw.co.innbucks.online.banking.domain.dto.ParticipantDto;
import zw.co.innbucks.online.banking.domain.dto.StatusUpdateDto;
import zw.co.innbucks.online.banking.domain.dto.UpdateClientDetailsDto;
import zw.co.innbucks.online.banking.domain.enums.Status;
import zw.co.innbucks.online.banking.domain.mapper.ParticipantMapper;
import zw.co.innbucks.online.banking.service.IndividualOnboardingService;
import zw.co.innbucks.online.banking.service.IndividualProfileService;
import zw.co.innbucks.online.banking.service.ParticipantService;
import zw.co.innbucks.online.banking.service.impl.UserService;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

/**
 * Individual (retail) onboarding.
 *
 * <p>Its own endpoint rather than the inherited generic client create: an individual is a profile AND
 * its single user, created together, and the generic path would leave a user-less profile nobody can
 * log into. It also gives the URL something to gate on — the generic create takes the client type in
 * the request body, which no URL rule can see.
 */
@Slf4j
@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/back-office/individual")
public class BackOfficeIndividualApiController {

	private final IndividualOnboardingService onboardingService;
	private final IndividualProfileService    individualProfileService;
	private final ParticipantService          participantService;
	private final UserService                 userService;
	private final ParticipantMapper           mapper;

	@PostMapping
	ResponseEntity<ParticipantDto> onboard(@Valid @RequestBody IndividualOnboardingDto request) {

		var participant = onboardingService.onboardIndividual(request);

		return ResponseEntity.ok(mapper.mapFromDomain(participant));
	}

	/**
	 * Username availability for the onboarding form's inline check.
	 * <p>
	 * The corporate equivalent hangs off {@code /client/{clientId}/user/}, which an individual being created
	 * does not have yet — there is no participant until the form is submitted. Usernames are globally
	 * unique, so nothing is lost by not scoping it. Read-only; no state change, nothing to audit.
	 */
	@GetMapping("/username-available")
	ResponseEntity<Map<String, Boolean>> isUsernameAvailable(@RequestParam String username) {

		return ResponseEntity.ok(Map.of("available", userService.isUsernameAvailable(username)));
	}

	/**
	 * Profile edit. Deliberately NOT the shared {@code /back-office/client/{id}/details} endpoint, which is
	 * gated on CORPORATE_DETAILS_MANAGE: routing individuals through it would mean either handing individual
	 * managers the corporate permission, or widening that rule so an individual manager could edit corporates.
	 * A dedicated endpoint keeps the two permissions honest — hence the type assertion on every call.
	 */
	@PutMapping("/{clientId}/details")
	ResponseEntity<ParticipantDto> updateDetails(@PathVariable String clientId,
	                                             @Valid @RequestBody UpdateClientDetailsDto request) {

		assertIndividual(clientId);

		return ResponseEntity.ok(mapper.mapFromDomain(participantService.updateClientDetails(clientId, request)));
	}

	@PutMapping("/{clientId}/status")
	ResponseEntity<String> updateStatus(@PathVariable String clientId, @RequestBody StatusUpdateDto request) {

		assertIndividual(clientId);
		participantService.changeActiveStatus(clientId, Status.ACTIVE == request.getStatus());

		return ResponseEntity.ok().build();
	}

	/** Sends the individual's single user a fresh set-password link. */
	@PostMapping("/{clientId}/user/{userId}/initiatePasswordReset")
	ResponseEntity<String> initiatePasswordReset(@PathVariable String clientId, @PathVariable String userId) {

		assertIndividual(clientId);
		assertOwnUser(clientId, userId);
		userService.initiatePasswordReset(userId, clientId);

		return ResponseEntity.ok().build();
	}

	@PutMapping("/{clientId}/user/status")
	ResponseEntity<String> updateUserStatus(@PathVariable String clientId, @RequestBody StatusUpdateDto request) {

		assertIndividual(clientId);
		assertOwnUser(clientId, request.getId());
		userService.updateUserStatus(clientId, request);

		return ResponseEntity.ok().build();
	}

	/**
	 * Permanently deletes the whole individual profile — its single login and the participant. An
	 * individual IS its one user, so there is no "delete user" that leaves a usable profile behind. The
	 * service owns validation (individual, no linked accounts, nothing in flight) so a refusal is audited.
	 */
	@DeleteMapping("/{clientId}")
	ResponseEntity<Void> deleteProfile(@PathVariable String clientId) {

		individualProfileService.deleteProfile(clientId);
		return ResponseEntity.noContent().build();
	}

	@SneakyThrows
	private void assertIndividual(String clientId) {

		if (!participantService.isIndividual(clientId)) {
			throw new ValidationException(String.format("Unknown individual id %s", clientId));
		}
	}

	/** Blocks a crafted userId belonging to another client from riding an individual's clientId. */
	@SneakyThrows
	private void assertOwnUser(String clientId, String userId) {

		userService.getClientUser(clientId, userId)
				.orElseThrow(() -> new ValidationException("Unknown user for this individual"));
	}
}
