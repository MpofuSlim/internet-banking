package zw.co.innbucks.online.banking.domain.mapper;

import org.apache.commons.lang.WordUtils;
import org.mapstruct.AfterMapping;
import org.mapstruct.Builder;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;
import org.springframework.util.StringUtils;
import zw.co.innbucks.core.dto.AccountDetailsDto;
import zw.co.innbucks.core.mapper.BaseMapper;
import zw.co.innbucks.core.util.Util;
import zw.co.innbucks.online.banking.domain.dto.ClientAccountDto;
import zw.co.innbucks.online.banking.domain.enums.AccountStatus;
import zw.co.innbucks.online.banking.domain.model.ClientAccount;

import java.util.List;

import static zw.co.innbucks.core.util.Util.isMsisdn;
import static zw.co.innbucks.core.util.Util.maskAccountNumber;

@Mapper(componentModel = "spring", builder = @Builder(disableBuilder = true))
public abstract class ClientAccountMapper extends BaseMapper<ClientAccountDto, ClientAccount> {

	@Mapping(source = "type", target = "accountType")
	@Mapping(source = "dateOpened", target = "accountOpenedDate")
	public abstract ClientAccountDto mapFromDomain(AccountDetailsDto accountDetailsDto);

	@AfterMapping
	public void afterMap(@MappingTarget ClientAccountDto clientAccountDto, AccountDetailsDto accountDetailsDto) {

		var sb = new StringBuilder();
		if (StringUtils.hasText(accountDetailsDto.getFirstName())) {
			sb.append(accountDetailsDto.getFirstName()).append(" ");
		}

		if (StringUtils.hasText(accountDetailsDto.getLastName())) {
			sb.append(accountDetailsDto.getLastName());
		}

		clientAccountDto.setName(WordUtils.capitalizeFully(sb.toString()));

		if (!StringUtils.hasText(clientAccountDto.getMask()) && StringUtils.hasText(accountDetailsDto.getAccountNumber())) {
			clientAccountDto.setMask(maskAccountNumber(clientAccountDto.getAccountNumber(), '*'));
		}

		if (StringUtils.hasText(accountDetailsDto.getStatus())) {
			var optionalStatus = AccountStatus.fromDescription(accountDetailsDto.getStatus());
			optionalStatus.ifPresent(clientAccountDto::setAccountStatus);
		}
	}

	@AfterMapping
	public void afterMap(@MappingTarget ClientAccount clientAccount, ClientAccountDto clientAccountDto) {

		if (!StringUtils.hasText(clientAccount.getMask())) {

			if ("WALLET".equalsIgnoreCase(clientAccountDto.getAccountType())
					&& StringUtils.hasText(clientAccountDto.getMobileNumber())
					&& isMsisdn(clientAccountDto.getMobileNumber())) {
				clientAccount.setMask(maskAccountNumber(clientAccountDto.getMobileNumber(), '*'));
			} else if (StringUtils.hasText(clientAccountDto.getAccountNumber())) {
				clientAccount.setMask(maskAccountNumber(clientAccountDto.getAccountNumber(), '*'));
			}
		}

		if (StringUtils.hasText(clientAccount.getMobileNumber()) && !Util.isMsisdn(clientAccount.getMobileNumber())) {
			clientAccount.setMobileNumber(null);
		}

		clientAccount.setParticipantId(clientAccountDto.getClientId());
	}

	@AfterMapping
	public void afterMap(@MappingTarget ClientAccountDto clientAccountDto, ClientAccount clientAccount) {
		clientAccountDto.setClientId(clientAccount.getParticipantId());
	}

	@AfterMapping
	public void afterMap(@MappingTarget List<ClientAccountDto> clientAccounts) {

		clientAccounts.sort((accountOne, accountTwo) -> {

			if (accountOne.isDefaultAccount() && !accountTwo.isDefaultAccount()) {
				return -1;
			} else if (!accountOne.isDefaultAccount() && accountTwo.isDefaultAccount()) {
				return 1;
			} else {
				return 0;
			}
		});
	}
}
