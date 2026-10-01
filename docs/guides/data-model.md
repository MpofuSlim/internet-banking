# Data Model

**Last Updated:** July 2026

This document provides an overview of the database schema and entity relationships in the InnBucks Online Banking system.

## Table of Contents

- [Overview](#overview)
- [Core Entities Overview](#core-entities-overview)
- [Entity Catalogue](#entity-catalogue)
- [Entity Relationship Diagram](#entity-relationship-diagram)
- [Key Entities in Detail](#key-entities-in-detail)
- [Common Entity Base Class](#common-entity-base-class)
- [Database Indexes - Performance Considerations](#database-indexes---performance-considerations)
- [Data Integrity Constraints](#data-integrity-constraints)
- [Data Converters](#data-converters)
- [Caching](#caching)
- [Query Patterns](#query-patterns)
- [Known Issues and Quirks](#known-issues-and-quirks)
- [Related Documentation](#related-documentation)





## Overview

The system uses **JPA/Hibernate** with **PostgreSQL** as the database. Almost all entities extend `AbstractEntity` (from the shared `core` library) which provides `id`, `created`, `updated`, and `deleted` for soft-delete functionality. `AuditLog` is the deliberate exception — see [AuditLog](#auditlog).

**Schema management:** Hibernate `ddl-auto=update`. There is no Flyway/Liquibase. Consequences:
- A new NOT NULL primitive column needs `@ColumnDefault(...)` or the `ALTER TABLE ADD` fails on a table that already has rows.
- Enum `CHECK` constraints are rebuilt on every boot by `EnumCheckConstraintReconciler` (`config/`), so adding an enum value needs no deploy SQL.
- Anything Hibernate cannot express (partitioning, functional/GIN indexes, backfills) ships as a script under `docs/db/`.

**Key Design Patterns:**
- **Soft Deletes** - Records marked with `deleted` timestamp instead of physical deletion
- **@Where Clause** - Hibernate filters out soft-deleted records automatically
- **Builder Pattern** - Lombok `@SuperBuilder` for flexible entity construction
- **Eager/Lazy Loading** - Strategic fetch types for relationships
- **Database Indexes** - Extensive indexing on query-critical columns





## Core Entities Overview

The system has several main entity groups:

### Security & Authentication
- **User** - System users (clients, back office staff, admins)
- **Credential** - Login credentials (username/password)
- **AuthToken** - 2FA tokens for authentication and approvals
- **Permission** - System permissions

### Participants & Accounts
- **Participant** - Clients/organizations using the system
- **ClientAccount** - Bank/wallet accounts linked to participants

### Transactions
- **Transaction** - Individual payment transactions
- **SafTransaction** - Store-and-Forward reversal attempts
- **Batch** - Batch payment containers

### Approvals
- **QueuedAction** - Pending approval requests
- **QueuedActionEvent** - Approval/rejection events (approval history)
- **ApprovalTier / ApprovalTierLimit / ApprovalTierAuditLog** - TIERED amount-banded approval config

### Supporting Data
- **SystemSetting** - Runtime feature flags and settings (`system_settings`)
- **InternationalBank** - SWIFT/correspondent bank directory for telegraphic transfers
- **AuditLog** - Append-only audit trail

> Bank lists and exchange rates are **not** entities — they are fetched from AuthProfileInterface and
> held in Hazelcast (`available-banks`, `exchange-rates`). See [caching.md](caching.md).




## Entity Catalogue

The sections below detail the money-path entities. This table names every entity in
`domain/model/`, its table, and why it exists.

| Entity | Table | Why it matters |
|--------|-------|----------------|
| `User` | `users` | Every human actor; carries permissions (clients) and roles (back office) |
| `Credential` | `credentials` | Username/password; lockout counters. Owned by `User` via `credentialId` |
| `Permission` | `permissions` | One row per `SystemPermission` value; enum CHECK on `name` |
| `Role` | `roles` | Back-office permission bundles only — client users NEVER carry roles |
| `UserProfileAccess` | `user_profile_access` | Multi-profile access: one login reaching several companies, each link carrying its **own client permission set**. Any "who can act at this participant" read must union this |
| `PasswordResetToken` | `password_reset_tokens` | Single-use reset links |
| `AuthToken` | `auth_tokens` | 2FA/OTP tokens for login and approvals (BCrypt-hashed) |
| `Participant` | `participants` | The client organisation (or individual); owns `authType`, 2FA and RTGS STP config |
| `Group` | `participant_groups` | Back-office **departments** (note: NOT a `groups` table). Scopes approval + list visibility when department segregation is on |
| `ClientAccount` | `client_accounts` | Bank/wallet accounts linked to a participant |
| `Beneficiary` | `beneficiaries` | Saved payees; immutable once created (archive + recreate) |
| `ZimraRegistrationRequest` | `zimra_registration_requests` | A corporate's own ZIMRA registration capture: TIN + the whole nominated account set, with the set it replaces; own `ZimraRegistrationStatus` (INITIATED / COMPLETED / FAILED / CANCELLED); `outcomeUnknown` when ZIMRA gave no definitive answer. The participant's `tin`/`taxpayerName` and the accounts' `zimraTaxAccount` flags move only on ZIMRA's `000` |
| `Transaction` | `transactions` | The money-path row. Batch children are plain `transactions` rows carrying `batchId` |
| `SafTransaction` | `saf_transactions` | Store-and-forward reversal attempts against a transaction |
| `Batch` | `batches` | CSV batch container; one approval covers all children |
| `StandingOrder` | `standing_orders` | Recurring payments; emits a `Transaction` per occurrence |
| `TelegraphicTransferRequest` | `telegraphic_transfer_requests` | TT form data, one-to-one with a `Transaction` but deliberately NOT a JPA association (loaded on demand) |
| `InternationalBank` | `international_banks` | Correspondent/beneficiary bank directory for TT |
| `ServiceRequest` | `service_requests` | Client service requests (cash orders, cheque books, …) |
| `ServiceRequestBatch` | `service_request_batches` | One CSV upload → one approval → consolidated email/PDF. Children carry `batchId` |
| `QueuedAction` | `queued_actions` | The approval workitem for any approvable action |
| `QueuedActionEvent` | `queued_action_events` | One row per approve/reject decision, with tier, IP and user agent |
| `ApprovalTier` | `approval_tiers` | TIERED authority levels (quorum per level) |
| `ApprovalTierLimit` | `approval_tier_limits` | Amount bands that map an action's value to a required tier |
| `ApprovalTierAuditLog` | `approval_tier_audit_logs` | Change history for tier configuration |
| `BackOfficeReview` / `BackOfficeReviewEvent` | `back_office_reviews`, `back_office_review_events` | Back-office review workflow over client-submitted work |
| `Invoice` | `idc_invoices` | An invoice a supplier discounts. Columns are grouped by prefix — `bo_` (the bank officer's review and hold), `quote_` (the indicative pricing snapshot), `disb_` (BankersRealm's disbursement chain); Java field names are unchanged |
| `DebtorSupplier` | `idc_debtor_suppliers` | An anchor's approved-supplier list (with the rates it suggested) |
| `InvoiceDiscountingFacility` | `idc_facilities` | A participant's invoice-discounting set-up: supplier/debtor flags, limits, expiry, rates, bank ids. One row per configured participant; **no row = all off**. `participant_id` is a plain id, not an association |
| `Attachment` | `attachments` | Stored documents (TT supporting docs, invoices) |
| `AttachmentUploadSession` | `attachment_upload_sessions` | Upload-first staging bound atomically to a resource at initiation |
| `SystemSetting` | `system_settings` | System-wide runtime settings (`AUDIT_ENABLED`, RTGS thresholds, branch codes) — no restart to toggle. Client-facing feature gates live on `ClientFeatureSetting` instead |
| `ClientFeatureSetting` | `client_feature_settings` | The client feature matrix — one row per feature × client type, plus optional per-client override rows (`participant_id` set). Missing row = OFF |
| `AuditLog` | `audit_logs` | Append-only, monthly-partitioned audit trail |






## Entity Relationship Diagram

```
┌─────────────┐
│ Participant │
└──────┬──────┘
       │ 1
       │
       │ *
┌──────┴─────────┐         ┌──────────────┐
│  ClientAccount │         │ QueuedAction │
└────────────────┘         └──────┬───────┘
       │                          │ 1
       │                          │
       │                          │ *
       │                   ┌──────┴──────────────┐
       │                   │ QueuedActionEvent   │
       │                   └─────────────────────┘
       │
       │ 1
       │
       │ *
┌──────┴──────┐            ┌───────────┐
│ Transaction │────────────│   Batch   │
└──────┬──────┘      *   1 └───────────┘
       │ 1
       │
       │ *
┌──────┴───────────┐
│  SafTransaction  │
└──────────────────┘

┌──────┐            ┌────────────┐
│ User │────────────│ Credential │   User OWNS the FK (users.credentialId)
└───┬──┘     1   1  └────────────┘
    │
    ├─── * Permission   (client mandate — assigned directly)
    ├─── * Role         (BACK OFFICE ONLY — never on a client user)
    │
    │ *
┌───┴───────────────┐
│ UserProfileAccess │  one login → several companies, each link carrying
└───────────────────┘  its OWN client permission set

┌───────────┐
│ AuthToken │  (links to User or QueuedAction)
└───────────┘
```





## Key Entities in Detail

### User Entity

Represents all system users (clients, back office staff, administrators).

```java
@Entity
@Table(name = "users")
public class User extends AbstractEntity {
    // Personal Information
    private String firstName;
    private String lastName;
    private String email;
    private String msisdn;              // phone number

    // Account Status
    private boolean active;

    // Participant + Department Links
    private String participantId;       // home company
    private String groupId;             // back office department; null for client users

    // Authentication — User is the OWNING side of the one-to-one
    @OneToOne(fetch = FetchType.EAGER, cascade = CascadeType.ALL)
    @JoinColumn(name = "credentialId", referencedColumnName = "id")
    private Credential credential;

    // Mandate — CLIENT users carry permissions directly; BACK OFFICE users carry roles
    @ManyToMany(fetch = FetchType.EAGER)
    @JoinTable(name = "user_permissions")
    private Set<Permission> permissions;

    @ManyToMany(fetch = FetchType.EAGER)
    @JoinTable(name = "user_roles")
    private Set<Role> roles;

    // Terms + 2FA
    @Column(nullable = false) @ColumnDefault("false")
    private boolean termsAccepted = false;
    private LocalDateTime termsAcceptedDate;
    @Column(nullable = false) @ColumnDefault("false")
    private boolean twoFactorAuthEnabled = false;
    @Enumerated(EnumType.STRING)
    private TokenDeliveryChannel preferedTokenDeliveryChannel = TokenDeliveryChannel.EMAIL;
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/model/User.java`

**Indexes:**
- `user_email_index` on `email`
- `user_msisdn_index` on `msisdn`
- `user_participant_id_index` on `participantId`
- `user_group_id_index` on `groupId`

**Soft Delete:** Yes - `@Where(clause = "deleted is null")`

**Notes:**
- There is **no** `locked` / `lastLogin` on `User` — both live on `Credential`.
- `permissions` and `roles` are EAGER: login builds authorities from them, and
  `SessionValidityInterceptor` re-reads the mandate on every request, so the fetch must be free.
- Extra companies a user can reach live on `UserProfileAccess`, not on `users.participantId`.
  Any query answering *"who can act at this participant"* must union profile access.





### Credential Entity

Stores authentication credentials for users.

```java
@Entity
@Table(name = "credentials")
public class Credential extends AbstractEntity {
    // Login Credentials
    private String username;
    private String password;      // BCrypt hashed

    // Status
    private boolean active;
    private boolean locked;
    private int loginAttempts;
    private LocalDateTime lastLogin;

    // Inverse side — User owns the join column (users.credentialId)
    @OneToOne(mappedBy = "credential", cascade = CascadeType.ALL)
    private User user;
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/model/Credential.java`

**Security Notes:**
- Password hashed with BCrypt (strength: 12 rounds)
- Account locked after 3 failed attempts (`maxLoginAttempts`)
- Username enumeration on the login error message (see [potential-issues.md](potential-issues.md))

**Indexes:**
- `credentials_username_index` on `username`
- `credentials_active_index` on `active`

**⚠️ Username uniqueness is NOT enforced by the database.** There is no unique constraint and no
`schema.sql` — uniqueness is an **application-level, case-insensitive check-then-act** only, so it is
racy. A partial unique index on `lower(username) WHERE deleted IS NULL` would close the TOCTOU (and
free a soft-deleted row's username), but **live data already contains many case-variant duplicate
username groups**, so it needs a data-cleanup decision first. Do **not** add `unique = true` to the
index — JPA cannot express a partial unique index, and the migration would fail on existing rows.

**Soft Delete:** Yes





### AuthToken Entity

Stores 2FA tokens for login and approval workflows.

```java
@Entity
@Table(name = "auth_tokens")
public class AuthToken extends AbstractEntity {
    private String token;           // BCrypt hashed 6-digit code — the ONLY copy persisted
    private String userId;          // For login tokens
    private String actionId;        // For approval tokens
    private String reference;       // Public reference ID
    private LocalDateTime expiryDate;
    private int resendAttempts;
    private int verifyAttempts;
    @Enumerated(EnumType.STRING)
    private TokenDeliveryChannel deliveryChannel;  // EMAIL or SMS
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/model/AuthToken.java`

**The plain-text token is never persisted.** `TokenServiceImpl` generates the 6-digit code into a
**local variable**, hashes it into `token`, and sends the clear value to the user. There is no
`clearToken` column, no `valid` flag (validity = expiry + `verifyAttempts`), and no `verifiedDate` —
a used token row is deleted.

**⚠️ Residual issue (dev only):** when `serviceConfig.logClearToken = true`, that local variable is
**logged** (`[QA] Token generated … clearToken [...]`). It is a log-hygiene setting for local QA and
MUST be false in every deployed environment.

**Indexes:**
- `auth_token_index` on `token`
- `auth_token_user_id_index` on `userId`
- `auth_token_token_action_id_index` on `actionId`
- `auth_token_reference_index` on `reference`
- `auth_token_expiry_index` on `expiryDate`

**Soft Delete:** Yes





### Participant Entity

Represents clients/organizations using the online banking system.

```java
@Entity
@Table(name = "participants")
public class Participant extends AbstractEntity {
    // Organization Details
    private String name;
    private String email;

    // Participant Type
    @Enumerated(EnumType.STRING)
    private ParticipantType participantType;  // CORPORATE, INDIVIDUAL, BACK_OFFICE

    // Status
    private boolean active;

    // Approval Configuration
    @Enumerated(EnumType.STRING)
    private AuthType authType;              // SIMPLE, BASIC, EXTENDED, TIERED
    @Column(nullable = false) @ColumnDefault("true")
    private boolean twoFactorAuthEnabled = true;

    // Straight-through processing for RTGS (off = back office reviews before send)
    @Column(nullable = false) @ColumnDefault("true")
    private boolean rtgsStpEnabled = true;

    // ZIMRA tax details
    private String tin;
    private String taxpayerName;
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/model/Participant.java`

**Indexes:**
- `participant_name_index` on `name`
- `participant_active_index` on `active`
- `participant_type_index` on `participantType`
- `participant_updated_index` on `updated`
- `participant_deleted_index` on `deleted`

**Soft Delete:** Yes

**`authType` drives the whole approval workflow** — see [approval-workflow.md](../flows/approval-workflow.md).
`TIERED` additionally reads `ApprovalTier` / `ApprovalTierLimit` to derive the required tier from the
action's amount.

**Key Relationships:**
- One-to-Many with ClientAccount
- One-to-Many with Transaction (via `clientId`)
- One-to-Many with Batch (via `clientId`)
- One-to-Many with QueuedAction (via `clientId`)
- One-to-Many with User (via `participantId`)





### ClientAccount Entity

Represents bank accounts or wallet accounts linked to a participant.

```java
@Entity
@Table(name = "client_accounts")
public class ClientAccount extends AbstractEntity {
    // Account Details
    private String name;             // account name (NOT accountName)
    private String mask;             // masked number for display
    private String accountNumber;
    private String accountType;      // "BANK", "WALLET", etc.
    @Enumerated(EnumType.STRING)
    private Currency currency;
    private String mobileNumber;     // For wallet accounts

    // Branch
    private String branchId;
    private String branchName;

    // Participant Link
    private String participantId;    // Links to Participant

    // Flags
    private boolean defaultAccount;
    private boolean readOnlyAccount; // Prevents use as a transaction source
    @Column(nullable = false) @ColumnDefault("false")
    private boolean zimraTaxAccount = false;
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/model/ClientAccount.java`

**Indexes:**
- `client_accounts_id_index` on `id`
- `client_accounts_deleted_index` on `deleted`
- `client_accounts_type_index` on `accountType`
- `client_accounts_currency_index` on `currency`
- `client_accounts_number_index` on `accountNumber`
- `client_accounts_read_only_index` on `readOnlyAccount`
- `client_accounts_mobile_number_index` on `mobileNumber`
- `client_accounts_branch_id_index` on `branchId`
- `client_accounts_participant_id_index` on `participantId`

**Soft Delete:** Yes

**Notes:**
- There is **no** `active` flag and **no** `cacheStatus` — statement caching is keyed in Hazelcast,
  not tracked on the row. Un-linking an account soft-deletes it.
- `readOnlyAccount` — if true, the account cannot be used as a transaction source.
- The account **balance is never stored** — it is always an upstream enquiry (cached briefly in
  `account-inquiry`).





### Transaction Entity

Represents individual payment transactions.

```java
@Entity
@Table(name = "transactions")
public class Transaction extends AbstractEntity {
    // Transaction Type
    @Enumerated(EnumType.STRING)
    private TranType type;              // TRANSFER
    @Enumerated(EnumType.STRING)
    private ExtendedType extendedType;  // RTGS, INTERNAL, etc.

    // Amount
    private BigDecimal amount;
    @Enumerated(EnumType.STRING)
    private Currency currency;

    // Status
    @Enumerated(EnumType.STRING)
    private TranStatus status;          // INITIATED, COMPLETED, etc.
    private LocalDateTime processed;

    // Source
    private String clientId;
    private String groupId;             // back office initiator's department; null for client-initiated
    private String sourceAccount;
    private String sourceAccountName;
    private String sourceAccountBranch;
    private String sourceMsisdn;        // For wallet

    // Beneficiary
    private String beneficiaryAccount;
    private String beneficiaryName;
    private String beneficiaryMsisdn;   // For wallet
    private String beneficiaryBankName; // For RTGS
    private String beneficiaryBankId;
    private String beneficiaryBankSwiftCode;
    private String beneficiaryAccountBranch;
    private String beneficiaryId;       // saved Beneficiary, when used

    // Bill payments / utilities
    private String provider;
    private String providerProduct;

    // References
    private String reference;
    private String upstreamReference;
    private String narration;

    // Dual-Leg Tracking
    private String debitReference;
    private String debitResponseCode;
    private String debitResponseDescription;
    private boolean debitReversed;

    private String creditReference;
    private String creditResponseCode;
    private String creditResponseDescription;
    private boolean creditReversed;

    // Batch / Standing Order Link
    private String batchId;             // Links to Batch (batch children are plain transactions rows)
    private String standingOrderId;     // Links to the StandingOrder that emitted this occurrence
    @Enumerated(EnumType.STRING)
    private DebitMode debitMode;        // BULK or INDIVIDUAL

    // Approval
    private String initiatedBy;
    private String initiatorName;
    @Convert(converter = StringListConverter.class)
    private List<String> approvedBy;
    @Convert(converter = StringListConverter.class)
    private List<String> rejectedBy;
    private String rejectedReason;

    // Special Features
    private boolean imttWaived;
    private String imttWaiverReason;
    private boolean beneficiaryDetailsOnStatement;

    // Notification (RTGS Trustlink) + back office review of a failed notification
    @Enumerated(EnumType.STRING)
    private NotificationStatus notificationStatus;
    private String notificationReference;
    private String notificationResponseDescription;
    @Enumerated(EnumType.STRING)
    private NotificationReviewReasonCode notificationReviewReasonCode;
    private String notificationReviewedBy;
    private LocalDateTime notificationReviewedAt;
    @Column(columnDefinition = "TEXT")
    private String notificationReviewReason;

    // Response
    private String responseCode;
    private String responseDescription;

    // ZIPIT reconciliation — ENQUIRY count for a row left PROCESSING; capped by
    // serviceConfig.zipitReconciliationMaxAttempts so an unresolvable row cannot starve the queue
    @Column(nullable = false) @ColumnDefault("0")
    private int reconciliationAttempts = 0;

    // Reversals — LAZY: a transaction list must not drag every reversal attempt with it
    @OneToMany(mappedBy = "transaction", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
    private List<SafTransaction> safTransactions;

    // TELEGRAPHIC only — NOT a JPA association. An optional inverse one-to-one cannot be lazy, so
    // mapping it cost an extra query per row on every list for the overwhelming majority of
    // non-TT rows. Loaded on demand via TransactionService.withTelegraphicTransferDetails.
    @Transient
    private TelegraphicTransferRequest telegraphicTransferRequest;
    @Transient
    private List<String> attachmentSessionIds;   // upload-first sessions bound at initiation

    // Optimistic locking — concurrent status writes (user cancel vs scheduled job, double submits)
    // fail fast instead of last-write-winning. Existing rows need docs/db/transaction-optimistic-lock.sql.
    @Version
    private Long version;
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/model/Transaction.java`

**Indexes (17 declared on the entity):**
- `transaction_amount_index` on `amount`
- `transaction_status_index` on `status`
- `transaction_response_code_index` on `responseCode`
- `transaction_client_id_index` on `clientId`
- `transaction_group_id_index` on `groupId`
- `transaction_batch_id_index` on `batchId`
- `transaction_standing_order_id_index` on `standingOrderId`
- `transaction_tran_type_index` on `type`
- `transaction_extended_type_index` on `extendedType`
- `transaction_notification_status_index` on `notificationStatus`
- `transaction_deleted_index` on `deleted`
- `transaction_created_index` on `created`
- `transaction_updated_index` on `updated`
- `transaction_processed_index` on `processed`
- `transaction_debit_mode_index` on `debitMode`
- `transaction_source_account_index` on `sourceAccount`
- `transaction_imtt_waiver_reason_index` on `imttWaiverReason`

**⚠️ The transaction-SEARCH columns are deliberately NOT btree-indexed** — `reference`, `narration`,
`beneficiaryAccount`, `beneficiaryName`, `beneficiaryBankName`. Search is one OR'd box doing
`LOWER(col) LIKE '%term%'`; a btree cannot serve a leading wildcard, so those btrees (including the
old `transaction_beneficiary_account_index`, now **dropped**) were pure write-amplification. They are
replaced by **pg_trgm GIN indexes on `LOWER(col)`** — a functional/opclass index JPA cannot express —
which do serve the LIKE and turn the OR into a BitmapOr of index scans. Ship
**`docs/db/transaction-search-trgm.sql`** with the deploy; without it, transaction search is a
sequential scan.

**Soft Delete:** Yes

**Custom Converters:**
- `StringListConverter` for `approvedBy` and `rejectedBy` lists (stored as JSON)





### SafTransaction Entity

Store-and-Forward transaction for reversal attempts.

```java
@Entity
@Table(name = "saf_transactions")
public class SafTransaction extends AbstractEntity {
    // Reversal Type
    @Enumerated(EnumType.STRING)
    private SafType type;  // DEBIT_REVERSAL, CREDIT_REVERSAL, etc.

    // Status
    @Enumerated(EnumType.STRING)
    private TranStatus status;
    private int attempts;
    private LocalDateTime lastAttempt;

    // Response
    private String responseCode;
    private String responseDescription;
    private String upstreamReference;

    // Link to Original Transaction
    @ManyToOne
    @JoinColumn(name = "originalTransactionId")
    private Transaction transaction;
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/model/SafTransaction.java:43-57`

**Indexes:**
- `saf_transaction_original_transaction_id_index` on `originalTransactionId`
- `saf_transaction_deleted_index` on `deleted`
- `saf_transaction_created_index` on `created`
- `saf_transaction_status_index` on `status`
- `saf_transaction_type_index` on `type`
- `saf_transaction_attempts_index` on `attempts`

**Unique Constraint:**
- `saf_tran_unique_index` on (`deleted`, `type`, `originalTransactionId`)
- Ensures only one reversal attempt of each type per transaction

**Soft Delete:** Yes





### Batch Entity

Container for batch payments with multiple transactions.

```java
@Entity
@Table(name = "batches")
public class Batch extends AbstractEntity {
    // Batch Details
    @Enumerated(EnumType.STRING)
    private BatchType type;  // INTERNAL_TRANSFER, RTGS_TRANSFER, ZIPIT_TRANSFER
    private String reference;
    private String fileName;

    // Source
    private String clientId;
    private String groupId;              // back office initiator's department
    private String sourceAccount;
    private String sourceAccountName;
    private String sourceAccountBranch;
    // Per-entry source accounts in the CSV — there is no single account to debit, so this
    // FORCES debitMode = INDIVIDUAL
    @Column(nullable = false) @ColumnDefault("false")
    private boolean multiSourceAccount = false;
    @Enumerated(EnumType.STRING)
    private Currency currency;

    // Processing Configuration
    @Enumerated(EnumType.STRING)
    private DebitMode debitMode;  // BULK or INDIVIDUAL
    @Enumerated(EnumType.STRING)
    private BatchEntryValidationMode entryValidationMode;

    // Status
    @Enumerated(EnumType.STRING)
    private TranStatus status;
    private String responseCode;
    private String responseDescription;
    private String debitReference;  // For BULK mode
    private String upstreamReference;

    // Initiator
    private String initiatedBy;
    private String initiatorName;

    // Approval
    @Convert(converter = StringListConverter.class)
    private List<String> approvedBy;
    @Convert(converter = StringListConverter.class)
    private List<String> rejectedBy;
    private String rejectedReason;

    // Special Features
    private boolean imttWaived;
    private String imttWaiverReason;
    private boolean beneficiaryDetailsOnStatement;

    // CSV Entries (Transient - not persisted)
    @Transient
    private List<TransferCsvLive> internalTransferEntries;
    @Transient
    private List<RtgsCsvLine> rtgsTransferEntries;
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/model/Batch.java`

**Indexes:**
- `batches_client_id_index` on `clientId`
- `batches_group_id_index` on `groupId`
- `batches_status_index` on `status`
- `batches_created_index` on `created`
- `batches_updated_index` on `updated`
- `batches_deleted_index` on `deleted`

**Soft Delete:** Yes

**Important:** CSV entries are loaded during upload but not persisted. They're immediately converted to individual Transaction records.

**Relationship:** One Batch to Many Transactions (via `Transaction.batchId`). There is **no**
`batched_transactions` table — a batch child is an ordinary `transactions` row.

**`debitMode` = BULK** debits the basket once from `sourceAccount`, then credits each child without a
second debit. `multiSourceAccount = true` forces INDIVIDUAL (no single account to debit). Children of
an **RTGS or ZIPIT** basket each carry their **own** outgoing reference — downstreams dedup on the
reference we send, so a shared one would make every child after the first look like a retry and only
one beneficiary would be paid. See [batch-payment-flow.md](../flows/batch-payment-flow.md).





### QueuedAction Entity

Represents pending approval requests.

```java
@Entity
@Table(name = "queued_actions")
public class QueuedAction extends AbstractEntity {
    // Action Type
    @Enumerated(EnumType.STRING)
    private Action action;  // TRANSACTION, BATCH_PAYMENT, etc.

    // Status
    @Enumerated(EnumType.STRING)
    private ActionStatus status;  // PENDING, APPROVED, REJECTED, etc.

    // Initiator
    private String createdBy;  // User ID
    private String clientId;
    private String groupId;    // back office initiator's department (approval segregation)

    // Resource Link
    private String resourceId;  // Transaction.id, Batch.id, etc.
    @Transient
    private boolean isResourceEntry;  // For batch entries
    // Set by scheduled/system callers (e.g. standing-order emission) that run with no
    // SecurityContext, so initiateAction skips the interactive initiator-permission gate.
    // Transient — a per-call hint, never persisted.
    @Transient
    private boolean systemInitiated;

    // Approval Configuration (captured at creation)
    @Enumerated(EnumType.STRING)
    private AuthType authType;
    @Column(nullable = false) @ColumnDefault("true")
    private boolean twoFactorAuthEnabled = true;

    // TIERED only — null otherwise. The required authority LEVEL, derived at creation from the
    // action's amount; completion needs that level's quorum of distinct approvers at or above it.
    private Integer requiredTier;

    // Quorum snapshot (level -> requiredApprovals) captured at creation, so a mid-flight
    // back-office edit cannot shrink/auto-complete or deadlock an action already in progress.
    // LAZY: only read inside a TIERED approval.
    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "queued_action_tier_quorum", ...)
    private Map<Integer, Integer> tierQuorumSnapshot = new HashMap<>();

    // Approval History — LAZY
    @OneToMany(cascade = CascadeType.ALL, fetch = FetchType.LAZY)
    @JoinColumn(name = "actionId")
    private List<QueuedActionEvent> actionEvents = new ArrayList<>();

    // Optimistic locking — guards concurrent approvals double-counting toward the quorum
    @Version
    private Long version;
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/model/QueuedAction.java`

**Indexes:**
- `queued_action_status_index` on `status`
- `queued_action_action_index` on `action`
- `queued_action_client_id_index` on `clientId`
- `queued_action_group_id_index` on `groupId`
- `queued_action_resource_id_index` on (`resourceId`, `clientId`) — the exact
  `getActionByResource` lookup, run on every approval and detail load

Index names MUST match `docs/db/approval-indexes.sql` so a concurrently-built index is recognised and
`ddl-auto` does not re-create it.

**Side table:** `queued_action_tier_quorum` (`queued_action_id`, `tier_level`, `required_approvals`).

**Soft Delete:** Yes

**Relationships:**
- One-to-Many with QueuedActionEvent
- Links to Transaction, Batch, ServiceRequest, StandingOrder, … via `resourceId`

**Design Note:** `authType`, `twoFactorAuthEnabled`, `requiredTier` and `tierQuorumSnapshot` are all
captured **at action creation** — point-in-time policy binding, so changing participant settings can
never rewrite the rules of an approval already in flight.

**The single counting rule:** only `APPROVED` events whose `state` is `COMPLETED` count toward a
quorum (`countCompletedApprovals()`). An event is persisted *before* 2FA is verified, so a refused
token can leave a poison event that must never satisfy the quorum.





### QueuedActionEvent Entity

Records each approval/rejection attempt for audit trail.

```java
@Entity
@Table(name = "queued_action_events")
public class QueuedActionEvent extends AbstractEntity {
    // Approver
    private String createdBy;  // User ID

    // Decision
    @Enumerated(EnumType.STRING)
    private ApprovalStatus status;  // APPROVED or REJECTED

    // Token Details
    private String reference;  // Token reference
    private String token;      // 2FA token provided (hashed)

    // Result
    @Enumerated(EnumType.STRING)
    private ApprovalState state;  // COMPLETED or FAILED
    private String responseDescription;

    // Message
    private String message;  // Approval note or rejection reason

    // Tier this event was for — null for non-TIERED actions
    private Integer tierLevel;

    // PCI DSS 10.2 / ISO 27001 A.12.4 capture — stamped on every approval event, all auth types
    @Column(length = 64)  private String ipAddress;
    @Column(length = 512) private String userAgent;
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/model/QueuedActionEvent.java`

**Indexes:**
- `queued_action_event_action_id_index` on `actionId` — events are always loaded by their parent
  action; unindexed this is a sequential scan on a table that grows with every approval

**Soft Delete:** Yes

**Purpose:** Records who approved/rejected, when, from where, and at which tier. This is the
**approval history**, not the audit trail — the system-wide trail is `audit_logs`, written centrally
for approvals by `ApprovalDelegator`.





## Common Entity Base Class

Entities extend `AbstractEntity`, which lives in the shared **core** library
(`core/src/main/java/zw/co/innbucks/core/jpa/AbstractEntity.java`) — not in this repo:

```java
@MappedSuperclass
public abstract class AbstractEntity implements Serializable {
    @Id
    @GeneratedValue(generator = "UUID")
    protected String id;                 // UUID string

    @Column(updatable = false)
    @CreationTimestamp
    private LocalDateTime created;

    @UpdateTimestamp
    private LocalDateTime updated;       // NOT "modified"

    private LocalDateTime deleted;       // Soft delete timestamp
}
```

**The audit column is `updated`, not `modified`** — `@UpdateTimestamp` maintains it on every write.
Indexes and queries referencing a `modified` column do not exist.

**Soft Delete Pattern:**
- All entities have `deleted` field
- `@Where(clause = "deleted is null")` on entity level filters out deleted records
- Physical deletion rarely used, soft delete is standard

**ID Generation:** UUIDs used for all primary keys

**Exception:** `AuditLog` deliberately does NOT extend `AbstractEntity` — see [AuditLog](#auditlog).





## Database Indexes - Performance Considerations

### High-Volume Indexed Tables

**Transaction Table (17 mapped indexes + pg_trgm GIN indexes):**
- Most queried table in the system
- Indexes on status, client, batch, dates for job queries
- Free-text search columns are served by **pg_trgm GIN** indexes shipped in
  `docs/db/transaction-search-trgm.sql`, not by btrees

**User Table:**
- Index on email for login
- Index on participantId and groupId for scoping joins

**AuthToken Table:**
- Index on token and reference for verification
- Index on expiryDate for the cleanup job





### Missing Indexes

Potential candidates for additional indexes:

1. **Batch.entryValidationMode** - Queried for validation routing
2. **Credential.lastLogin** - Could optimize inactive user queries

**Note:** Add indexes only after analyzing actual query patterns in production. Anything Hibernate
cannot express (functional, partial, GIN) belongs in a `docs/db/` script, not on the entity.





## Data Integrity Constraints

### Unique Constraints

**SafTransaction:**
- Unique on (`deleted`, `type`, `originalTransactionId`)
- Prevents duplicate reversal attempts

**Credential.username — NO database constraint.** Uniqueness is an application-level,
case-insensitive check-then-act. Live data contains case-variant duplicates, so a unique index cannot
simply be added. See [Credential Entity](#credential-entity).

### Optimistic Locking

`Transaction` and `QueuedAction` carry `@Version`. Concurrent status writes (user cancel vs scheduled
job, double submits, two approvers hitting the quorum at once) fail fast instead of silently
last-write-winning. Pre-existing rows need the version backfill in
`docs/db/transaction-optimistic-lock.sql`.

### Enum CHECK Constraints

`@Enumerated(EnumType.STRING)` columns get a `CHECK (col IN (...))` when the column is first created,
and Hibernate never updates it. `EnumCheckConstraintReconciler` (`config/`) rebuilds every such
constraint from the enum on **each boot**, so adding an enum value needs no deploy SQL.

### Foreign Key Relationships

Most relationships use logical foreign keys (String fields with IDs) rather than JPA `@ManyToOne`:
- `Transaction.clientId` → `Participant.id`
- `Transaction.batchId` → `Batch.id`
- `QueuedAction.resourceId` → `Transaction.id` or `Batch.id`

**Reason:** Flexibility and performance, but lose database-level referential integrity.





## Data Converters

### StringListConverter

Converts `List<String>` to JSON for database storage:

```java
@Convert(converter = StringListConverter.class)
private List<String> approvedBy;

// Stored in database as JSON:
["John Doe", "Jane Smith"]
```

**Used in:**
- Transaction.approvedBy
- Transaction.rejectedBy
- Batch.approvedBy
- Batch.rejectedBy

**Location:** `src/main/java/zw/co/innbucks/online/banking/util/StringListConverter.java`





## Caching

The system uses **Hazelcast** for distributed caching. Nothing on the money path is cached — the
caches hold upstream reference data and read models, never a `Transaction`, `Batch` or `QueuedAction`.

Most-relevant maps to the data model:

| Cache | Holds | TTL |
|-------|-------|-----|
| `available-banks` | Bank directory from AuthProfileInterface (no `Bank` entity exists) | 12h |
| `exchange-rates` | FX rates from AuthProfileInterface (no `ExchangeRate` entity exists) | 32m |
| `statement-data` / `statement-references` | Generated account statements + their lookup keys | 12h |
| `account-inquiry` | Upstream balance/name enquiry — the reason `ClientAccount` stores no balance | 5m |
| `credentialCache` / `permissionsCache` | Auth lookups | no TTL |

**Configuration:** TTLs live in `src/main/resources/hazelcast.yaml`. Full list and the
success-only caching idiom: [caching.md](caching.md).





## AuditLog

`audit_logs` — the audit trail. **The only entity in the schema that is neither soft-deletable nor
updatable**, and the only one that is partitioned.

| Column | Notes |
|--------|-------|
| `id` | UUID |
| `user_id`, `username`, `user_full_name`, `participant_id`, `participant_name` | WHO — copied onto the record, never joined; a user renamed later must not rewrite history |
| `action`, `category` | WHAT (`AuditAction` carries its own `AuditCategory`) |
| `resource_type`, `resource_id` | ON WHAT |
| `ip_address`, `user_agent`, `session_id` | FROM WHERE |
| `result`, `failure_reason` | HOW IT WENT (`SUCCESS` / `FAILURE` / `DENIED`) |
| `details` | TEXT — sanitised JSON; before/after diffs nest under a `changes` key |
| `created` | When the event HAPPENED (not when the row was written) |

**Deliberately does NOT extend `AbstractEntity`.** No `updated`, no `deleted`, no `@Where` — an audit
record is written once and never touched. The entity is `@Immutable`, and every delete method on
`AuditLogRepository` throws.

**Partitioned monthly by `created` (PostgreSQL RANGE).** The production table is created by
`docs/db/audit-trail.sql`, NOT by Hibernate:

- The table's primary key is `(id, created)` — PostgreSQL requires the partition key in the PK — while
  the entity maps a single `@Id`. They coexist because `ddl-auto=update` never alters a primary key.
- **Indexes are declared in the SQL, not on the entity.** PostgreSQL does not report indexes on a
  partitioned parent the way Hibernate's schema check expects, so a mapped `@Index` is re-issued as
  `CREATE INDEX` on every boot.
- **Every query must be date-bounded** or it scans every partition ever written.
- H2 (repository tests) gets a plain, single-PK table. That difference is invisible to JPA.

See [audit-trail.md](audit-trail.md).

## Query Patterns

### Scheduled Job Queries

**High-Frequency Queries (every 2-3 seconds):**

```java
// Pending batch transactions
repository.findAllByBatchIdNotNullAndStatusInAndExtendedTypeInOrderByCreatedAsc(
    statuses, types, PageRequest.of(0, limit)
);

// Pending SWIFT notifications
repository.findAllByTypeAndExtendedTypeAndStatusAndResponseCodeAndNotificationStatus(
    TranType.TRANSFER, RTGS, COMPLETED, "000", PENDING, PageRequest.of(0, limit)
);
```

**Performance:** These queries rely heavily on indexes on `status`, `batchId`, `extendedType`, `notificationStatus`.

### User-Facing Queries

```java
// Client transactions
repository.findAllByClientIdAndBatchIdIsNullOrderByCreatedDesc(clientId);

// Client batches
repository.findAllByClientIdOrderByCreatedDesc(clientId);
```

**Pagination:** Server-side pagination is implemented for the main listing endpoints (`/paginated`).
Legacy `/all` endpoints remain for backward compatibility. See
[api-endpoints.md](api-endpoints.md).





## Known Issues and Quirks

### Open Issues

1. **No database uniqueness on `credentials.username`**
   - Entity: Credential
   - Issue: application-level check-then-act only; live data has case-variant duplicate groups
   - Risk: HIGH - racy registration, and the obvious fix (unique index) cannot be applied without a
     data-cleanup decision first

2. **Username Enumeration**
   - Entity: Credential
   - Issue: the login error message reveals whether a username exists
   - Risk: HIGH
   - Location: `CredentialServiceImpl.java`

3. **Clear-token logging (dev only)**
   - `serviceConfig.logClearToken = true` logs the 2FA code in plain text
   - Risk: HIGH **if enabled in a deployed environment** — the token itself is never persisted
   - Location: `TokenServiceImpl.java`

### Resolved

- **~~Clear token stored in the database~~** — there is no `clearToken` column; only the BCrypt hash
  is persisted.
- **~~N+1 on Transaction → SafTransaction~~** — `safTransactions` is now `FetchType.LAZY`.
- **~~Unbounded query results~~** — server-side pagination via `/paginated` endpoints.
- **~~Concurrent status last-write-wins~~** — `@Version` on `Transaction` and `QueuedAction`.





### Quirks and Workarounds

1. **Transient CSV Fields**
   - Entity: Batch
   - Fields: `internalTransferEntries`, `rtgsTransferEntries`
   - Quirk: CSV data loaded but not persisted
   - Impact: Cannot retrieve original CSV after processing

2. **String-Based Foreign Keys**
   - Quirk: Most relationships use String IDs instead of JPA @ManyToOne
   - Benefit: Flexibility, performance
   - Drawback: No database-level referential integrity

3. **JSON List Storage**
   - Entities: Transaction, Batch
   - Fields: `approvedBy`, `rejectedBy`
   - Quirk: Lists stored as JSON strings
   - Impact: Cannot query "transactions approved by user X" efficiently

4. **Soft Delete with Where Clause**
   - All entities use `@Where(clause = "deleted is null")`
   - Quirk: Deleted records invisible to JPA queries
   - Benefit: Automatic filtering
   - Drawback: Need native queries to access deleted records

5. **UUID Primary Keys**
   - All entities use String UUIDs for IDs
   - Benefit: No sequence management, distributed-friendly
   - Drawback: Larger index size, less human-readable

6. **Read-Only Accounts**
   - Entity: ClientAccount
   - Field: `readOnlyAccount`
   - Quirk: Checked only at transaction initiation, not during approval
   - Impact: Account could be marked read-only after initiation but before processing

7. **Duplicate Response Fields**
   - Entity: Transaction
   - Fields: `responseCode`, `debitResponseCode`, `creditResponseCode`
   - Quirk: Three response codes for dual-leg transactions
   - Impact: Need to check all three to understand transaction outcome

8. **Status Proliferation**
   - Entity: Transaction, Batch
   - Issue: 19 different TranStatus values
   - Impact: Complex state machine, hard to reason about transitions
   - Location: `TranStatus.java`. Adding a value deliberately fails `TranStatusTest`'s
     terminal/intermediate partitioning test, forcing the author to classify it.





## Related Documentation

- **[Authentication Flow](../flows/authentication-flow.md)** - User, Credential, AuthToken usage
- **[Transaction Flow](../flows/transaction-flow.md)** - Transaction, SafTransaction lifecycle
- **[Batch Payment Flow](../flows/batch-payment-flow.md)** - Batch entity and processing
- **[Approval Workflow](../flows/approval-workflow.md)** - QueuedAction, QueuedActionEvent usage
- **[Multi-Profile Access](../flows/multi-profile-access-flow.md)** - UserProfileAccess and the approver-discovery union
- **[Audit Trail](audit-trail.md)** - AuditLog, partitions, the publisher
- **[Caching](caching.md)** - Hazelcast maps and TTLs
- **[Potential Issues](potential-issues.md)** - Database-related technical issues
- **[Security Analysis](security-analysis.md)** - Security concerns in data model





## Summary

The data model supports a comprehensive online banking system with:
- ✅ ~30 entities covering users, mandates, accounts, transactions, batches, approvals, audit
- ✅ Soft delete everywhere except the append-only `audit_logs`
- ✅ Comprehensive indexing on high-traffic tables (+ pg_trgm GIN for free-text search)
- ✅ Approval workflow with point-in-time policy binding and optimistic locking
- ✅ Support for dual-leg transactions and reversals

However, several areas need attention:
- ⚠️ No database uniqueness on `credentials.username` (and live data blocks the obvious fix)
- ⚠️ Username enumeration on the login error
- ⚠️ Complex status state machine (19 TranStatus values)
- ⚠️ Lack of database-level referential integrity (String-based FKs)
- ⚠️ `ddl-auto=update` with no migration tool — several behaviours (NOT NULL adds, partitions,
  functional indexes) depend on hand-shipped `docs/db/` scripts running in the right order

Recent improvements:
- ✅ Server-side pagination for main listing endpoints
- ✅ `safTransactions` and `actionEvents` made LAZY
- ✅ Optimistic locking on `Transaction` and `QueuedAction`
- ✅ Enum CHECK constraints self-heal on boot (`EnumCheckConstraintReconciler`)
