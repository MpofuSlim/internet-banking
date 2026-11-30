package zw.co.innbucks.online.banking.service;

import org.springframework.scheduling.annotation.Async;
import zw.co.innbucks.core.dto.TransactionDto;
import zw.co.innbucks.core.dto.enums.Currency;
import zw.co.innbucks.core.dto.profile.BalanceInquiryResponse;
import zw.co.innbucks.core.jpa.JpaCrudService;
import zw.co.innbucks.online.banking.domain.dto.AccountInquiryResponseDto;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.dto.BatchTransactionSummary;
import zw.co.innbucks.online.banking.domain.dto.HeldWalletTransferDto;
import zw.co.innbucks.online.banking.domain.dto.OnlineBankingActivity;
import zw.co.innbucks.online.banking.domain.dto.TransactionSummary;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.enums.TranType;
import zw.co.innbucks.online.banking.domain.model.Batch;
import zw.co.innbucks.online.banking.domain.model.ClientAccount;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeTransactionKind;
import zw.co.innbucks.online.banking.domain.model.Transaction;
import zw.co.innbucks.online.banking.util.HeldWalletState;
import zw.co.innbucks.online.banking.util.WalletLegVerdict;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface TransactionService extends JpaCrudService<Transaction> {

	ActionResponseDto initiate(Transaction transaction);

	ActionResponseDto initiateApproval(String transactionId);

	AccountInquiryResponseDto getAccountDetails(String accountNumber, Optional<Currency> currencyOptional);

	AccountInquiryResponseDto getAccountDetailsForLinking(String accountNumber, String clientId,
	                                                     Optional<Currency> currencyOptional);

	Transaction processApproval(ActionApprovalRequest approvalRequest);

	Transaction cancelTransaction(String transactionId);

	@Async
	void cancelBatchTransactions(String batchId);

	@Async
	void syncBatchApproval(Batch batch);

	/**
	 * Saves a job's in-memory copy of a transaction — but ONLY if the row is still in
	 * {@code expectedCurrentStatus}, the state the caller loaded it in (or claimed it into). The copy is
	 * a snapshot taken seconds or minutes earlier and this save is queued, so by the time it runs the
	 * row may have moved on: a dispatch completed it, a user cancelled it, an approval sync advanced it.
	 * Saving the snapshot anyway overlays its stale non-null fields onto the live row (core's
	 * {@code put()} is a field overlay, and inside a transaction its version check is inert), which is
	 * how a finished, bank-answered batch child was found sitting in PROCESSING with no way to complete
	 * its batch. A refused save is logged loudly and dropped: the row already holds the newer truth.
	 */
	@Async
	void updateTransactionAsync(Transaction snapshot, TranStatus expectedCurrentStatus);

	/**
	 * Completes any child of the batch whose dispatch finished (bank answer + processed stamp) but
	 * whose terminal status write was lost, so the batch reporter can count it. Returns how many.
	 * See {@code TransactionRepository#settleAnsweredProcessingChildren}.
	 */
	int settleAnsweredProcessingChildren(String batchId);

	Transaction processApprovedTransaction(Transaction transaction);

	/** Atomically claims an approved batch row for dispatch; returns 1 if this worker won it, 0 if
	 *  another node/cycle already took it. See {@code TransactionRepository#claimForProcessing}. */
	int claimForProcessing(String transactionId);

	BalanceInquiryResponse getAccountBalance(ClientAccount clientAccount);

	TransactionDto processRequest(TransactionDto transactionDto, Optional<Transaction> persistedTransOptional);

	/**
	 * Posts the basket debit for a BULK ZIPIT batch straight to bankers-realm, which routes TRANSFER+ZIPIT
	 * to the ZimSwitch suspense GL — the account zimswitch then credits each beneficiary from.
	 * <p>
	 * Deliberately bypasses {@link #processRequest}: that dispatches every ZIPIT to zimswitch-integration,
	 * which is right for a child send (zimswitch orchestrates debit + credit) but wrong for the basket
	 * debit, which is a bank-side movement only — routing it to zimswitch would send a transfer to the
	 * switch instead of funding the suspense.
	 * <p>
	 * Precondition: the batch is ZIPIT_TRANSFER in DebitMode.BULK.
	 * Called by: TransactionProcessor.processPendingBulkDebitBatches(), once per batch, after the claim.
	 */
	TransactionDto postZipitBulkDebit(TransactionDto transactionDto);

	Page<Transaction> getClientTransactions(String clientId, Pageable pageable);

	Page<Transaction> searchClientTransactions(String clientId, String search, Pageable pageable);

	/** Department-scoped variants — pass a non-null groupId to filter to one department; null = all. */
	Page<Transaction> getClientTransactions(String clientId, String groupId, Pageable pageable);

	Page<Transaction> searchClientTransactions(String clientId, String groupId, String search, Pageable pageable);

	Optional<Transaction> getClientTransaction(String clientId, String transactionId);

	/**
	 * The back-office Transactions history. One list, two kinds of row, and the caller says which the
	 * viewer may see: {@code includeTransfers} for ordinary back-office transfers, {@code includeBankTax}
	 * for the bank's own tax payments. Neither means an empty page. {@code groupId} and {@code search}
	 * are optional.
	 */
	Page<Transaction> getBackOfficeTransactions(String clientId, String groupId, String search,
	                                            boolean includeTransfers, boolean includeBankTax, Pageable pageable);

	/** Bank tax payments still awaiting a decision or an outcome: what "do not capture again" lists. */
	List<Transaction> getOpenBankTaxPayments(String clientId);

	/**
	 * Whether this is the bank paying its own ZIMRA domestic tax (owned by the back-office participant).
	 * One rule for every surface that must tell such a payment from an ordinary back-office transfer.
	 */
	boolean isBankTaxPayment(Transaction transaction);

	/**
	 * Which kind of back-office transaction this is: THE one place a row is told apart, read by the
	 * history, the detail page and anything else that must choose a kind's permissions or endpoints.
	 * A new kind adds its predicate here, ahead of the {@code TRANSFER} fallback.
	 */
	BackOfficeTransactionKind backOfficeKindOf(Transaction transaction);

	/** Loads the TT form data onto the transaction's transient telegraphicTransferRequest field
	 *  (no-op for non-TELEGRAPHIC or already-attached). Call on detail paths — details views,
	 *  PDFs, emails — the field is deliberately not a JPA association so lists never pay for it. */
	Transaction withTelegraphicTransferDetails(Transaction transaction);

	List<Transaction> getTransactions(TranType type, ExtendedType extendedType,
	                                  LocalDateTime startDateTime, LocalDateTime endDateTime);

	List<Transaction> getPayrollTransactions(LocalDateTime startDateTime, LocalDateTime endDateTime);

	List<Transaction> getProcessedTransactions(LocalDateTime startDateTime, LocalDateTime endDateTime);

	List<OnlineBankingActivity> getOnlineBankingActivity(String accountType);

	/** Heals children stranded in INITIATED (a lost approval-time async sync) into PENDING_BULK_DEBIT so
	 *  they are funded by the same bulk debit and later dispatched — never disbursed unfunded. Idempotent:
	 *  status-guarded UPDATE, a no-op when every child already advanced. Returns rows healed. */
	int syncInitiatedChildrenToPendingBulkDebit(String batchId, List<String> approvedBy);

	List<Transaction> getClientBatchTransactions(String clientId, String batchId);

	List<Transaction> getClientFailedBatchTransactions(String clientId, String batchId);

	List<Transaction> getPendingBatchTransactions(int limit, List<TranStatus> statuses, List<ExtendedType> types);

	List<Transaction> getPendingSwiftTransactions(int limit);

	BatchTransactionSummary getBatchTransactionSummary(String clientId, String batchId);

	@Async
	void postBatchTransactions(Batch batch, String sourceAccountType, BatchService batchService);

	List<Transaction> getFailedTransactions(LocalDateTime createdAfter);

	/** Records on the payment that its debit was given back, touching nothing else on it. */
	void markDebitReversed(String transactionId);

	// ZIPIT reconciliation — fetch ZIPIT sends still PROCESSING past the grace window (oldest first),
	// then settle each via ENQUIRY. Driven by the reconciliation poller.
	List<Transaction> getProcessingZipitTransactions(LocalDateTime olderThan, int limit);

	Transaction reconcileZipitTransaction(Transaction transaction);

	// Held wallet lines (WalletLegOutcome.isHeld) — the enquiry job's candidates (consent id present, not
	// enquired since updatedBefore, attempts left), oldest first.
	List<Transaction> getHeldWalletTransactions(LocalDateTime updatedBefore, int limit);

	/** Claims a held line for one enquiry this cycle. 1 = this caller enquires; 0 = skip it. */
	int claimHeldWalletEnquiry(String transactionId, LocalDateTime updatedBefore, LocalDateTime now);

	/**
	 * Asks the wallet platform what became of a held line's wallet leg and settles the line on a verdict.
	 * Returns the settled row, or empty while the outcome is still unknown.
	 */
	Optional<Transaction> reconcileHeldWalletTransaction(Transaction transaction);

	/**
	 * Settles a held wallet line on a verdict — the enquiry job's, or one back office establishes by hand.
	 * Each write is guarded on the line still being held, so of two callers only one settles it. Returns the
	 * line as it now stands, or empty when it was no longer held or the verdict is IN_PROGRESS.
	 */
	Optional<Transaction> settleHeldWalletLeg(String transactionId, WalletLegVerdict verdict, String upstreamReference,
	                                          String description);

	/**
	 * The back-office queue: every held payment across all clients — wallet lines and utility payments — oldest
	 * first, with its client's name.
	 */
	Page<HeldWalletTransferDto> getHeldWalletTransfers(Pageable pageable);

	long countHeldWalletTransfers();

	// Held utility payments (UtilityPaymentOutcome.isHeld) — the enquiry job's candidates: dispatched before
	// heldBefore, not enquired since updatedBefore, attempts left; oldest first.
	List<Transaction> getHeldUtilityPayments(LocalDateTime heldBefore, LocalDateTime updatedBefore, int limit);

	/** Claims a held utility payment for one enquiry this cycle. 1 = this caller enquires; 0 = skip it. */
	int claimHeldUtilityEnquiry(String transactionId, LocalDateTime heldBefore, LocalDateTime updatedBefore,
	                            LocalDateTime now);

	/**
	 * Asks utility-aggregator what became of a held utility payment and settles it on a definitive answer
	 * (UtilityPaymentVerdict). Never re-posts the payment. Returns the settled row, or empty while it stays held.
	 */
	Optional<Transaction> reconcileHeldUtilityPayment(Transaction payment);

	/**
	 * Back office settles a held payment on a verdict it established by hand. Refused unless the verdict is PAID
	 * or DECLINED, a reason is given and the officer attests they checked the system that holds the answer.
	 * Also refused when the payment is no longer in {@code expectedState} (the state the officer checked), and
	 * while the enquiry job is still checking it automatically.
	 * The reason is audited, never written onto the transaction. Returns the payment as it now stands — still
	 * held when a confirmed wallet debit's bank credit got no answer. A utility payment's upstream is never called.
	 */
	HeldWalletTransferDto settleHeldWalletLegByHand(String transactionId, WalletLegVerdict verdict, String reason,
	                                                boolean verified, HeldWalletState expectedState);

	List<TransactionSummary> getTransactionSummary(LocalDateTime startDate, LocalDateTime endDate);

	long countPendingByBeneficiary(String clientId, String beneficiaryId);
}
