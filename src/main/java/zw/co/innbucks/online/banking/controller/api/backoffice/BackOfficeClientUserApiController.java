package zw.co.innbucks.online.banking.controller.api.backoffice;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.util.ObjectUtils;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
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
import zw.co.innbucks.online.banking.domain.dto.UpdateUserPermissionsDto;
import zw.co.innbucks.online.banking.domain.dto.UserRoleMatrix;
import zw.co.innbucks.online.banking.domain.dto.StatusUpdateDto;
import zw.co.innbucks.online.banking.domain.mapper.UserMapper;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.service.impl.UserService;

import java.util.List;
import java.util.Map;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/back-office/client/{clientId}/user")
public class BackOfficeClientUserApiController extends AbstractApi<UserDto, User> {

	protected final UserService userService;
	protected final UserMapper  mapper;


	@GetMapping(value = "/paginated")
	ResponseEntity<DataTableDto<UserDto>> getPaginated(
			@PathVariable String clientId,
			@RequestParam("draw") int draw,
			@RequestParam("start") int start,
			@RequestParam("length") int length,
			@RequestParam(value = "search", required = false) String search) {

		Pageable pageable = PageUtil.toPageable(start, length);

		var usersPage = StringUtils.hasText(search)
				? userService.searchClientUsers(clientId, search, pageable)
				: userService.getClientUsersPaged(clientId, pageable);

		return ResponseEntity.ok(DataTableDto.<UserDto>builder()
				.draw(draw).start(start)
				.recordsTotal(usersPage.getTotalElements())
				.recordsFiltered(usersPage.getTotalElements())
				.data(mapper.mapFromDomainList(usersPage.getContent()))
				.build());
	}

	// Username availability for the create form's inline check. A literal path segment outranks the
	// inherited {id} GET, so this routes here (like /paginated). Usernames are globally unique, so the
	// {clientId} scopes access only, not the check. Read-only — no state change, nothing to audit.
	@GetMapping(value = "/username-available")
	ResponseEntity<Map<String, Boolean>> isUsernameAvailable(@PathVariable String clientId,
	                                                         @RequestParam String username) {

		return ResponseEntity.ok(Map.of("available", userService.isUsernameAvailable(username)));
	}

	@PostMapping(value = "/initiatePasswordReset")
	ResponseEntity<String> initiatePasswordReset(@PathVariable String clientId,
	                                             @RequestBody Map<String, String> request) {

		String userId = request.getOrDefault("userId", null);

		if (ObjectUtils.isEmpty(userId)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "user Id is required");
		}

		userService.initiatePasswordReset(userId, clientId);
		return ResponseEntity.ok().build();
	}

	@PutMapping(value = "/status")
	ResponseEntity<String> updateUserStatus(@PathVariable String clientId,
	                                        @RequestBody StatusUpdateDto request) {

		userService.updateUserStatus(clientId, request);
		return ResponseEntity.ok().build();
	}

	@PutMapping(value = "/{userId}/details")
	ResponseEntity<UserDto> updateUserDetails(@PathVariable String clientId,
	                                          @PathVariable String userId,
	                                          @Valid @RequestBody UpdateUserDetailsDto request) {

		var updatedUser = userService.updateUserDetails(clientId, userId, request);
		return ResponseEntity.ok(mapper.mapFromDomain(updatedUser));
	}

	@PutMapping(value = "/{userId}/permissions")
	ResponseEntity<List<UserRoleMatrix>> updateUserPermissions(@PathVariable String clientId,
	                                                           @PathVariable String userId,
	                                                           @Valid @RequestBody UpdateUserPermissionsDto request) {

		return ResponseEntity.ok(userService.updateUserPermissions(clientId, userId, request));
	}

	// Generic AbstractApi get/put operate on the raw entity id with NO {clientId} scope. Disable
	// them so all access goes through the scoped /{clientId}/user endpoints above; post() stays
	// open — it is the back office user-creation path (corporate-users.js).
	@Override
	public ResponseEntity<UserDto> get(@PathVariable("id") String id) {
		throw new ResponseStatusException(HttpStatus.METHOD_NOT_ALLOWED, "Operation not supported");
	}

	@Override
	public ResponseEntity<UserDto> put(@PathVariable("id") String id, @Valid @RequestBody UserDto api) {
		throw new ResponseStatusException(HttpStatus.METHOD_NOT_ALLOWED, "Operation not supported");
	}

	// Bind the raw route variable {id} (not "userId") or Spring can't resolve the path
	// variable and the call 500s before the guard runs. Use DELETE /{userId}/delete instead.
	@Override
	public void delete(@PathVariable("id") String id) {
		log.warn("Generic delete called for raw id: {}. Not supported; use DELETE /{userId}/delete with clientId.", id);
		throw new ResponseStatusException(HttpStatus.METHOD_NOT_ALLOWED, "Operation not supported");
	}

	@DeleteMapping(value = "/{userId}/delete")
	ResponseEntity<Void> deleteUser(@PathVariable String clientId,
	                                @PathVariable String userId) {

		userService.deleteUser(clientId, userId);
		return ResponseEntity.noContent().build();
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
