package zw.co.innbucks.online.banking.domain.mapper;

import org.mapstruct.AfterMapping;
import org.mapstruct.Builder;
import org.mapstruct.Mapper;
import org.mapstruct.MappingTarget;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.util.StringUtils;
import zw.co.innbucks.core.mapper.BaseMapper;
import zw.co.innbucks.online.banking.domain.dto.ParticipantDto;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.service.ClientAccountService;
import zw.co.innbucks.online.banking.service.impl.UserService;

@Mapper(componentModel = "spring", builder = @Builder(disableBuilder = true))
public abstract class ParticipantMapper extends BaseMapper<ParticipantDto, Participant> {

	@Autowired
	ClientAccountService accountService;

	@Autowired
	UserService userService;

	@AfterMapping
	public void afterMap(@MappingTarget Participant participant) {

		if (!StringUtils.hasText(participant.getId())) {
			participant.setActive(true);
			participant.setTwoFactorAuthEnabled(true);
			participant.setRtgsStpEnabled(true);
		}
	}

	@AfterMapping
	public void afterMap(@MappingTarget ParticipantDto participantDto) {

		participantDto.setNumberOfUsers(userService.getNumberOfUsers(participantDto.getId()));
		participantDto.setNumberOfAccounts(accountService.getNumberOfAccounts(participantDto.getId()));

	}
}
