package zw.co.innbucks.online.banking.controller.api.admin;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import zw.co.innbucks.core.api.AbstractApi;
import zw.co.innbucks.core.dto.UserDto;
import zw.co.innbucks.core.jpa.JpaCrudService;
import zw.co.innbucks.core.mapper.BaseMapper;
import zw.co.innbucks.online.banking.domain.dto.UpdateUserDetailsDto;
import zw.co.innbucks.online.banking.domain.dto.UpdateUserRolesDto;
import zw.co.innbucks.online.banking.domain.dto.StatusUpdateDto;
import zw.co.innbucks.online.banking.domain.mapper.UserMapper;
import zw.co.innbucks.online.banking.domain.model.User;
import zw.co.innbucks.online.banking.service.impl.UserService;
import zw.co.innbucks.online.banking.util.WebUtil;

import java.util.List;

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

	@GetMapping(value = "/all")
	ResponseEntity<List<UserDto>> getUsers() {

		var clientUsers = userService.getClientUsers(WebUtil.getParticipantId());
		return ResponseEntity.ok(mapper.mapFromDomainList(clientUsers));
	}

	@PostMapping(value = "/{userId}/initiatePasswordReset")
	ResponseEntity<String> initiatePasswordReset(@PathVariable String userId) {

		userService.initiatePasswordReset(userId, WebUtil.getParticipantId());
		return ResponseEntity.ok().build();
	}

	@PutMapping(value = "/{userId}/status")
	ResponseEntity<String> updateUserStatus(@PathVariable String userId,
	                                        @RequestBody StatusUpdateDto request) {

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

		var userOptional = userService.get(userId);
		if (userOptional.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found");
		}
		var user = userOptional.get();
		var updatedUser = userService.updateUserDetails(user.getParticipantId(), userId, request);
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
