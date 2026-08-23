package zw.co.innbucks.online.banking.support;

import org.springframework.security.core.authority.SimpleGrantedAuthority;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.online.banking.domain.dto.AccountInquiryResponseDto;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.StandingOrderDto;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.ActionStatus;
import zw.co.innbucks.online.banking.domain.enums.ApprovalStatus;
import zw.co.innbucks.online.banking.domain.enums.AuthType;
import zw.co.innbucks.online.banking.domain.enums.BeneficiaryStatus;
import zw.co.innbucks.online.banking.domain.enums.BeneficiaryType;
import zw.co.innbucks.online.banking.domain.enums.DebitMode;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.RecurringFrequency;
import zw.co.innbucks.online.banking.domain.enums.StandingOrderStatus;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.enums.TokenDeliveryChannel;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.enums.TranType;
import zw.co.innbucks.online.banking.domain.model.AuthenticatedUser;
import zw.co.innbucks.online.banking.domain.model.Batch;
import zw.co.innbucks.online.banking.domain.model.Beneficiary;
import zw.co.innbucks.online.banking.domain.model.ClientAccount;
import zw.co.innbucks.online.banking.domain.model.Participant;
import zw.co.innbucks.online.banking.domain.model.Permission;
import zw.co.innbucks.online.banking.domain.model.QueuedAction;
import zw.co.innbucks.online.banking.domain.model.StandingOrder;
import zw.co.innbucks.online.banking.domain.model.Transaction;
import zw.co.innbucks.online.banking.domain.model.User;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Builders for common domain entities used across unit tests. Keep fixtures
 * permissive — individual tests should override specific fields they assert on.
 */
public final class TestFixtures {

	public static final String CLIENT_ID       = "client-abc";
	public static final String PARTICIPANT_ID  = "participant-xyz";
	public static final String USER_ID         = "user-123";

	private TestFixtures() {
	}

	public static AuthenticatedUser authenticatedUser() {
		return AuthenticatedUser.builder()
				.id(USER_ID)
				.username("jsmith")
				.firstName("John")
				.lastName("Smith")
				.email("john.smith@example.com")
				.msisdn("263771234567")
				.participantId(PARTICIPANT_ID)
				.participantName("Acme Corp")
				// A non-switched session's home is its own profile; several gates now read home rather than
				// the active profile, so the default principal must carry it.
				.homeParticipantId(PARTICIPANT_ID)
				.isEnabled(true)
				.isAccountNonLocked(true)
				.isAccountNonExpired(true)
				.isCredentialsNonExpired(true)
				.isTwoFactorAuthEnabled(true)
				.isTermsAccepted(true)
				.authorities(Arrays.asList(
						new SimpleGrantedAuthority(SystemPermission.ROLE_CLIENT.name()),
						new SimpleGrantedAuthority(SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION.name())
				))
				.preferedTokenDeliveryChannel(TokenDeliveryChannel.EMAIL)
				.build();
	}

	public static User user() {
		User user = User.builder()
				.firstName("John")
				.lastName("Smith")
				.email("john.smith@example.com")
				.msisdn("263771234567")
				.active(true)
				.participantId(PARTICIPANT_ID)
				.termsAccepted(true)
				.twoFactorAuthEnabled(true)
				.preferedTokenDeliveryChannel(TokenDeliveryChannel.EMAIL)
				.build();
		user.setId(USER_ID);
		return user;
	}

	public static Permission permission(SystemPermission name) {
		Permission p = Permission.builder().name(name).description(name.name()).build();
		p.setId(UUID.randomUUID().toString());
		return p;
	}

	public static Transaction transferTransaction() {
		Transaction tx = Transaction.builder()
				.type(TranType.TRANSFER)
				.extendedType(ExtendedType.INTERNAL)
				.status(TranStatus.INITIATED)
				.amount(BigDecimal.valueOf(100))
				.currency(Currency.ZWG)
				.clientId(CLIENT_ID)
				.debitMode(DebitMode.INDIVIDUAL)
				.sourceAccount("1000000001")
				.beneficiaryAccount("2000000002")
				.beneficiaryName("Jane Doe")
				.narration("Test transfer")
				.initiatedBy(USER_ID)
				.initiatorName("John Smith")
				.build();
		tx.setId(UUID.randomUUID().toString());
		return tx;
	}

	public static Batch batch() {
		Batch batch = Batch.builder()
				.clientId(CLIENT_ID)
				.currency(Currency.ZWG)
				.status(TranStatus.INITIATED)
				.debitMode(DebitMode.BULK)
				.sourceAccount("1000000001")
				.initiatedBy(USER_ID)
				.initiatorName("John Smith")
				.reference("BATCH-REF")
				.build();
		batch.setId(UUID.randomUUID().toString());
		return batch;
	}

	public static Beneficiary internalBeneficiary() {
		Beneficiary b = Beneficiary.builder()
				.clientId(CLIENT_ID)
				.name("Jane Doe")
				.type(BeneficiaryType.INTERNAL_TRANSFER)
				.accountNumber("2000000002")
				.accountName("Jane Doe")
				.currency(Currency.ZWG)
				.status(BeneficiaryStatus.ACTIVE)
				.initiatedBy(USER_ID)
				.initiatorName("John Smith")
				.usageCount(0)
				.build();
		b.setId(UUID.randomUUID().toString());
		return b;
	}

	public static Beneficiary rtgsBeneficiary() {
		Beneficiary b = Beneficiary.builder()
				.clientId(CLIENT_ID)
				.name("Acme Supplier")
				.type(BeneficiaryType.RTGS_TRANSFER)
				.accountNumber("30001122334455")
				.accountName("Acme Supplier Ltd")
				.currency(Currency.ZWG)
				.bankId("bank-001")
				.bankName("Standard Bank")
				.swiftCode("SBZAZWHX")
				.status(BeneficiaryStatus.ACTIVE)
				.initiatedBy(USER_ID)
				.initiatorName("John Smith")
				.usageCount(0)
				.build();
		b.setId(UUID.randomUUID().toString());
		return b;
	}

	public static ClientAccount clientAccount(String accountNumber, Currency currency) {
		ClientAccount account = ClientAccount.builder()
				.name("Main Account")
				.accountNumber(accountNumber)
				.currency(currency)
				.participantId(PARTICIPANT_ID)
				.accountType("CURRENT")
				.build();
		account.setId(UUID.randomUUID().toString());
		return account;
	}

	// A week out lands on the same weekday as today, so on a Sat/Sun run the start date
	// would trip the service's no-weekends guard. Roll forward to the next weekday to keep
	// the fixture valid on every day of the week. Also skip the 29th-31st: the monthly
	// advance chains plusMonths from the previous date, so a month-end start clamps through
	// short months (Aug 31 -> Sep 30 -> Oct 30) and flat plusMonths(n) expectations in tests
	// go off by a day depending on the run date.
	private static LocalDate validStartDate() {
		LocalDate start = LocalDate.now().plusDays(7);
		while (start.getDayOfWeek() == DayOfWeek.SATURDAY || start.getDayOfWeek() == DayOfWeek.SUNDAY
				|| start.getDayOfMonth() > 28) {
			start = start.plusDays(1);
		}
		return start;
	}

	public static StandingOrder standingOrder(StandingOrderStatus status) {
		LocalDate start = validStartDate();
		StandingOrder order = StandingOrder.builder()
				.clientId(PARTICIPANT_ID)
				.frequency(RecurringFrequency.MONTHLY)
				.startDate(start)
				.totalOccurrences(12)
				.completedOccurrences(0)
				.nextExecutionDate(start)
				.nextMonthlyDate(start)
				.executionDay(Math.min(start.getDayOfMonth(), 28))
				.requireAuthPerExecution(false)
				.currentRetryCount(0)
				.consecutiveFailures(0)
				.status(status)
				.extendedType(ExtendedType.INTERNAL)
				.amount(BigDecimal.valueOf(100))
				.currency(Currency.ZWG)
				.sourceAccount("0100140914401")
				.sourceAccountId("source-account-id")
				.sourceAccountName("Main Account")
				.beneficiaryAccount("0100201221601")
				.beneficiaryName("Jane Doe")
				.narration("Monthly rent")
				.initiatedBy(USER_ID)
				.initiatorName("John Smith")
				.approvedBy(new ArrayList<>())
				.rejectedBy(new ArrayList<>())
				.build();
		order.setId(UUID.randomUUID().toString());
		return order;
	}

	public static StandingOrderDto standingOrderDto() {
		LocalDate start = validStartDate();
		StandingOrderDto dto = new StandingOrderDto();
		dto.setFrequency(RecurringFrequency.MONTHLY);
		dto.setStartDate(start);
		dto.setTotalOccurrences(12);
		dto.setExtendedType(ExtendedType.INTERNAL);
		dto.setAmount(BigDecimal.valueOf(100));
		dto.setSourceAccountId("source-account-id");
		dto.setBeneficiaryAccount("0100201221601");
		dto.setBeneficiaryName("Jane Doe");
		dto.setNarration("Monthly rent");
		return dto;
	}

	public static List<ClientAccount> clientAccounts() {
		return Arrays.asList(
				clientAccount("1000000001", Currency.ZWG),
				clientAccount("1000000002", Currency.USD)
		);
	}

	public static Set<Permission> permissionSet(SystemPermission... perms) {
		return java.util.Arrays.stream(perms)
				.map(TestFixtures::permission)
				.collect(java.util.stream.Collectors.toSet());
	}

	public static Participant participant(AuthType authType) {
		Participant p = Participant.builder()
				.name("Acme Corp")
				.authType(authType)
				.twoFactorAuthEnabled(true)
				.build();
		p.setId(PARTICIPANT_ID);
		return p;
	}

	public static QueuedAction queuedAction(Action action, AuthType authType, String createdBy) {
		QueuedAction qa = QueuedAction.builder()
				.action(action)
				.status(ActionStatus.PENDING)
				.createdBy(createdBy)
				.clientId(PARTICIPANT_ID)
				.resourceId("res-1")
				.authType(authType)
				.twoFactorAuthEnabled(true)
				.actionEvents(new ArrayList<>())
				.build();
		qa.setId("action-1");
		return qa;
	}

	public static AccountInquiryResponseDto accountInquiry(String responseCode) {
		AccountInquiryResponseDto dto = new AccountInquiryResponseDto();
		dto.setResponseCode(responseCode);
		dto.setAccountNumber("2000000002");
		dto.setFirstName("Jane");
		dto.setLastName("Doe");
		return dto;
	}

	public static ActionApprovalRequest approvalRequest(String actionId, ApprovalStatus status) {
		return ActionApprovalRequest.builder()
				.actionId(actionId)
				.reference("REF001")
				.token("123456")
				.status(status)
				.build();
	}

	/**
	 * Mockito {@link org.mockito.stubbing.Answer} that assigns a generated id to any
	 * entity passed through {@code saveAndFlush} if it doesn't already have one.
	 * Mirrors the UUID generator's behaviour in production.
	 */
	public static <T extends zw.co.innbucks.core.jpa.AbstractEntity> org.mockito.stubbing.Answer<T> assignIdOnSave(String generatedId) {
		return invocation -> {
			T entity = invocation.getArgument(0);
			if (entity.getId() == null) entity.setId(generatedId);
			return entity;
		};
	}

	// Convenience constants so tests can reference AuthType without importing
	public static final AuthType SIMPLE_AUTH   = AuthType.SIMPLE;
	public static final AuthType BASIC_AUTH    = AuthType.BASIC;
	public static final AuthType EXTENDED_AUTH = AuthType.EXTENDED;
}
