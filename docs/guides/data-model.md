# Data Model

**Last Updated:** January 2026

This document provides an overview of the database schema and entity relationships in the InnBucks Online Banking system.

## Table of Contents

- [Overview](#overview)
- [Core Entities Overview](#core-entities-overview)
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

The system uses **JPA/Hibernate** with **PostgreSQL** as the database. All entities extend `AbstractEntity` which provides common fields like `id`, `created`, `modified`, and `deleted` for soft-delete functionality.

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
- **QueuedActionEvent** - Approval/rejection events (audit trail)

### Supporting Data
- **Bank** - External bank directory
- **ExchangeRate** - Currency exchange rates
- **SystemConfig** - System-wide configuration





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
│ User │────────────│ Credential │
└───┬──┘     1   1  └────────────┘
    │
    │ 1
    │
    │ *
┌───┴────────┐
│ Permission │
└────────────┘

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
    private String nationalId;
    private String email;
    private String phoneNumber;
    private String address;

    // Account Status
    private boolean active;
    private boolean locked;
    private LocalDateTime lastLogin;

    // 2FA Preferences
    private boolean twoFactorAuthEnabled;
    private TokenDeliveryChannel preferedTokenDeliveryChannel;  // EMAIL or SMS

    // Participant Link
    private String participantId;  // Links to Participant

    // Permissions (ManyToMany)
    @ManyToMany(fetch = FetchType.EAGER)
    private Set<Permission> permissions;

    // Authentication
    @OneToOne(mappedBy = "user", cascade = CascadeType.ALL)
    private Credential credential;
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/model/User.java`

**Indexes:**
- `user_participant_id_index` on `participantId`
- `user_active_index` on `active`
- `user_email_index` on `email`
- `user_deleted_index` on `deleted`

**Soft Delete:** Yes - `@Where(clause = "deleted is null")`





### Credential Entity

Stores authentication credentials for users.

```java
@Entity
@Table(name = "credentials")
public class Credential extends AbstractEntity {
    // Login Credentials
    private String username;
    private String password;  // BCrypt hashed

    // Account Lockout
    private boolean locked;
    private int loginAttempts;
    private LocalDateTime lastLoginAttempt;

    // User Link
    @OneToOne
    @JoinColumn(name = "userId")
    private User user;
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/model/Credential.java`

**Security Notes:**
- Password hashed with BCrypt (strength: 12 rounds)
- Account locked after 3 failed attempts
- Username enumeration vulnerability present (see CODE_ISSUES.md)

**Indexes:**
- `credential_username_index` on `username`
- `credential_user_id_index` on `userId`

**Soft Delete:** Yes





### AuthToken Entity

Stores 2FA tokens for login and approval workflows.

```java
@Entity
@Table(name = "auth_tokens")
public class AuthToken extends AbstractEntity {
    // Token Details
    private String token;           // BCrypt hashed 6-digit code
    private String clearToken;      // SECURITY ISSUE: Plain text token storage
    private String reference;       // Public reference ID
    private LocalDateTime expiryDate;
    private boolean valid;

    // Delivery
    @Enumerated(EnumType.STRING)
    private TokenDeliveryChannel deliveryChannel;  // EMAIL or SMS
    private int resendAttempts;

    // Verification
    private LocalDateTime verifiedDate;
    private int verificationAttempts;

    // Links
    private String userId;          // For login tokens
    private String actionId;        // For approval tokens
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/model/AuthToken.java`

**CRITICAL SECURITY ISSUE:**
- Line 39: `clearToken` field stores plain text token
- Issue tracked in CODE_ISSUES.md and SECURITY_ANALYSIS.md
- Should only store hashed `token` field

**Indexes:**
- `auth_token_user_id_index` on `userId`
- `auth_token_action_id_index` on `actionId`
- `auth_token_reference_index` on `reference`
- `auth_token_valid_index` on `valid`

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
    private ParticipantType participantType;  // CLIENT, BANK, etc.

    // Status
    private boolean active;

    // Approval Configuration
    @Enumerated(EnumType.STRING)
    private AuthType authType;              // SIMPLE, BASIC, EXTENDED
    private boolean twoFactorAuthEnabled;
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/model/Participant.java:33-45`

**Indexes:**
- `participant_name_index` on `name`
- `participant_active_index` on `active`
- `participant_type_index` on `participantType`
- `participant_deleted_index` on `deleted`

**Soft Delete:** Yes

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
    private String accountNumber;
    private String accountName;
    private String accountType;      // "BANK", "WALLET", etc.
    private Currency currency;
    private String mobileNumber;     // For wallet accounts

    // Client Link
    private String clientId;         // Links to Participant

    // Status
    private boolean active;
    private boolean readOnlyAccount; // Prevents transactions

    // Caching
    @Enumerated(EnumType.STRING)
    private CacheStatus cacheStatus; // For statement caching
}
```

**Location:** Referenced in multiple services

**Indexes:**
- `client_account_client_id_index` on `clientId`
- `client_account_account_number_index` on `accountNumber`
- `client_account_active_index` on `active`

**Soft Delete:** Yes

**Important Field:**
- `readOnlyAccount` - If true, account cannot be used as source for transactions
- Validation in `TransactionServiceImpl.java:211-218`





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
    private String sourceAccount;
    private String sourceAccountName;
    private String sourceMsisdn;        // For wallet

    // Beneficiary
    private String beneficiaryAccount;
    private String beneficiaryName;
    private String beneficiaryMsisdn;   // For wallet
    private String beneficiaryBankName; // For RTGS
    private String beneficiaryBankId;
    private String beneficiaryBankSwiftCode;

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

    // Batch Link
    private String batchId;             // Links to Batch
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

    // Notification
    @Enumerated(EnumType.STRING)
    private NotificationStatus notificationStatus;
    private String notificationReference;

    // Response
    private String responseCode;
    private String responseDescription;

    // Reversals
    @OneToMany(mappedBy = "transaction", cascade = CascadeType.ALL, fetch = FetchType.EAGER)
    private List<SafTransaction> safTransactions;
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/model/Transaction.java:56-114`

**Extensive Indexes (13 total):**
- `transaction_amount_index` on `amount`
- `transaction_status_index` on `status`
- `transaction_response_code_index` on `responseCode`
- `transaction_client_id_index` on `clientId`
- `transaction_batch_id_index` on `batchId`
- `transaction_tran_type_index` on `type`
- `transaction_extended_type_index` on `extendedType`
- `transaction_deleted_index` on `deleted`
- `transaction_created_index` on `created`
- `transaction_processed_index` on `processed`
- `transaction_debit_mode_index` on `debitMode`
- `transaction_beneficiary_account_index` on `beneficiaryAccount`
- `transaction_source_account_index` on `sourceAccount`
- `transaction_imtt_waiver_reason_index` on `imttWaiverReason`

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
    private BatchType type;  // INTERNAL_TRANSFER, RTGS_TRANSFER
    private String reference;
    private String fileName;

    // Source
    private String clientId;
    private String sourceAccount;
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

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/model/Batch.java:44-80`

**Indexes:**
- `batches_client_id_index` on `clientId`
- `batches_status_index` on `status`
- `batches_created_index` on `created`
- `batches_deleted_index` on `deleted`

**Soft Delete:** Yes

**Important:** CSV entries are loaded during upload but not persisted. They're immediately converted to individual Transaction records.

**Relationship:** One Batch to Many Transactions (via Transaction.batchId)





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

    // Resource Link
    private String resourceId;  // Transaction.id, Batch.id, etc.
    @Transient
    private boolean isResourceEntry;  // For batch entries

    // Approval Configuration (captured at creation)
    @Enumerated(EnumType.STRING)
    private AuthType authType;
    private boolean twoFactorAuthEnabled;

    // Approval History
    @OneToMany(cascade = CascadeType.ALL, fetch = FetchType.EAGER)
    @JoinColumn(name = "actionId")
    private List<QueuedActionEvent> actionEvents;
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/model/QueuedAction.java:40-59`

**Indexes:**
- `queued_action_status_index` on `status`
- `queued_action_action_index` on `action`

**Soft Delete:** Yes

**Relationships:**
- One-to-Many with QueuedActionEvent
- Links to Transaction or Batch via `resourceId`

**Design Note:** `authType` and `twoFactorAuthEnabled` are captured at action creation to ensure consistent approval logic even if participant settings change.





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
}
```

**Location:** `src/main/java/zw/co/innbucks/online/banking/domain/model/QueuedActionEvent.java:28-40`

**Soft Delete:** Yes

**Purpose:** Creates complete audit trail showing who approved/rejected, when, and with what token.





## Common Entity Base Class

All entities extend `AbstractEntity`:

```java
@MappedSuperclass
public abstract class AbstractEntity {
    @Id
    private String id;  // UUID generated

    private LocalDateTime created;
    private LocalDateTime modified;
    private LocalDateTime deleted;  // Soft delete timestamp
}
```

**Soft Delete Pattern:**
- All entities have `deleted` field
- `@Where(clause = "deleted is null")` on entity level filters out deleted records
- Physical deletion rarely used, soft delete is standard

**ID Generation:** UUIDs used for all primary keys





## Database Indexes - Performance Considerations

### High-Volume Indexed Tables

**Transaction Table (13 indexes):**
- Most queried table in the system
- Indexes on status, client, batch, dates for job queries
- May need index maintenance in production

**User Table:**
- Index on email for login
- Index on participantId for common joins

**AuthToken Table:**
- Index on valid flag for active token queries
- Index on reference for token verification





### Missing Indexes

Potential candidates for additional indexes:

1. **Transaction.notificationStatus** - Queried by SWIFT message job
2. **Batch.entryValidationMode** - Queried for validation routing
3. **User.lastLogin** - Could optimize inactive user queries

**Note:** Add indexes only after analyzing actual query patterns in production.





## Data Integrity Constraints

### Unique Constraints

**SafTransaction:**
- Unique on (`deleted`, `type`, `originalTransactionId`)
- Prevents duplicate reversal attempts

**Credential:**
- Unique on `username`
- Enforced at database level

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

The system uses **Hazelcast** for distributed caching:

### Cached Entities

1. **Bank Directory**
   - Cache name: `banks`
   - Reduces lookups for RTGS beneficiary bank details

2. **Exchange Rates**
   - Cache name: `exchange-rates`
   - Frequently accessed, rarely changed

3. **Client Account Statements**
   - Cache name: `statements`
   - Generated statements cached per account

**Configuration:** See README.md for Hazelcast configuration details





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

**Pagination:** Server-side pagination has been implemented for the main listing endpoints. See `docs/SERVER_SIDE_PAGINATION_GUIDE.md` for details. Legacy `/all` endpoints remain for backward compatibility.





## Known Issues and Quirks

### Critical Issues

1. **Clear Token Storage**
   - Entity: AuthToken
   - Field: `clearToken` (line 39)
   - Issue: Stores plain text 2FA tokens
   - Risk: CRITICAL security vulnerability
   - Documented in: CODE_ISSUES.md, SECURITY_ANALYSIS.md

2. **Username Enumeration**
   - Entity: Credential
   - Issue: `incrementLoginAttempts()` only processes existing usernames
   - Risk: HIGH - allows attackers to enumerate valid usernames
   - Location: `CredentialServiceImpl.java`

3. **N+1 Query Problem**
   - Entity: Transaction with SafTransaction relationship
   - Issue: `fetch = FetchType.EAGER` can cause N+1 queries
   - Risk: MEDIUM - performance degradation
   - Location: `Transaction.java:112`

4. **~~Unbounded Query Results~~** ✅ (Resolved January 2026)
   - Server-side pagination now available via `/paginated` endpoints
   - Legacy `/all` methods retained for backward compatibility
   - See: `docs/SERVER_SIDE_PAGINATION_GUIDE.md`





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
   - Issue: 23 different TranStatus values
   - Impact: Complex state machine, hard to reason about transitions
   - Location: `TranStatus.java`





## Related Documentation

- **[Authentication Flow](../flows/authentication-flow.md)** - User, Credential, AuthToken usage
- **[Transaction Flow](../flows/transaction-flow.md)** - Transaction, SafTransaction lifecycle
- **[Batch Payment Flow](../flows/batch-payment-flow.md)** - Batch entity and processing
- **[Approval Workflow](../flows/approval-workflow.md)** - QueuedAction, QueuedActionEvent usage
- **[Potential Issues](potential-issues.md)** - Database-related technical issues
- **[Security Analysis](security-analysis.md)** - Security concerns in data model





## Summary

The data model supports a comprehensive online banking system with:
- ✅ Extensive entity model covering users, accounts, transactions, batches, approvals
- ✅ Soft delete pattern for audit trails
- ✅ Comprehensive indexing on high-traffic tables
- ✅ Flexible approval workflow with audit trail
- ✅ Support for dual-leg transactions and reversals

However, several areas need attention:
- ⚠️ Security vulnerabilities (clear token storage, username enumeration)
- ⚠️ Performance concerns (N+1 queries)
- ⚠️ Complex status state machines (23 TranStatus values)
- ⚠️ Lack of database-level referential integrity (String-based FKs)

Recent improvements:
- ✅ Server-side pagination implemented for main listing endpoints (January 2026)

The system successfully handles the data requirements for daily operations but would benefit from security hardening, query optimization, and database constraints.
