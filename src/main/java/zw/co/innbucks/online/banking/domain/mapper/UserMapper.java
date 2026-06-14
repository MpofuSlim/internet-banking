package zw.co.innbucks.online.banking.domain.mapper;

import org.apache.commons.lang.WordUtils;
import org.mapstruct.AfterMapping;
import org.mapstruct.Builder;
import org.mapstruct.Mapper;
import org.mapstruct.MappingTarget;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;
import zw.co.innbucks.core.dto.CredentialDto;
import zw.co.innbucks.core.dto.UserDto;
import zw.co.innbucks.core.mapper.BaseMapper;
import zw.co.innbucks.online.banking.domain.model.Credential;
import zw.co.innbucks.online.banking.domain.model.User;

import java.util.HashSet;

@Mapper(componentModel = "spring", builder = @Builder(disableBuilder = true))
public abstract class UserMapper extends BaseMapper<UserDto, User> {

	@Autowired
	CredentialMapper credentialMapper;

	@AfterMapping
	public void afterMap(@MappingTarget User user) {

		if (!StringUtils.hasText(user.getId())) {
			user.setActive(true);
		}

		if (CollectionUtils.isEmpty(user.getPermissions())) {
			user.setPermissions(new HashSet<>());
		}
	}

	@AfterMapping
	public void afterMap(User user, @MappingTarget UserDto userDto) {

		// outbound userRoles carry role NAMES for display; role edits go through
		// the dedicated roles endpoint with ids, never through this DTO field
		if (!CollectionUtils.isEmpty(user.getRoles())) {
			userDto.setUserRoles(user.getRoles().stream()
					.map(zw.co.innbucks.online.banking.domain.model.Role::getName)
					.sorted()
					.toList());
		}
	}

	@AfterMapping
	public void afterMap(@MappingTarget UserDto userDto) {

		userDto.setInitials(WordUtils.initials(String.format("%s %s", WordUtils.capitalizeFully(userDto.getFirstName()),
				WordUtils.capitalizeFully(userDto.getLastName()))));
	}


	public CredentialDto mapFromDomain(Credential credential) {

		return credentialMapper.mapFromDomain(credential);
	}

	public Credential mapToDomain(CredentialDto credentialDto) {

		return credentialMapper.mapToDomain(credentialDto);
	}

}
