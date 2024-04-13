package zw.co.innbucks.web.banking.util;

import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import zw.co.innbucks.core.dto.TransactionDto;
import zw.co.innbucks.core.dto.console.enums.LoanStatus;
import zw.co.innbucks.core.dto.enums.ExtendedTypeDto;
import zw.co.innbucks.core.dto.enums.MessageType;
import zw.co.innbucks.core.dto.enums.PaymentTypeDto;
import zw.co.innbucks.core.dto.enums.TransactionTypeDto;
import zw.co.innbucks.core.util.TransactionUtil;
import zw.co.innbucks.web.banking.domain.model.Permission;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
public class ServiceUtils {

	private ServiceUtils() {

	}

	public static TransactionDto getAccountInquiryRequest(String account, String msisdn) {

		return TransactionDto.builder()
				.sourceAccount(account)
				.msisdn(msisdn)
				.paymentType(PaymentTypeDto.ACCOUNT)
				.messageType(MessageType.REQUEST)
				.reference(TransactionUtil.getStan())
				.transactionType(TransactionTypeDto.ACCOUNT_ENQUIRY)
				.additionalData(new HashMap<>())
				.build();
	}

	public static List<SimpleGrantedAuthority> getAuthorities(Set<Permission> permissions) {

		var permissionList = permissions.stream().map(p -> p.getName().name()).collect(Collectors.toList());
		return getGrantedAuthorities(permissionList);
	}

	private static List<SimpleGrantedAuthority> getGrantedAuthorities(List<String> permissions) {

		List<SimpleGrantedAuthority> authorities = new ArrayList<>();
		for (String permission : permissions) {
			authorities.add(new SimpleGrantedAuthority(permission));
		}
		return authorities;
	}
}
