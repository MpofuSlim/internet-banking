package zw.co.innbucks.online.banking.controller.api.admin;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import zw.co.innbucks.core.api.AbstractApi;
import zw.co.innbucks.core.dto.DataTableDto;
import zw.co.innbucks.core.dto.UserDto;
import zw.co.innbucks.core.jpa.JpaCrudService;
import zw.co.innbucks.core.mapper.BaseMapper;
import zw.co.innbucks.core.util.PageUtil;
import zw.co.innbucks.online.banking.domain.dto.UpdateUserDetailsDto;
import zw.co.innbucks.online.banking.domain.dto.UpdateUserRolesDto;
import zw.co.innbucks.online.banking.domain.dto.StatusUpdateDto;
import zw.co.innbucks.online.banking.domain.mapper.UserMapper;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.service.impl.UserService;
import zw.co.innbucks.online.banking.util.WebUtil;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/admin/user")
public class AdminUserApiController extends AbstractApi<UserDto, User> {

	protected final UserService userService;
	protected final UserMapper  mapper;

	@Override
	public ResponseEntity<UserDto> post(UserDto userDto) {

		userDto.setParticipantId(WebUtil.getParticipantId());
		return super.post(userDto);
	}

	// The generic AbstractApi get/put/delete operate on the raw entity id with NO tenant scope.
	// Disable them so all access goes through the participant-scoped endpoints in this controller;
	// left open, an admin could read/edit/delete a user in a different participant by raw id.
	@Override
	public ResponseEntity<UserDto> get(@PathVariable("id") String id) {
		throw methodNotAllowed();
	}

	@Override
	public ResponseEntity<UserDto> put(@PathVariable("id") String id, @Valid @RequestBody UserDto api) {
		throw methodNotAllowed();
	}

	@Override
	public void delete(@PathVariable("id") String id) {
		throw methodNotAllowed();
	}

	private ResponseStatusException methodNotAllowed() {
		return new ResponseStatusException(HttpStatus.METHOD_NOT_ALLOWED, "Operation not supported");
	}

	@GetMapping(value = "/paginated")
	ResponseEntity<DataTableDto<UserDto>> getUsers(
			@RequestParam("draw") int draw,
			@RequestParam("start") int start,
			@RequestParam("length") int length,
			@RequestParam(value = "search", required = false) String search) {

		String participantId = WebUtil.getParticipantId();
		Pageable pageable = PageUtil.toPageable(start, length);

		Page<User> usersPage = StringUtils.hasText(search)
				? userService.searchClientUsers(participantId, search, pageable)
				: userService.getClientUsersPaged(participantId, pageable);

		return ResponseEntity.ok(DataTableDto.<UserDto>builder()
				.draw(draw).start(start)
				.recordsTotal(usersPage.getTotalElements())
				.recordsFiltered(usersPage.getTotalElements())
				.data(mapper.mapFromDomainList(usersPage.getContent()))
				.build());
	}

	@PostMapping(value = "/{userId}/initiatePasswordReset")
	ResponseEntity<String> initiatePasswordReset(@PathVariable String userId) {

		userService.initiatePasswordReset(userId, WebUtil.getParticipantId());
		return ResponseEntity.ok().build();
	}

	@PutMapping(value = "/{userId}/status")
	ResponseEntity<String> updateUserStatus(@PathVariable String userId,
	                                        @RequestBody StatusUpdateDto request) {

		// The {userId} path variable is the source of truth — the request body's id was being used
		// instead, so a body/path mismatch silently acted on the wrong user (still participant-scoped,
		// but the wrong target). Bind the path id onto the request before delegating.
		request.setId(userId);
		userService.updateUserStatus(WebUtil.getParticipantId(), request);
		return ResponseEntity.ok().build();
	}

	@PutMapping(value = "/{userId}/roles")
	ResponseEntity<UserDto> updateUserRoles(@PathVariable String userId,
	                                        @Valid @RequestBody UpdateUserRolesDto request) {

		var updatedUser = userService.updateUserRoles(WebUtil.getParticipantId(), userId, request.getRoleIds());
		return ResponseEntity.ok(mapper.mapFromDomain(updatedUser));
	}

	@PutMapping(value = "/{userId}/details")
	ResponseEntity<UserDto> updateUserDetails(@PathVariable String userId,
	                                          @Valid @RequestBody UpdateUserDetailsDto request) {

		// Scope to the CALLER's participant — never the victim's. The service 404s via
		// findFirstByParticipantIdAndId when the user isn't in the caller's participant, so an
		// admin of participant A can no longer edit the email/msisdn (2FA & reset delivery) of a
		// user in participant B. Deriving participantId from the fetched user made the guard a
		// tautology (IDOR / account-takeover vector).
		var updatedUser = userService.updateUserDetails(WebUtil.getParticipantId(), userId, request);
		return ResponseEntity.ok(mapper.mapFromDomain(updatedUser));
	}

	@Override
	protected JpaCrudService<User> getService() {

		return userService;
	}

	@Override
	protected BaseMapper<UserDto, User> getMapper() {

		return mapper;
	}

}
