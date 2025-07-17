package zw.co.innbucks.online.banking.jobs;

import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;
import zw.co.innbucks.core.model.BankTranType;
import zw.co.innbucks.core.util.Util;
import zw.co.innbucks.online.banking.config.ServiceConfig;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.enums.TranType;
import zw.co.innbucks.online.banking.domain.model.Transaction;
import zw.co.innbucks.online.banking.service.AuthProfileService;
import zw.co.innbucks.online.banking.service.BatchService;
import zw.co.innbucks.online.banking.service.TransactionService;

import java.time.LocalDateTime;
import java.util.Objects;
import java.util.Optional;

import static zw.co.innbucks.online.banking.util.ServiceUtils.getReference;

@Slf4j
@Service
@AllArgsConstructor
public class TransactionProcessor {

	protected final BatchService       batchService;
	protected final TransactionService transactionService;
	protected final AuthProfileService authProfileService;
	protected final ServiceConfig      serviceConfig;

	@Scheduled(fixedDelayString = "${app.job.schedule.pending-batch-transactions:3000}",
			initialDelayString = "4500")
	public void processBatchTransactions() {

		//get batch transactions still pending processing
		var transactions = transactionService.getPendingBatchTransactions(serviceConfig.getTranPollerLimit());

		if (!CollectionUtils.isEmpty(transactions)) {
			log.info("Processing {} pending batch transaction(s)", transactions.size());
		} else {
			log.debug("No pending batch transactions found for processing");
		}

		transactions.parallelStream().forEach(transaction -> {
			try {
				//if internal, do account inquiry first, if fails do not process further
				if (TranType.TRANSFER == transaction.getType() &&
						(ExtendedType.INTERNAL == transaction.getExtendedType() ||
								ExtendedType.BANK_TO_WALLET == transaction.getExtendedType() ||
								ExtendedType.WALLET_TO_BANK == transaction.getExtendedType())) {

					if (isBeneficiaryAccountValid(transaction)) {
						transactionService.processApprovedTransaction(transaction);
					}
				} else {
					//process transaction
					if (isBeneficiaryBankValid(transaction)) {
						transactionService.processApprovedTransaction(transaction);
					}
				}
			} catch (Exception e) {
				transaction.setStatus(TranStatus.ERROR);
				transaction.setResponseCode("96");
				transaction.setResponseDescription("Unexpected error occurred processing request");
				log.error("Error processing batch transaction {}", transaction.getBatchId(), e);
			} finally {
				transactionService.updateTransactionAsync(transaction);
			}
		});
	}

	@Scheduled(fixedDelayString = "${app.job.schedule.batch-reporter:3000}", initialDelayString = "4500")
	public void processBatchReporter() {
		//get batches still processing
		var pendingBatches = batchService.getPendingBatches();

		if (!CollectionUtils.isEmpty(pendingBatches)) {
			log.info("Processing reporting for {} batch(es)", pendingBatches.size());
		} else {
			log.debug("No scheduled batches found for reporting");
		}

		pendingBatches.parallelStream().forEach(batch -> {
			try {
				//check if there is still pending transactions
				var batchTranSummary = transactionService.getBatchTransactionSummary(batch.getClientId(),
						batch.getId());

				if (batchTranSummary.getFailedEntries() + batchTranSummary.getSuccessfulEntries() == batchTranSummary.getTotalEntries()) {
					batch.setStatus(TranStatus.COMPLETED);
					batch.setResponseCode("000");
					batch.setResponseDescription("Batch processing has completed");
					//todo generate report and send to initiator
				}

			} catch (Exception e) {
				log.error("Error processing batch reporting for {}", batch.getId(), e);
			} finally {
				batchService.put(batch);
			}
		});
	}

	private boolean isBeneficiaryBankValid(Transaction transaction) {

		//1. get all banks
		var rtgsBanks = authProfileService.getBanksByTranType(Optional.of(BankTranType.RTGS));

		//2. validate provided bank against the bank list
		var mappedBank = rtgsBanks.stream()
				.filter(bankDto -> bankDto.getName().toLowerCase().contains(transaction.getBeneficiaryBankName().toLowerCase()))
				.findFirst();

		if (mappedBank.isPresent()) {
			transaction.setBeneficiaryBankId(mappedBank.get().getId());
			transaction.setBeneficiaryBankName(mappedBank.get().getName());
			return true;
		} else {
			transaction.setResponseCode("004");
			transaction.setResponseDescription("Beneficiary bank not valid");
			transaction.setStatus(TranStatus.COMPLETED);
			transaction.setProcessed(LocalDateTime.now());
			transaction.setReference(getReference(transaction));
			return false;
		}

	}

	private boolean isBeneficiaryAccountValid(Transaction transaction) {

		//1. process linked account lookup
		var accountResponse = transactionService.getAccountDetails(transaction.getBeneficiaryAccount());

		//2. validate response
		if (!Objects.isNull(accountResponse)
				&& !Objects.isNull(accountResponse.getResponseCode())
				&& accountResponse.getResponseCode().equalsIgnoreCase("000")) {

			// 3. validate currency matches
			if (transaction.getCurrency() == accountResponse.getCurrency()) {
				transaction.setBeneficiaryName(String.format("%s %s", accountResponse.getFirstName(),
						accountResponse.getLastName()));

				if (Util.isMsisdn(transaction.getBeneficiaryAccount())) {
					transaction.setBeneficiaryMsisdn(transaction.getBeneficiaryAccount());
					transaction.setBeneficiaryAccount(accountResponse.getAccountNumber());
				}

				return true;
			} else {
				transaction.setResponseCode("006");
				transaction.setResponseDescription("Cross currency is not allowed");
			}
		} else {
			if (!Objects.isNull(accountResponse)
					&& StringUtils.hasText(accountResponse.getResponseDescription())) {
				transaction.setResponseCode(accountResponse.getResponseCode());
				transaction.setResponseDescription(accountResponse.getResponseDescription());
			} else {
				transaction.setResponseCode("004");
				transaction.setResponseDescription("Failed to lookup account details");
			}
		}

		transaction.setStatus(TranStatus.COMPLETED);
		transaction.setProcessed(LocalDateTime.now());
		transaction.setReference(getReference(transaction));

		return false;
	}

}
