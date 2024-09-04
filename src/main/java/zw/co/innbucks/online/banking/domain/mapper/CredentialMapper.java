package zw.co.innbucks.online.banking.domain.mapper;

import org.mapstruct.AfterMapping;
import org.mapstruct.Builder;
import org.mapstruct.Mapper;
import org.mapstruct.MappingTarget;
import org.springframework.util.StringUtils;
import zw.co.innbucks.core.dto.CredentialDto;
import zw.co.innbucks.core.mapper.BaseMapper;
import zw.co.innbucks.online.banking.domain.model.Credential;

@Mapper(componentModel = "spring", builder = @Builder(disableBuilder = true))
public abstract class CredentialMapper extends BaseMapper<CredentialDto, Credential> {

	@AfterMapping
	public void afterMap(@MappingTarget CredentialDto credentialDto) {

		credentialDto.setPassword(null);
	}

	@AfterMapping
	public void afterMap(@MappingTarget Credential credential) {

		if (!StringUtils.hasText(credential.getId())) {
			credential.setActive(true);
		}

	}

}
