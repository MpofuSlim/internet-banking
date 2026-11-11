package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeTransactionKind;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.support.MockSecurityContext;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The kind map is what the back-office screens read; the approval engine is what decides. This lives
 * beside the engine so it can read the engine's own (package-private) map and pin that the two agree:
 * a kind whose screen offers Approve to someone the engine will refuse is a button that answers
 * Access denied, and the reverse hides a button from the person meant to press it.
 */
class BackOfficeTransactionKindTest {

	@AfterEach
	void tearDown() {
		MockSecurityContext.clear();
	}

	@ParameterizedTest
	@EnumSource(BackOfficeTransactionKind.class)
	void theKindNamesThePermissionsTheEngineEnforcesForItsAction(BackOfficeTransactionKind kind) {
		assertThat(AuthorizationServiceImpl.backOfficeInitiatePermission(kind.getAction()))
				.isNotNull().isEqualTo(kind.getInitiatePermission());
		assertThat(AuthorizationServiceImpl.backOfficeApprovePermission(kind.getAction()))
				.isNotNull().isEqualTo(kind.getApprovePermission());
	}

	@Test
	void noTwoKindsShareAnActionOrAnEndpointBase() {
		var kinds = BackOfficeTransactionKind.values();
		assertThat(Arrays.stream(kinds).map(BackOfficeTransactionKind::getAction).distinct()).hasSize(kinds.length);
		assertThat(Arrays.stream(kinds).map(BackOfficeTransactionKind::getApiBase).distinct()).hasSize(kinds.length);
	}

	@Test
	void theBankTaxPermissionsAreNoneOfTheTransferOnes() {
		var tax = BackOfficeTransactionKind.BANK_TAX;
		var transfer = BackOfficeTransactionKind.TRANSFER;

		assertThat(tax.getViewPermissions()).doesNotContainAnyElementsOf(transfer.getViewPermissions())
				.doesNotContain(transfer.getInitiatePermission(), transfer.getApprovePermission());
		assertThat(tax.getApprovePermission()).isNotEqualTo(tax.getInitiatePermission());
	}

	@Test
	void aTellerMaySeeAndDecideTransfersAndNothingOfTheBanksTax() {
		MockSecurityContext.setUserWithPermissions(SystemPermission.TRANSFER_VIEW, SystemPermission.TRANSFER_INITIATE,
				SystemPermission.TRANSFER_APPROVE);

		assertThat(BackOfficeTransactionKind.TRANSFER.mayView()).isTrue();
		assertThat(BackOfficeTransactionKind.TRANSFER.mayInitiate()).isTrue();
		assertThat(BackOfficeTransactionKind.TRANSFER.mayApprove()).isTrue();
		assertThat(BackOfficeTransactionKind.BANK_TAX.mayView()).isFalse();
		assertThat(BackOfficeTransactionKind.BANK_TAX.mayInitiate()).isFalse();
		assertThat(BackOfficeTransactionKind.BANK_TAX.mayApprove()).isFalse();
	}

	@Test
	void eachHalfOfTheTaxPairSeesThePaymentAndDoesOnlyItsOwnHalf() {
		MockSecurityContext.setUserWithPermissions(SystemPermission.ZIMRA_TAX_PAY_INITIATE);
		assertThat(BackOfficeTransactionKind.BANK_TAX.mayView()).isTrue();
		assertThat(BackOfficeTransactionKind.BANK_TAX.mayInitiate()).isTrue();
		assertThat(BackOfficeTransactionKind.BANK_TAX.mayApprove()).isFalse();
		assertThat(BackOfficeTransactionKind.TRANSFER.mayView()).isFalse();

		MockSecurityContext.setUserWithPermissions(SystemPermission.ZIMRA_TAX_PAY_APPROVE);
		assertThat(BackOfficeTransactionKind.BANK_TAX.mayView()).isTrue();
		assertThat(BackOfficeTransactionKind.BANK_TAX.mayInitiate()).isFalse();
		assertThat(BackOfficeTransactionKind.BANK_TAX.mayApprove()).isTrue();
		assertThat(BackOfficeTransactionKind.TRANSFER.mayView()).isFalse();
	}

	@Test
	void aViewOnlyHolderSeesWithoutCapturingOrDeciding() {
		MockSecurityContext.setUserWithPermissions(SystemPermission.TRANSFER_VIEW);

		assertThat(BackOfficeTransactionKind.TRANSFER.mayView()).isTrue();
		assertThat(BackOfficeTransactionKind.TRANSFER.mayInitiate()).isFalse();
		assertThat(BackOfficeTransactionKind.TRANSFER.mayApprove()).isFalse();
	}

	@ParameterizedTest
	@EnumSource(BackOfficeTransactionKind.class)
	void anAdministratorMayDoEverythingAndNobodyMayDoAnythingWithNoPermission(BackOfficeTransactionKind kind) {
		MockSecurityContext.setUserWithPermissions(SystemPermission.ROLE_ADMIN);
		assertThat(kind.mayView()).isTrue();
		assertThat(kind.mayInitiate()).isTrue();
		assertThat(kind.mayApprove()).isTrue();

		MockSecurityContext.setUserWithPermissions();
		assertThat(kind.mayView()).isFalse();
		assertThat(kind.mayInitiate()).isFalse();
		assertThat(kind.mayApprove()).isFalse();
	}
}
