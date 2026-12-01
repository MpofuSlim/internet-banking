package zw.co.innbucks.online.banking.domain.mapper;

import org.junit.jupiter.api.Test;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.enums.TranType;
import zw.co.innbucks.online.banking.domain.model.Transaction;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The transaction detail pages show "do not pay again" as the Response Description while a payment's
 * outcome is unknown. They read ONE flag for that, {@code TransactionDto.held}, which the mapper sets
 * from the entity predicates. Display only: the stored description must come through untouched.
 */
class TransactionMapperHeldTest {

	private final TransactionMapper mapper = new TransactionMapperImpl();

	private static Transaction transaction(TranType type, ExtendedType extendedType, TranStatus status, String code) {
		return Transaction.builder().type(type).extendedType(extendedType).status(status).responseCode(code)
				.responseDescription("Request is still being processed").build();
	}

	@Test
	void aHeldUtilityPaymentIsFlaggedAndItsStoredDescriptionIsLeftAlone() {
		var dto = mapper.mapFromDomain(transaction(TranType.UTILITY, ExtendedType.PAYMENT, TranStatus.PROCESSING, "009"));

		assertThat(dto.isHeld()).isTrue();
		assertThat(dto.getResponseDescription()).isEqualTo("Request is still being processed");
	}

	@Test
	void aHeldWalletLegIsFlaggedInEitherDirection() {
		assertThat(mapper.mapFromDomain(
				transaction(TranType.TRANSFER, ExtendedType.BANK_TO_WALLET, TranStatus.PROCESSING, "009")).isHeld()).isTrue();
		assertThat(mapper.mapFromDomain(
				transaction(TranType.TRANSFER, ExtendedType.WALLET_TO_BANK, TranStatus.PROCESSING, "009")).isHeld()).isTrue();
	}

	// A transfer the bank was sent and never answered reads the same to the customer: do not pay again.
	@Test
	void aHeldSingleRequestTransferIsFlagged() {
		for (ExtendedType type : new ExtendedType[]{ExtendedType.INTERNAL, ExtendedType.OWN_ACCOUNT, ExtendedType.RTGS}) {
			var held = transaction(TranType.TRANSFER, type, TranStatus.PROCESSING, "009");
			held.setProcessed(java.time.LocalDateTime.now());

			assertThat(mapper.mapFromDomain(held).isHeld()).as(type.name()).isTrue();
		}
	}

	@Test
	void nothingElseIsFlagged() {
		// Settled, declined, or simply in flight on another rail: each has an answer or is not ours to hold.
		assertThat(mapper.mapFromDomain(
				transaction(TranType.UTILITY, ExtendedType.PAYMENT, TranStatus.COMPLETED, "000")).isHeld()).isFalse();
		assertThat(mapper.mapFromDomain(
				transaction(TranType.UTILITY, ExtendedType.PAYMENT, TranStatus.COMPLETED, "006")).isHeld()).isFalse();
		assertThat(mapper.mapFromDomain(
				transaction(TranType.UTILITY, ExtendedType.PAYMENT, TranStatus.PROCESSING, "002")).isHeld()).isFalse();
		assertThat(mapper.mapFromDomain(
				transaction(TranType.UTILITY, ExtendedType.PAYMENT, TranStatus.INITIATED, "009")).isHeld()).isFalse();
		assertThat(mapper.mapFromDomain(
				transaction(TranType.TRANSFER, ExtendedType.ZIPIT, TranStatus.PROCESSING, "009")).isHeld()).isFalse();
		// Not stamped processed: a dispatch that has not come back yet, not one that came back unanswered.
		assertThat(mapper.mapFromDomain(
				transaction(TranType.TRANSFER, ExtendedType.RTGS, TranStatus.PROCESSING, "009")).isHeld()).isFalse();
	}

	@Test
	void aRequestCannotSetTheFlag() {
		// The flag is the server's reading of the stored row; a body that claims it changes nothing stored.
		var dto = mapper.mapFromDomain(transaction(TranType.UTILITY, ExtendedType.PAYMENT, TranStatus.COMPLETED, "000"));
		dto.setHeld(true);

		var entity = mapper.mapToDomain(dto);

		assertThat(mapper.mapFromDomain(entity).isHeld()).isFalse();
	}
}
