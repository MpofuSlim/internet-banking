package zw.co.innbucks.online.banking.util;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import zw.co.innbucks.core.dto.TransactionDto;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.enums.Action;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.SafType;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.enums.StpMessageActionType;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.enums.TranType;
import zw.co.innbucks.online.banking.domain.model.Permission;
import zw.co.innbucks.online.banking.domain.model.Role;
import zw.co.innbucks.online.banking.domain.model.SafTransaction;
import zw.co.innbucks.online.banking.domain.model.StpMessageActionRequest;
import zw.co.innbucks.online.banking.domain.model.Transaction;
import zw.co.innbucks.online.banking.support.MockSecurityContext;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ServiceUtilsTest {

	@AfterEach
	void tearDown() {
		MockSecurityContext.clear();
	}

	@Nested
	@DisplayName("getAuthorities()")
	class GetAuthorities {

		@Test
		void mapsPermissionSetToGrantedAuthorities() {
			Set<Permission> perms = TestFixtures.permissionSet(
					SystemPermission.ROLE_CLIENT,
					SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION);

			List<SimpleGrantedAuthority> authorities = ServiceUtils.getAuthorities(perms);

			assertThat(authorities).extracting(SimpleGrantedAuthority::getAuthority)
					.containsExactlyInAnyOrder(
							SystemPermission.ROLE_CLIENT.name(),
							SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION.name());
		}

		@Test
		void unionsDirectPermissionsWithRolePermissions() {
			Set<Permission> direct = TestFixtures.permissionSet(SystemPermission.ROLE_ADMIN);
			Role role = Role.builder()
					.name("Teller")
					.permissions(TestFixtures.permissionSet(
							SystemPermission.BATCH_VIEW, SystemPermission.BATCH_INITIATE))
					.build();

			List<SimpleGrantedAuthority> authorities = ServiceUtils.getAuthorities(direct, Set.of(role));

			assertThat(authorities).extracting(SimpleGrantedAuthority::getAuthority)
					.containsExactlyInAnyOrder("ROLE_ADMIN", "BATCH_VIEW", "BATCH_INITIATE");
		}

		@Test
		void dedupesPermissionGrantedBySeveralRoles() {
			Role teller = Role.builder().name("Teller")
					.permissions(TestFixtures.permissionSet(SystemPermission.BATCH_VIEW)).build();
			teller.setId("role-1");
			Role auditor = Role.builder().name("Auditor")
					.permissions(TestFixtures.permissionSet(SystemPermission.BATCH_VIEW)).build();
			auditor.setId("role-2");

			List<SimpleGrantedAuthority> authorities = ServiceUtils.getAuthorities(Set.of(), Set.of(teller, auditor));

			assertThat(authorities).extracting(SimpleGrantedAuthority::getAuthority)
					.containsExactly("BATCH_VIEW");
		}

		@Test
		void toleratesNullPermissionsAndRoles() {
			assertThat(ServiceUtils.getAuthorities(null, null)).isEmpty();
		}
	}

	@Nested
	@DisplayName("getPermissionDisplayText()")
	class PermissionDisplay {

		@Test
		void stripsClientPrefixAndHumanises() {
			assertThat(ServiceUtils.getPermissionDisplayText(SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION))
					.isEqualTo("Initiate Transaction");
		}

		@Test
		void stripsBackOfficePrefix() {
			assertThat(ServiceUtils.getPermissionDisplayText(SystemPermission.ROLE_BACK_OFFICE_ADMIN))
					.isEqualTo("Admin");
		}

		@Test
		void nullReturnsEmpty() {
			assertThat(ServiceUtils.getPermissionDisplayText(null)).isEmpty();
		}
	}

	@Nested
	@DisplayName("calculatePercentage()")
	class Percentage {

		@Test
		void regularFraction() {
			assertThat(ServiceUtils.calculatePercentage(25, 200)).isEqualTo("12.50%");
		}

		@Test
		void zeroWholeReturnsZero() {
			assertThat(ServiceUtils.calculatePercentage(5, 0)).isEqualTo("0.00%");
		}

		@Test
		void zeroPartReturnsZero() {
			assertThat(ServiceUtils.calculatePercentage(0, 100)).isEqualTo("0.00%");
		}

		@Test
		void hundredPercent() {
			assertThat(ServiceUtils.calculatePercentage(50, 50)).isEqualTo("100.00%");
		}
	}

	@Nested
	@DisplayName("generateToken()")
	class GenerateToken {

		@Test
		void producesNonEmptyBase64Url() {
			String token = ServiceUtils.generateToken();
			assertThat(token).isNotBlank();
			assertThat(token).matches("^[A-Za-z0-9_-]+$");
		}

		@Test
		void producesUniqueTokensAcrossCalls() {
			String a = ServiceUtils.generateToken();
			String b = ServiceUtils.generateToken();
			assertThat(a).isNotEqualTo(b);
		}
	}

	@Nested
	@DisplayName("mapTransferType()")
	class MapTransferType {

		@Test
		void walletSourceToNonWalletBeneficiaryBecomesWalletToBank() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setExtendedType(ExtendedType.INTERNAL);
			tx.setBeneficiaryAccount("1234567890");

			ServiceUtils.mapTransferType(tx, "WALLET");

			assertThat(tx.getExtendedType()).isEqualTo(ExtendedType.WALLET_TO_BANK);
		}

		@Test
		void nonWalletSourceToWalletBeneficiaryBecomesBankToWallet() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setExtendedType(ExtendedType.INTERNAL);
			tx.setBeneficiaryAccount("263771234567");

			ServiceUtils.mapTransferType(tx, "CURRENT");

			assertThat(tx.getExtendedType()).isEqualTo(ExtendedType.BANK_TO_WALLET);
		}

		@Test
		void nonInternalTypeIsLeftUntouched() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setType(TranType.UTILITY);
			tx.setExtendedType(ExtendedType.PAYMENT);

			ServiceUtils.mapTransferType(tx, "WALLET");

			assertThat(tx.getExtendedType()).isEqualTo(ExtendedType.PAYMENT);
		}

		// Regression: a back-office / multi-source batch carries no linked-account type, so the caller
		// passes "" here. Before the fix the wallet source went unrecognised, the child stayed INTERNAL,
		// and the dispatcher rewrote it to P2P (PAYMENT/NONE) — veengu then failed with "user is not
		// registered". The wallet account number alone must be enough to promote to WALLET_TO_BANK.
		@Test
		void walletSourceToBankWithoutAccountTypePromotesToWalletToBank() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setExtendedType(ExtendedType.INTERNAL);
			tx.setSourceAccount("3008243126494");   // wallet (starts with 3)
			tx.setBeneficiaryAccount("0063331182401"); // bank (starts with 0)

			ServiceUtils.mapTransferType(tx, "");

			assertThat(tx.getExtendedType()).isEqualTo(ExtendedType.WALLET_TO_BANK);
		}

		// A genuine wallet-to-wallet (own-account / P2P) must stay INTERNAL even with a wallet source —
		// the dispatcher's INTERNAL + wallet branch legitimately routes these to veengu as a P2P transfer.
		@Test
		void walletToWalletStaysInternal() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setExtendedType(ExtendedType.INTERNAL);
			tx.setSourceAccount("3008243126494");      // wallet
			tx.setBeneficiaryAccount("3003957289371"); // wallet

			ServiceUtils.mapTransferType(tx, "");

			assertThat(tx.getExtendedType()).isEqualTo(ExtendedType.INTERNAL);
		}
	}

	@Nested
	@DisplayName("getReference()")
	class GetReference {

		@Test
		void rtgsReferenceStartsWithInbAndYearDoy() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setType(TranType.TRANSFER);
			tx.setExtendedType(ExtendedType.RTGS);

			String ref = ServiceUtils.getReference(tx);

			assertThat(ref).startsWith("INB");
			assertThat(ref).hasSize(16);
		}

		@Test
		void nonRtgsWithBatchUsesObbpPrefix() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setBatchId("batch-1");

			String ref = ServiceUtils.getReference(tx);

			assertThat(ref).startsWith("OBBP");
		}

		@Test
		void nonRtgsStandaloneUsesObPrefix() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setBatchId(null);

			String ref = ServiceUtils.getReference(tx);

			assertThat(ref).startsWith("OB");
		}

		// ZIPIT references are minted already in the switch RRN shape (ISO field 37: alphanumeric, 12 chars)
		// so zimswitch-integration can use them verbatim as the RRN — one reference across the bank debit,
		// the switch credit and reconciliation, instead of a separate derived RRN to join on.
		@Test
		void zipitReferenceIsTwelveCharAlphanumericForVerbatimUseAsTheSwitchRrn() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setType(TranType.TRANSFER);
			tx.setExtendedType(ExtendedType.ZIPIT);

			String ref = ServiceUtils.getReference(tx);

			assertThat(ref).hasSize(12).matches("[A-Za-z0-9]{12}");
		}

		// Every ZIPIT send needs its own switch-safe reference, batch children included — a shared reference
		// would look like a retry to the switch and only the first beneficiary would be paid. A batch child
		// therefore gets the same 12-char shape, NOT the "OBBP" batch prefix used by the internal rails.
		@Test
		void zipitBatchChildIsAlsoTwelveCharAlphanumeric() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setType(TranType.TRANSFER);
			tx.setExtendedType(ExtendedType.ZIPIT);
			tx.setBatchId("batch-1");

			String ref = ServiceUtils.getReference(tx);

			assertThat(ref).hasSize(12).matches("[A-Za-z0-9]{12}");
			assertThat(ref).doesNotStartWith("OBBP");
		}
	}

	@Nested
	@DisplayName("validateResendAttempts()")
	class ValidateResend {

		@Test
		void belowMaxIsAllowed() {
			MockSecurityContext.setDefaultUser();
			ServiceUtils.validateResendAttempts(2, 5);
		}

		@Test
		void atMaxThrows() {
			MockSecurityContext.setDefaultUser();
			assertThatThrownBy(() -> ServiceUtils.validateResendAttempts(5, 5))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Too many");
		}
	}

	@Nested
	@DisplayName("mapSafResponse() — what the bank said about a give-back")
	class MapSafResponse {

		private SafTransaction pendingReversal() {
			return SafTransaction.builder().type(SafType.DEBIT_REVERSAL).status(TranStatus.PENDING)
					.transaction(TestFixtures.transferTransaction()).build();
		}

		private TransactionDto answer(String code, String description) {
			return TransactionDto.builder().responseCode(code).responseDescription(description)
					.upstreamReference("BR-REV-1").build();
		}

		// With no final codes configured the list used to be null, and this threw. The caller's catch
		// then wrote "Error processing request" over what the bank had actually said.
		@Test
		void aRefusalKeepsTheBanksOwnAnswerAndWaitsForTheNextTryWhenNoFinalCodesAreConfigured() {
			SafTransaction saf = pendingReversal();

			ServiceUtils.mapSafResponse(answer("096", "System error"), saf, new ServiceConfig());

			assertThat(saf.getStatus()).isEqualTo(TranStatus.PENDING);
			assertThat(saf.getResponseCode()).isEqualTo("096");
			assertThat(saf.getResponseDescription()).isEqualTo("System error");
			assertThat(saf.getTransaction().isDebitReversed()).isFalse();
		}

		@Test
		void aConfiguredFinalCodeEndsTheRetryingWithoutCallingTheDebitGivenBack() {
			ServiceConfig config = new ServiceConfig();
			config.setReversalFinalResponseCodes(List.of("025"));
			SafTransaction saf = pendingReversal();

			ServiceUtils.mapSafResponse(answer("025", "Nothing to reverse"), saf, config);

			assertThat(saf.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(saf.getTransaction().isDebitReversed()).isFalse();
		}

		@Test
		void anApprovedGiveBackCompletesAndKeepsTheBanksReference() {
			SafTransaction saf = pendingReversal();

			ServiceUtils.mapSafResponse(answer("000", "Approved"), saf, new ServiceConfig());

			assertThat(saf.getStatus()).isEqualTo(TranStatus.COMPLETED);
			assertThat(saf.getUpstreamReference()).isEqualTo("BR-REV-1");
			assertThat(saf.getTransaction().isDebitReversed()).isTrue();
		}
	}
	@Nested
	@DisplayName("telegraphic transfer email builders")
	class TelegraphicTransferEmails {

		private Transaction telegraphicTransaction() {
			Transaction tx = TestFixtures.transferTransaction();
			tx.setExtendedType(ExtendedType.TELEGRAPHIC);
			tx.setReference("OB1234567890");
			tx.setInitiatorName("John Smith");
			tx.setBeneficiaryName("Global Supplier Ltd");
			tx.setBeneficiaryBankName("Barclays Bank");
			tx.setBeneficiaryBankSwiftCode("BARCGB22");
			return tx;
		}

		@Test
		void clientResponseMessageIsHtmlEscaped() {
			// The respond message is arbitrary client input rendered in International
			// Banking mailboxes — markup must arrive inert.
			String body = ServiceUtils.getTelegraphicTransferClientRespondedEmailNotification(
					telegraphicTransaction(), "<script>alert(1)</script> & <img src=x>");

			assertThat(body).doesNotContain("<script>").doesNotContain("<img src=x>");
			assertThat(body).contains("&lt;script&gt;").contains("&amp;");
		}

		@Test
		void submittedEmailEscapesClientAndBeneficiaryNames() {
			Transaction tx = telegraphicTransaction();
			tx.setBeneficiaryName("<b>Bold</b> Supplier");

			String body = ServiceUtils.getTelegraphicTransferRequestSubmittedEmailNotification(
					tx, "Acme <i>Ltd</i>");

			assertThat(body).doesNotContain("<b>Bold</b>").doesNotContain("<i>Ltd</i>");
			assertThat(body).contains("&lt;b&gt;Bold&lt;/b&gt;").contains("Acme &lt;i&gt;Ltd&lt;/i&gt;");
		}

		@Test
		void rejectionReasonIsHtmlEscaped() {
			String body = ServiceUtils.getTelegraphicTransferRejectedEmailNotification(
					telegraphicTransaction(), "documents <script>bad()</script> incomplete");

			assertThat(body).doesNotContain("<script>bad()</script>");
			assertThat(body).contains("&lt;script&gt;bad()&lt;/script&gt;");
		}
	}

	@Nested
	@DisplayName("STP message action email builders")
	class StpMessageActionEmails {

		private static final String BASE_URL = "https://uat.example.co.zw/";

		private StpMessageActionRequest actionRequest() {
			return StpMessageActionRequest.builder()
					.swiftMessageId("msg-1")
					.actionType(StpMessageActionType.RESUBMIT)
					.paymentReference("INB2612252Ik9r")
					.amount(new BigDecimal("1500.00"))
					.currency("USD")
					.reason("Rejected at RBZ, retrying")
					.build();
		}

		@Test
		void approvalRequiredEmailEscapesMakerReason() {
			// The reason is maker free text landing in approver mailboxes — a phishing anchor in
			// the very email approvers are trained to trust must arrive inert.
			StpMessageActionRequest request = actionRequest();
			request.setReason("<a href='http://evil.example'>Approve here</a>");

			String body = ServiceUtils.getStpMessageActionApprovalRequiredEmailNotification(
					request, "Jane <b>Maker</b>");

			assertThat(body).doesNotContain("<a href='http://evil.example'>");
			assertThat(body).contains("&lt;a href=&#39;http://evil.example&#39;&gt;");
			assertThat(body).doesNotContain("Jane <b>Maker</b>");
		}

		@Test
		void rejectedEmailEscapesCheckerFailureMessage() {
			StpMessageActionRequest request = actionRequest();
			request.setFailureMessage("<script>alert(1)</script> wrong beneficiary");

			String body = ServiceUtils.getStpMessageActionRejectedEmailNotification(
					request, "Sam <i>Checker</i>");

			assertThat(body).doesNotContain("<script>alert(1)</script>");
			assertThat(body).contains("&lt;script&gt;alert(1)&lt;/script&gt;");
			assertThat(body).doesNotContain("Sam <i>Checker</i>");
		}

		// Back-office staff are trained never to follow a link in an email that asks them to sign in,
		// so the notice names where to look and prints the site address as plain text — no anchor.
		// (These two carried deep links until 2026-09-07, the only emails in the app that did.)
		@Test
		void carriesNoClickableLink() {
			String approval = ServiceUtils.getStpMessageActionApprovalRequiredEmailNotification(
					actionRequest(), "Jane Maker");
			String rejected = ServiceUtils.getStpMessageActionRejectedEmailNotification(
					actionRequest(), "Sam Checker");

			assertThat(approval).doesNotContain("<a href");
			assertThat(rejected).doesNotContain("<a href");
			assertThat(approval).contains("login to the back office portal").contains("<p>https://banking.innbucks.co.zw</p>");
			assertThat(rejected).contains("login to the back office portal").contains("<p>https://banking.innbucks.co.zw</p>");
		}
	}

	@Nested
	@DisplayName("transaction approval-needed and rejected emails")
	class TransactionEmails {

		private Transaction transaction() {
			Transaction transaction = TestFixtures.transferTransaction();
			transaction.setNarration("1001129313 <b>ACME</b> & SONS Domestic Tax");
			transaction.setInitiatorName("Mal <i>com</i>");
			transaction.setRejectedBy(List.of("Bea <u>trice</u>"));
			transaction.setRejectedReason("Wrong period <a href=\"https://evil.example\">click here</a> & amount");
			return transaction;
		}

		@Test
		void theRejectedEmailEscapesTheCheckersReasonAndEveryOtherFreeTextValue() {
			String body = ServiceUtils.getTranRejectedEmailNotification(transaction());

			// The checker types the reason freely: unescaped it is a link planted in an email staff trust.
			assertThat(body).doesNotContain("<a href").doesNotContain("<b>ACME</b>").doesNotContain("<i>com</i>")
					.doesNotContain("<u>trice</u>");
			assertThat(body).contains("Reason for Rejection: Wrong period &lt;a href=&quot;https://evil.example&quot;&gt;"
							+ "click here&lt;/a&gt; &amp; amount")
					.contains("Narration: 1001129313 &lt;b&gt;ACME&lt;/b&gt; &amp; SONS Domestic Tax")
					.contains("Hi Mal &lt;i&gt;com&lt;/i&gt; ,")
					.contains("Rejected By: Bea &lt;u&gt;trice&lt;/u&gt;");
		}

		@Test
		void theApprovalNeededEmailEscapesNarrationInitiatorAndCompanyName() {
			String body = ServiceUtils.getTranApprovalRequiredEmailNotification(transaction(), "ACME <script>x</script> Ltd");

			assertThat(body).doesNotContain("<script>").doesNotContain("<b>ACME</b>").doesNotContain("<i>com</i>");
			assertThat(body).contains("Narration: 1001129313 &lt;b&gt;ACME&lt;/b&gt; &amp; SONS Domestic Tax")
					.contains("Initiated By: Mal &lt;i&gt;com&lt;/i&gt;")
					.contains("Online Banking (ACME &lt;script&gt;x&lt;/script&gt; Ltd)");
		}

		@Test
		void ordinaryTextReadsExactlyAsBeforeAndCarriesNoClickableLink() {
			Transaction transaction = TestFixtures.transferTransaction();
			transaction.setNarration("Rent for March");
			transaction.setInitiatorName("Malcom Credit Officer");
			transaction.setRejectedBy(List.of("Beatrice Credit Supervisor"));
			transaction.setRejectedReason("Duplicate of yesterday");

			String rejected = ServiceUtils.getTranRejectedEmailNotification(transaction);
			String approval = ServiceUtils.getTranApprovalRequiredEmailNotification(transaction, "InnBucks Back Office");

			assertThat(rejected).contains("Hi Malcom Credit Officer ,").contains("<h4>Narration: Rent for March</h4>")
					.contains("<h4>Rejected By: Beatrice Credit Supervisor</h4>")
					.contains("<h4>Reason for Rejection: Duplicate of yesterday</h4>");
			assertThat(approval).contains("<h4>Narration: Rent for March</h4>")
					.contains("<h4>Initiated By: Malcom Credit Officer</h4>")
					.contains("login to your Online Banking (InnBucks Back Office) profile");
			// House rule: the site address is printed, never linked.
			assertThat(rejected).doesNotContain("<a ");
			assertThat(approval).doesNotContain("<a ");
		}
	}

	@Nested
	@DisplayName("verification-code messages name the action")
	class OtpActionWording {

		@Test
		void theBanksTaxIsNamedAsItsScreensNameItAndZimraKeepsItsCapitals() {
			MockSecurityContext.setDefaultUser();

			assertThat(ServiceUtils.otpActionLabel(Action.BANK_TAX_PAYMENT)).isEqualTo("ZIMRA Tax Payment");
			assertThat(ServiceUtils.getOtpEmailNotification(Action.BANK_TAX_PAYMENT, "123456", "REF"))
					.contains("To authorize your ZIMRA tax payment, please use the following code:")
					.doesNotContain("bank tax payment");
			assertThat(ServiceUtils.getOtpEmailNotification(Action.ZIMRA_REGISTRATION, "123456", "REF"))
					.contains("To authorize your ZIMRA registration, please use the following code:")
					.doesNotContain("zimra");
			assertThat(ServiceUtils.getOtpSmsNotification(Action.ZIMRA_REGISTRATION, "123456", "REF", "0771").getMessage())
					.contains("to verify your ZIMRA registration,");
		}

		@Test
		void everyOtherActionReadsExactlyAsBefore() {
			MockSecurityContext.setDefaultUser();

			assertThat(ServiceUtils.otpActionLabel(Action.TRANSACTION)).isEqualTo("Transaction");
			assertThat(ServiceUtils.otpActionLabel(Action.BATCH_PAYMENT)).isEqualTo("Batch Payment");
			assertThat(ServiceUtils.getOtpEmailNotification(Action.TRANSACTION, "123456", "REF"))
					.contains("To authorize your transaction, please use the following code:");
			assertThat(ServiceUtils.getOtpEmailNotification(Action.BATCH_PAYMENT, "123456", "REF"))
					.contains("To authorize your batch payment, please use the following code:");
			assertThat(ServiceUtils.getOtpSmsNotification(Action.TRANSACTION, "123456", "REF", "0771").getMessage())
					.contains("to verify your transaction,");
		}
	}
}
