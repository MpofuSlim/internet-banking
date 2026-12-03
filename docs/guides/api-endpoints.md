# API Endpoints

**Last Updated:** July 2026

This document provides a comprehensive reference for all REST API endpoints and web UI routes in the InnBucks Online Banking system.

> ### ⚠️ How endpoints are actually secured — read before trusting any "Required Permission" line
>
> **`SecurityConfig.java` is the single source of truth.** There are exactly **two** `@Secured` annotations
> in the whole of `src/main` — on `ClientTransferController` and `ClientPaymentController` (the transfer /
> payment **capture pages**, both `@Secured("ROLE_CLIENT_INITIATE_TRANSACTION")`). **No API controller has
> method security at all.**
>
> - **Every `/api/client/**` endpoint is gated only by `hasRole("CLIENT")`.** The finer client permissions
>   (`ROLE_CLIENT_INITIATE_TRANSACTION`, `ROLE_CLIENT_APPROVE_TRANSACTION`) gate sidebar links and the two
>   capture pages — they are **not** enforced at the client API layer. Maker-checker is enforced *inside*
>   `AuthorizationService`, which refuses an approval from a user without `ROLE_CLIENT_APPROVE_TRANSACTION`
>   (response code `03`) and refuses self-approval. That is a **business-logic** check, not an HTTP rule.
> - **Back-office and admin routes ARE granularly gated** — by authority, in `SecurityConfig`
>   (`hasAnyAuthority("ROLE_ADMIN", "BATCH_VIEW")` and so on). Those permissions are named per endpoint below.
>
> The full rule table, in evaluation order, is in [role-access-matrix.md](role-access-matrix.md).

## Table of Contents

- [Overview](#overview)
- [REST API Endpoints](#rest-api-endpoints)
- [Web UI Routes](#web-ui-routes)
- [Response Codes](#response-codes)
- [Authentication & Authorization](#authentication--authorization)
- [Error Handling](#error-handling)
- [Rate Limiting](#rate-limiting)
- [CORS Configuration](#cors-configuration)
- [API Versioning](#api-versioning)
- [Pagination](#pagination)
- [Request/Response Examples](#requestresponse-examples)
- [Known Issues and Limitations](#known-issues-and-limitations)
- [Related Documentation](#related-documentation)





## Overview

The system provides two types of endpoints:

1. **REST API** - JSON-based API for programmatic access (base: `/api/`)
2. **Web UI** - Server-side rendered HTML pages using Thymeleaf

**Authentication:**
- All endpoints require authentication via Spring Security
- Session-based authentication for web UI
- REST API uses session cookies

**Base URI:** `/api/` (defined in `AbstractApi.BASE_URI`)





## REST API Endpoints

### Authentication & Security

#### Reset Password (Token-Based)
```
POST /api/auth/change-password
```

**Purpose:** Changes user password using a password reset token (for forgot password flow)

**Request Body:**
```json
{
  "password": "newPassword123",
  "token": "password-reset-token"
}
```

**Response:**
```json
{
  "message": "Password changed successfully"
}
```

**Errors:**
- `400 BAD_REQUEST` - Missing required fields
- `400 BAD_REQUEST` - Invalid or expired token

**Location:** `src/main/java/zw/co/innbucks/online/banking/controller/api/AuthApiController.java`

**Security Note:** Password is BCrypt hashed before storage




#### Change Password (Authenticated User)
```
POST /api/user/change-password
```

**Purpose:** Changes password for currently authenticated user from profile page

**Request Body:**
```json
{
  "currentPassword": "oldPassword123",
  "newPassword": "newPassword456",
  "confirmPassword": "newPassword456"
}
```

**Response:**
```json
{
  "message": "Password changed successfully."
}
```

**Errors:**
- `400 BAD_REQUEST` - Current password incorrect
- `400 BAD_REQUEST` - New password same as current
- `400 BAD_REQUEST` - Passwords do not match
- `401 UNAUTHORIZED` - Not authenticated

**Validation:**
- Current password must be correct
- New password must be 8-30 characters
- New password must contain uppercase, lowercase, number, and special character
- New password must differ from current password

**Security Note:** User remains logged in after password change (session preserved)

**Location:** `src/main/java/zw/co/innbucks/online/banking/controller/api/UserApiController.java`





#### Multi-Factor Authentication (2FA)

```
POST /api/multi-factor-auth
```

**Purpose:** Processes 2FA token for login authentication

**Request Body:**
```json
{
  "token": "123456",
  "reference": "auth-token-reference",
  "status": "APPROVED"
}
```

**Response:**
```json
{
  "responseCode": "00",
  "responseDescription": "Request was approved"
}
```

**Location:** `MultiFactorAuthApiController.java`





#### Resend 2FA Token

```
POST /api/multi-factor-auth/resendToken
```

**Purpose:** Resends 2FA token to same channel

**Request Body:**
```json
{
  "actionId": "queued-action-id",
  "reference": "current-token-reference"
}
```

**Response:**
```json
{
  "responseCode": "000",
  "reference": "new-token-reference",
  "deliveryChannel": "email",
  "responseDescription": "Token regenerated"
}
```

**Location:** `MultiFactorAuthApiController.java`





#### Resend Token to Alternate Channel

```
POST /api/multi-factor-auth/resendToken/alternateChannel
```

**Purpose:** Resends 2FA token to alternate channel (EMAIL ↔ SMS)

**Request Body:** Same as resendToken

**Response:** Same as resendToken

**Location:** `MultiFactorAuthApiController.java`





### Transactions

All transaction endpoints are under `/api/client/transaction/`

**Required Permission:** `ROLE_CLIENT` — nothing finer. See the banner at the top of this document: the client
API has no method security. `ROLE_CLIENT_APPROVE_TRANSACTION` *is* required to approve, but it is checked by
`AuthorizationService` (returning code `03`), not by an HTTP rule.

Beyond the endpoints below, this controller also serves the telegraphic-transfer client surface:
`GET {transactionId}/review`, `GET {transactionId}/telegraphic-transfer-application` (PDF),
`GET {transactionId}/telegraphic-transfer-advice` (PDF) and `POST {transactionId}/respond` (client answers a
back-office request for information).

#### Initiate Transaction

```
POST /api/client/transaction/initiate
```

**Purpose:** Creates a new transaction and enters approval workflow

**Request Body:**
```json
{
  "sourceAccountId": "account-id",
  "beneficiaryAccount": "1234567890",
  "beneficiaryName": "John Doe",
  "amount": 1000.00,
  "currency": "USD",
  "narration": "Payment for services",
  "type": "TRANSFER",
  "extendedType": "INTERNAL"
}
```

**Response:**
```json
{
  "responseCode": "00",
  "resourceId": "transaction-id",
  "actionId": "queued-action-id",
  "responseDescription": "Transaction initiated and pending authorization",
  "twoFactorAuthEnabled": true
}
```

**For SIMPLE auth type:** Transaction may auto-approve and process immediately

**Location:** `ClientTransactionApiController.java`





#### Initiate Transaction Approval

```
POST /api/client/transaction/initiate/approval
```

**Purpose:** Starts approval process (generates 2FA token)

**Request Body:**
```json
{
  "requestId": "transaction-id"
}
```

**Response:**
```json
{
  "responseCode": "00",
  "actionId": "queued-action-id",
  "reference": "token-reference",
  "deliveryChannel": "email",
  "twoFactorAuthEnabled": true,
  "responseDescription": "Token sent to email"
}
```

**Location:** `ClientTransactionApiController.java`





#### Approve Transaction

```
POST /api/client/transaction/approve
```

**Purpose:** Approves transaction with 2FA token

**Request Body:**
```json
{
  "resourceId": "transaction-id",
  "actionId": "queued-action-id",
  "token": "123456",
  "reference": "token-reference",
  "message": "Approved"
}
```

**Response:**
```json
{
  "id": "transaction-id",
  "status": "COMPLETED",
  "responseCode": "000",
  "responseDescription": "Approved or completed successfully",
  "reference": "TXN123456789",
  "processed": "2024-01-07T14:30:00"
}
```

**Response Codes:**
- `"00"` - Fully approved (transaction will process)
- `"01"` - Partially approved (EXTENDED auth, need one more approver)
- `"02"` - Rejected

**Still in flight:** a transfer the upstream has not yet settled (a bank↔wallet transfer whose wallet leg is
unconfirmed, a ZIPIT the switch has not answered) comes back with `"status": "PROCESSING"` and an in-flight code
(`009`/`096`, or none for a ZIPIT whose reply was lost). It has NOT failed; the screen keys on the status
(helper.js `isStillProcessingResponse`), never on the code.

**Location:** `ClientTransactionApiController.java`





#### Reject Transaction

```
POST /api/client/transaction/reject
```

**Purpose:** Rejects a pending transaction

**Request Body:**
```json
{
  "requestId": "transaction-id",
  "message": "Insufficient documentation"
}
```

**Response:** Transaction DTO with status REJECTED

**Location:** `ClientTransactionApiController.java`





#### Cancel Transaction

```
POST /api/client/transaction/cancel
```

**Purpose:** Cancels a pending transaction (initiator only)

**Request Body:**
```json
{
  "requestId": "transaction-id"
}
```

**Response:** Transaction DTO with status CANCELLED

**Eligible Statuses:** INITIATED, PENDING

**Location:** `ClientTransactionApiController.java`





#### Get Transactions (Paginated)

```
GET /api/client/transaction/paginated
```

**Purpose:** Retrieves paginated transactions for the current client with optional search

**Query Parameters:**
- `draw` (required) - DataTables draw counter for request tracking
- `start` (required) - First record offset (0-based)
- `length` (required) - Number of records per page (max 100)
- `search` (optional) - Search term for filtering by beneficiary name or reference

**Response:** DataTableDto with pagination metadata

```json
{
  "draw": 1,
  "start": 0,
  "recordsTotal": 150,
  "recordsFiltered": 150,
  "data": [
    {
      "id": "txn-id-1",
      "amount": 1000.00,
      "currency": "USD",
      "status": "COMPLETED",
      "beneficiaryName": "John Doe",
      "created": "2024-01-07T10:00:00"
    }
  ]
}
```

**Sorting:** Results sorted by `updated` descending (most recently modified first)

**Location:** `ClientTransactionApiController.java`





#### Download Transaction Confirmation

```
GET /api/client/transaction/{transactionId}/report
```

**Purpose:** Downloads PDF payment confirmation

**Path Parameters:**
- `transactionId` - Transaction ID

**Response:** PDF file download

**Content-Type:** `application/pdf`

**Filename:** `Payment-Confirmation-{timestamp}.pdf`

**Location:** `ClientTransactionApiController.java`





#### Resend Transaction Approval Token

```
POST /api/client/transaction/resendToken
POST /api/client/transaction/resendToken/alternateChannel
```

**Purpose:** Resends approval token (same or alternate channel)

**Request/Response:** Same as multi-factor-auth resend endpoints

**Location:** `ClientTransactionApiController.java`





### Batch Payments

All batch endpoints are under `/api/client/batch/`

#### Upload Batch

```
POST /api/client/batch/
```

**Purpose:** Uploads CSV file and creates batch payment

**Content-Type:** `multipart/form-data`

**Form Parameters:**
- `batchFile` - CSV file (max 5MB)
- `batchReference` - User reference/description
- `batchType` - `INTERNAL_TRANSFER`, `RTGS_TRANSFER` or `ZIPIT_TRANSFER` (the full `BatchType` enum)
- `batchImttWaiverReason` - Waiver reason or "None"
- `debitMode` - `BULK` or `INDIVIDUAL`
- `batchSourceAccountId` - Source account ID
- `addBeneficiaryDetailsOnStatement` - "true" or "false"
- `batchEntryValidationMode` - `PRE_APPROVAL`, `POST_APPROVAL`, or `NO_VALIDATION`

**Response:**
```json
{
  "responseCode": "00",
  "resourceId": "batch-id",
  "responseDescription": "Batch successfully submitted"
}
```

**Validation:**
- File must be CSV format
- Maximum file size: 5MB
- At least one valid entry required

**Location:** `ClientBatchApiController.java`

**See Also:** BATCH_PAYMENT_FLOW.md for CSV format details





#### Initiate Batch Approval

```
POST /api/client/batch/initiate/approval
```

**Purpose:** Starts batch approval process (generates 2FA token)

**Request Body:**
```json
{
  "requestId": "batch-id"
}
```

**Response:** Same format as transaction approval initiation

**Location:** `ClientBatchApiController.java`





#### Approve Batch

```
POST /api/client/batch/approve
```

**Purpose:** Approves batch with 2FA token

**Request Body:**
```json
{
  "actionId": "queued-action-id",
  "token": "123456",
  "reference": "token-reference"
}
```

**Response:**
```json
{
  "responseCode": "00",
  "responseDescription": "Request was approved"
}
```

**Effect:** Batch and all its transactions move to appropriate status based on debitMode

**Location:** `ClientBatchApiController.java`





#### Reject Batch

```
POST /api/client/batch/reject
```

**Purpose:** Rejects a pending batch

**Request Body:**
```json
{
  "requestId": "batch-id",
  "message": "Budget not approved"
}
```

**Response:** ActionResponseDto

**Effect:** Batch and all transactions marked as REJECTED

**Location:** `ClientBatchApiController.java`





#### Cancel Batch

```
POST /api/client/batch/cancel
```

**Purpose:** Cancels a pending batch (initiator only)

**Request Body:**
```json
{
  "requestId": "batch-id"
}
```

**Response:** Batch DTO with status CANCELLED

**Eligible Statuses:** INITIATED, PENDING, PARTIALLY_APPROVED

**Location:** `ClientBatchApiController.java`





#### Get All Batches

```
GET /api/client/batch/all
```

**Purpose:** Retrieves all batches for the current client

**Query Parameters:** None

**Response:** Array of batch DTOs

```json
[
  {
    "id": "batch-id-1",
    "reference": "Payroll January 2024",
    "type": "INTERNAL_TRANSFER",
    "status": "COMPLETED",
    "debitMode": "BULK",
    "fileName": "payroll_jan_2024.csv",
    "created": "2024-01-07T09:00:00"
  }
]
```

**Location:** `ClientBatchApiController.java`

**Deprecation Note:** Use `/paginated` endpoint instead for better performance.




#### Get Batches (Paginated)

```
GET /api/client/batch/paginated
```

**Purpose:** Retrieves paginated batches for the current client with optional search

**Query Parameters:**
- `draw` (required) - DataTables draw counter for request tracking
- `start` (required) - First record offset (0-based)
- `length` (required) - Number of records per page (max 100)
- `search` (optional) - Search term for filtering by batch reference

**Response:** DataTableDto with pagination metadata

```json
{
  "draw": 1,
  "start": 0,
  "recordsTotal": 50,
  "recordsFiltered": 50,
  "data": [
    {
      "id": "batch-id-1",
      "reference": "Payroll January 2024",
      "type": "INTERNAL_TRANSFER",
      "status": "COMPLETED",
      "debitMode": "BULK",
      "fileName": "payroll_jan_2024.csv",
      "created": "2024-01-07T09:00:00"
    }
  ]
}
```

**Sorting:** Results sorted by `updated` descending (most recently modified first)

**Location:** `ClientBatchApiController.java`





#### Get Batch Transactions

```
GET /api/client/batch/{batchId}/transactions
```

**Purpose:** Retrieves all transactions within a batch

**Path Parameters:**
- `batchId` - Batch ID

**Response:** Array of transaction DTOs

**Location:** `ClientBatchApiController.java`





#### Download Batch Summary Report

```
GET /api/client/batch/{batchId}/report/summary
```

**Purpose:** Downloads PDF summary report

**Path Parameters:**
- `batchId` - Batch ID

**Response:** PDF file download

**Content-Type:** `application/pdf`

**Filename:** `Batch-Payment-Summary-Report-{timestamp}.pdf`

**Location:** `ClientBatchApiController.java`





#### Download Batch Detailed Report

```
GET /api/client/batch/{batchId}/report/detailed
```

**Purpose:** Downloads CSV with all batch transactions

**Path Parameters:**
- `batchId` - Batch ID

**Response:** CSV file download

**Content-Type:** `application/csv`

**Filename:** `Batch-Payment-Detailed-Report-{timestamp}.csv`

**Location:** `ClientBatchApiController.java`





#### Download Failed Payments Report

```
GET /api/client/batch/{batchId}/report/failed
```

**Purpose:** Downloads CSV with only failed transactions

**Path Parameters:**
- `batchId` - Batch ID

**Response:** CSV file download

**Content-Type:** `application/csv`

**Filename:** `Batch-Payment-Failed-Report-{timestamp}.csv`

**Location:** `ClientBatchApiController.java`





#### Resend Batch Approval Token

```
POST /api/client/batch/resendToken
POST /api/client/batch/resendToken/alternateChannel
```

**Purpose:** Resends batch approval token

**Request/Response:** Same as transaction resend endpoints

**Location:** `ClientBatchApiController.java`




### Standing Orders

Recurring monthly payments (INTERNAL + RTGS). Schedule is approved once at creation per the participant's `AuthType`; each occurrence then auto-processes via `StandingOrderProcessor` cron — unless `requireAuthPerExecution=true`, in which case each monthly run goes through full maker-checker.

**Required Permission:** `ROLE_CLIENT` (see the banner at the top). Approve/reject additionally require
`ROLE_CLIENT_APPROVE_TRANSACTION`, enforced by `AuthorizationService` rather than by an HTTP rule; the
initiator-only actions (cancel / pause / resume) are enforced by an ownership check in the service.

Note the client-facing standing-order **pages** (`/standing-orders/**`) are not in the `hasRole("CLIENT")`
matcher list in `SecurityConfig` — they fall through to `anyRequest().authenticated()`. The API under
`/api/client/standing-order/**` *is* covered by the client rule.

| Method | Path | Purpose |
|---|---|---|
| `POST` | `/api/client/standing-order/initiate` | Create a new schedule. Validates source-account ownership + read-only flag, frequency=MONTHLY, occurrence/end-date caps. Returns `ActionResponseDto` (`responseCode 003` = pending another approver, `00` = SIMPLE auto-approves with OTP). |
| `POST` | `/api/client/standing-order/initiate/approval` | Approver requests an OTP for the queued action. Returns `actionId` + `reference` for the OTP step. Rejects with code `03` if approver = initiator (self-approval guard). |
| `POST` | `/api/client/standing-order/approve` | Submit OTP `token` + `actionId` + `reference` to approve. Returns the updated `StandingOrderDto` with status `PARTIALLY_APPROVED` (EXTENDED first approval) or `ACTIVE`. |
| `POST` | `/api/client/standing-order/reject` | Approver rejects an INITIATED or PARTIALLY_APPROVED schedule with a `message` reason. Returns the schedule with status `REJECTED`. |
| `POST` | `/api/client/standing-order/resendToken` | Resend OTP via current channel. |
| `POST` | `/api/client/standing-order/resendToken/alternateChannel` | Resend OTP via alternate channel (email ↔ SMS). |
| `POST` | `/api/client/standing-order/{id}/cancel` | Initiator-only cancel. Allowed states: `INITIATED`, `PARTIALLY_APPROVED`, `ACTIVE`, `RETRYING`, `PAUSED`. |
| `POST` | `/api/client/standing-order/{id}/pause` | Initiator-only pause. Allowed states: `ACTIVE`, `RETRYING`. |
| `POST` | `/api/client/standing-order/{id}/resume` | Initiator-only resume. Allowed states: `PAUSED`. Advances `nextMonthlyDate` past any pause-spanning months. |
| `GET` | `/api/client/standing-order/paginated?draw&start&length&search` | DataTable list of the current client's schedules. |
| `GET` | `/api/client/standing-order/{id}` | Single schedule with attached `executionSummary`. |
| `GET` | `/api/client/standing-order/{id}/executions?draw&start&length` | Paginated transaction history for that schedule. |
| `GET` | `/api/client/standing-order/{id}/summary` | Execution stats: total / successful / failed / pending counts + amounts. |

**Location:** `ClientStandingOrderApiController.java`

#### Back-office (read-only)

Per business decision, back-office cannot initiate / approve / reject / pause / resume / cancel a standing order — it's a customer mandate. Exceptional cancellations (fraud, deceased client, court order) are handled via internal escalation outside the app.

**Required Permission:** `ROLE_ADMIN` **or** `CORPORATE_STANDING_ORDERS_VIEW` — a granular authority matched
in `SecurityConfig` on `GET /api/back-office/client/*/standing-order/**`. (The old `ROLE_BACK_OFFICE_*`
bundles are `PermissionScope.LEGACY` and are checked by **nothing**.) Seeded roles holding it: System Support,
System Support Supervisor, Auditor.

| Method | Path | Purpose |
|---|---|---|
| `GET` | `/api/back-office/client/{clientId}/standing-order/paginated?draw&start&length&search` | Server-side paginated standing orders for a corporate client (used by the Standing Orders DataTable on the corporate-client view). |
| `GET` | `/api/back-office/client/{clientId}/standing-order/{id}` | Single schedule with attached `executionSummary`. |
| `GET` | `/api/back-office/client/{clientId}/standing-order/{id}/executions?draw&start&length` | Paginated transaction history. |
| `GET` | `/api/back-office/client/{clientId}/standing-order/{id}/summary` | Execution stats. |

**Location:** `BackOfficeStandingOrderApiController.java`

#### QA / ops scaffold

| Method | Path | Purpose |
|---|---|---|
| `POST` | `/api/back-office/utility/standing-orders/run-now?date=YYYY-MM-DD&orderId=...` | Manually trigger the standing-order processor for a specific date and/or single order. Useful for surgical retry simulations or replaying a missed cron tick. |

**Required Permission:** `ROLE_ADMIN` or `SYSTEM_SETTINGS_MANAGE`, matched in `SecurityConfig` (the rule sits
**above** the `/api/back-office/utility/**` → `ZIMRA_PROCESS` catch-all). There is **no `@Secured`** on it.

⚠️ **OFF by default.** The handler returns **404** — not 403 — unless `serviceConfig.qaStandingOrderRunNowEnabled`
is true, and that flag defaults to `false`. It is a QA/ops back door that can **double-execute** standing
orders, so it must never be reachable in production; the 404 is deliberate, so prod does not even reveal that
the route exists.

**Location:** `BackOfficeUtilityApiController.java`

The other utility endpoint (`POST /api/back-office/utility/inquiry`) serves the back-office ZIMRA lookups and
requires `ROLE_ADMIN` or `ZIMRA_PROCESS`. `POST .../register` is GONE: a corporate registers its own tax accounts
through `ClientZimraApiController` (below).

---

### Service Requests

All service request endpoints are under `/api/client/service-request/`

**Required Permission:** `ROLE_CLIENT` (see the banner at the top — the client API has no method security).

#### Initiate Service Request

```
POST /api/client/service-request/initiate
```

**Purpose:** Creates a new service request and enters approval workflow

**Request Body:**
```json
{
  "type": "CASH_INSTRUCTION",
  "sourceAccount": "account-id",
  "feeAccount": "fee-account-id",
  "details": "Delivery instructions",
  "notificationEmails": ["manager@company.com"]
}
```

**Response:**
```json
{
  "responseCode": "00",
  "resourceId": "request-id",
  "responseDescription": "Service request has been submitted and is pending approval"
}
```

**Validation:**
- For CASH_INSTRUCTION: Source account must be cash-request eligible — read-only custodial, or full-access USD bank account (not a wallet) when `ClientFeature.USD_CASH_REQUESTS` is on for the client

**Location:** `ClientServiceRequestApiController.java`



#### Initiate Service Request Approval

```
POST /api/client/service-request/initiate/approval
```

**Purpose:** Starts approval process (generates 2FA token)

**Request Body:**
```json
{
  "requestId": "request-id"
}
```

**Response:**
```json
{
  "responseCode": "00",
  "resourceId": "action-id",
  "tokenReference": "ref-abc-123",
  "deliveryChannel": "email"
}
```

**Location:** `ClientServiceRequestApiController.java`



#### Approve Service Request

```
POST /api/client/service-request/approve
```

**Purpose:** Approves request with 2FA token

**Request Body:**
```json
{
  "resourceId": "request-id",
  "actionId": "action-id",
  "token": "123456"
}
```

**Response:**
```json
{
  "id": "request-id",
  "status": "COMPLETED",
  "responseCode": "00",
  "responseDescription": "Service request has been approved and processed successfully"
}
```

**Response Codes:**
- `"00"` - Fully approved
- `"01"` - Partially approved (EXTENDED auth, need one more approver)
- `"02"` - Rejected

**Location:** `ClientServiceRequestApiController.java`



#### Reject Service Request

```
POST /api/client/service-request/reject
```

**Purpose:** Rejects a pending service request

**Request Body:**
```json
{
  "requestId": "request-id",
  "message": "Insufficient documentation"
}
```

**Response:** ServiceRequestDto with status REJECTED

**Location:** `ClientServiceRequestApiController.java`



#### Cancel Service Request

```
POST /api/client/service-request/cancel
```

**Purpose:** Cancels a pending service request (initiator only)

**Request Body:**
```json
{
  "requestId": "request-id"
}
```

**Response:** ServiceRequestDto with status CANCELLED

**Eligible Statuses:** INITIATED, PENDING, PARTIALLY_APPROVED

**Location:** `ClientServiceRequestApiController.java`



#### Get Service Requests (Paginated)

```
GET /api/client/service-request/paginated
```

**Purpose:** DataTables-format page of the current client's service requests

**Query Parameters:** `draw`, `start`, `length`, `search` — see [Pagination](#pagination)

**Response:** `DataTableDto` of `ServiceRequestDto`

**Location:** `ClientServiceRequestApiController.java`

*(There is no `/api/client/service-request/all` — it was removed. Use `/paginated`.)*



#### Download Service Request Report

```
GET /api/client/service-request/{requestId}/report
```

**Purpose:** Downloads the PDF for a single service request

**Content-Type:** `application/pdf`

**Location:** `ClientServiceRequestApiController.java`



#### Resend Service Request Approval Token

```
POST /api/client/service-request/resendToken
POST /api/client/service-request/resendToken/alternateChannel
```

**Purpose:** Resends approval token (same or alternate channel)

**Request/Response:** Same as transaction resend endpoints

**Location:** `ClientServiceRequestApiController.java`



---

### Approval Tiers

Authority-level configuration and approval progress for clients on `AuthType.TIERED`. Back office configures 1-5 authority levels per corporate client (name, member list, required-approvals quorum, per-currency USD/ZWG max amounts — strictly increasing across levels) from the corporate client → Approval Authority Levels tab. Each user holds exactly one level. Actions route to the lowest level whose limit covers the amount + currency and are approvable by anyone at or above that level.

#### Back-office configuration

**Required Permission:** `ROLE_ADMIN` **or** `APPROVAL_TIERS_VIEW` for the GETs; `ROLE_ADMIN` or
`APPROVAL_TIERS_MANAGE` for the `PUT` (the GET rule is matched **first**, so a viewer can read but not save).
Seeded roles: `APPROVAL_TIERS_VIEW` → System Support, System Support Supervisor, Auditor;
`APPROVAL_TIERS_MANAGE` → System Support Supervisor only.

| Method | Path | Purpose |
|---|---|---|
| `GET` | `/api/back-office/client/{clientId}/approval-tiers` | Current authority-level configuration for a corporate client. |
| `PUT` | `/api/back-office/client/{clientId}/approval-tiers` | Replace-all save of the authority-level configuration. Body: `{"tiers": [...]}`. Quorum snapshots already captured by in-flight actions are unaffected. |
| `GET` | `/api/back-office/client/{clientId}/approval-tiers/report` | PDF download of the client's Approval Authority Profile. |
| `GET` | `/api/back-office/client/{clientId}/approval-tiers/history/paginated?draw&start&length` | DataTable change history — every authority-level edit, with actor, IP, and diff. |

**Location:** `BackOfficeApprovalTierApiController.java`, `BackOfficeApprovalTierAuditLogApiController.java`

#### Client approval-progress context

Drives the approval-progress panel on the transaction details page (required authority level, X-of-N progress, who can approve and who has, event timeline).

**Required Permission:** `ROLE_CLIENT`

| Method | Path | Purpose |
|---|---|---|
| `GET` | `/api/client/approval-tiers/action/{actionId}/context` | Approval-progress context for a queued action belonging to the calling participant: `requiredLevel`, `requiredLevelName`, `requiredApprovals`, `approvedCount`, `qualifyingApproverCount`, `qualifyingApprovers` (users at or above the required level, each with their approval status), `events`, `currentUserCanApprove`. Returns a null body for non-TIERED actions. |
| `GET` | `/api/client/approval-tiers/resource/{resourceId}/context` | Same context looked up by the underlying resource id (transaction, batch, etc.) — saves a round-trip when the page only knows its own id. Returns a null body for non-TIERED actions. |

**Location:** `ClientApprovalTierApiController.java`

---

### Multi-Profile Access

One login reaching several companies. A user's **home** company stays on `users.participant_id`; additional
companies are links carrying their **own** client permission set. Switching re-issues the session principal
for the target company. Gated by `ClientFeature.MULTI_PROFILE_ACCESS`, resolved on the user's **home**
company type — every endpoint below **refuses** (not merely hides) when it is off. See [Multi-Profile Access flow](../flows/multi-profile-access-flow.md).

#### Back-office link management

**Required Permission:** `PROFILE_ACCESS_VIEW` (reads) / `PROFILE_ACCESS_MANAGE` (writes) — matched
*before* the generic `/api/back-office/client/*/user/**` rules.

| Method | Path | Purpose |
|---|---|---|
| `GET` | `/api/back-office/client/{clientId}/user/{userId}/profile-access` | Home company (first, `home=true`, no `linkId`) plus every link — **including suspended ones**, so the card can offer to restore them. |
| `GET` | `.../profile-access/linkable-profiles` | Companies still grantable: **active** participants of any client type (corporate **or individual**), minus the home company and anything already linked. |
| `GET` | `.../profile-access/duplicates?participantId=` | Users at the target company sharing this user's email or mobile — the separate per-company login this feature retires. A warning only; nothing is auto-merged. |
| `POST` | `.../profile-access` | Grant access. Body: `{"participantId": "...", "permissions": ["APPROVE_TRANSACTION", ...]}` (the five client suffixes). Refuses back-office users/targets, the home company, and an existing link (restore it instead). |
| `PUT` | `.../profile-access/{linkId}/permissions` | Change the mandate at ONE company. Body: `{"permissions": [...]}`. |
| `PUT` | `.../profile-access/{linkId}/status` | Suspend or restore. Body: `{"active": true\|false}`. A suspended link blocks the next switch and every cross-company read. |
| `DELETE` | `.../profile-access/{linkId}` | Soft-delete the link. The audit trail keeps the record that the access existed. |

**Location:** `BackOfficeProfileAccessApiController.java`

#### Client switching & My Profiles

**Required Permission:** `ROLE_CLIENT`. Both are scoped to the **caller** — the user id comes from the
principal, never the request. There is deliberately **no** endpoint that takes a company id and reads it: the
My Profiles page is rendered server-side from the caller's own links, so there is no IDOR surface.

| Method | Path | Purpose |
|---|---|---|
| `GET` | `/api/client/profiles` | The companies the caller can switch into right now (home first). Read live, so a link granted or suspended mid-session shows up without a re-login. A single-company user gets exactly one entry. |
| `POST` | `/api/client/profiles/switch` | Make `{"participantId": "..."}` the session's active company. Re-validates an **ACTIVE link (or home)** against the database on every call, rebuilds the principal from **that company's** permissions, and audits `PROFILE_SWITCHED`. No re-authentication; 2FA is not re-prompted. |

**Location:** `ClientProfileApiController.java`

---

### Other client APIs

All gated by `hasRole("CLIENT")` only.

| Controller | Base path | Endpoints |
|---|---|---|
| `ClientBeneficiaryApiController` | `/api/client/beneficiary/` | `POST` (create) · `GET` (all) · `GET active` · `GET active/{type}` · `GET {id}` · `GET paginated` · `POST {id}/initiate-approval` · `POST approve` · `POST reject` · `POST resendToken[/alternateChannel]` · `POST {id}/cancel` · `DELETE {id}` (archive — beneficiaries are immutable, so "edit" is archive + re-create) |
| `ClientAccountApiController` | `/api/client/{clientId}/account/` | `GET {accountId}/balance` · `GET {accountId}/statement` and `.../statement/{startDate}/{endDate}` · `GET {accountId}/details` · `GET {accountNumber}/inquiry` · `GET {accountId}/statement/{reference}/download/{reportType}` |
| `ClientServiceRequestBatchApiController` | `/api/client/service-request-batch/` | `POST` (CSV upload) · `POST initiate/approval` · `POST approve` · `POST reject` · `POST cancel` · `POST resendToken[/alternateChannel]` · `GET paginated` · `GET {batchId}/instructions` · `GET {batchId}/report/summary` (PDF) · `GET {batchId}/report/detailed` (CSV) — one upload → one approval → one consolidated email/PDF |
| `ClientAttachmentApiController` | `/api/client/attachments` | Chunked upload: `POST /sessions` · `GET /sessions/{sessionId}` · `PUT /sessions/{sessionId}/chunks/{chunkNumber}` · `POST /sessions/{sessionId}/complete` · `DELETE /sessions/{sessionId}`. Then `GET` (list) · `GET /{attachmentId}/download` · `DELETE /{attachmentId}` |
| `ClientInternationalBankApiController` | `/api/client/international-banks` | `GET` — SWIFT/correspondent bank directory for telegraphic transfers |
| `ClientUtilityApiController` | `/api/client/utility` | `POST inquiry` — utility/biller lookup (airtime, ZIMRA) |
| `ClientZimraApiController` | `/api/client/zimra` | The corporate's own ZIMRA registration, class-level `@Secured("ROLE_CLIENT_INITIATE_TRANSACTION")`: `POST verify-tin` (server-side taxpayer verify) · `POST registration` (capture: TIN + the whole account set; queues `Action.ZIMRA_REGISTRATION`, forced SIMPLE, and returns the initiator's OTP context) · `POST registration/approve` (the initiator's confirmation — sends SIGN_UP; `token` is null when the participant has 2FA off) · `POST registration/{id}/cancel` · `POST registration/resendToken`, `.../alternateChannel` (initiator only) |
| `ClientApprovalTierApiController` | `/api/client/approval-tiers` | Documented under [Approval Tiers](#approval-tiers) |

### Shared / session APIs

| Controller | Endpoint | Access |
|---|---|---|
| `SessionController` | `POST /api/session/keep-alive` | Authenticated. Requires a CSRF token like every other endpoint — the front end supplies it via `initializeCsrf()` in `helper.js`. |
| `ExchangeRatesApiController` | `GET /api/exchange-rates` | Authenticated (client and back office both use it). Cached 32 min. |
| `UserApiController` | `POST /api/user/acceptTerms` · `POST /api/user/change-password` | Authenticated |
| `AuthApiController` | `POST /api/auth/change-password` | **Public** (token-based reset) |
| `MultiFactorAuthApiController` | `POST /api/multi-factor-auth` (+ `resendToken`, `resendToken/alternateChannel`) | Authenticated |

---

### Admin APIs

All under `/api/admin/`. Each is gated on `ROLE_ADMIN` **or** the granular authority named — see
[role-access-matrix.md](role-access-matrix.md) for the rules in evaluation order.

| Controller | Endpoints | Permission |
|---|---|---|
| `AdminUserApiController` | `GET /api/admin/user/paginated` | `USERS_VIEW` |
| | `POST /{userId}/initiatePasswordReset` · `PUT /{userId}/status` · `PUT /{userId}/roles` · `PUT /{userId}/details` | `USERS_MANAGE` |
| `AdminRoleApiController` | `GET /api/admin/role/paginated` | `ROLES_VIEW` **or** `USERS_MANAGE` (the user form assigns roles, so it may list them) |
| | `POST /api/admin/role` · `PUT /{roleId}` · `DELETE /{roleId}` | `ROLES_MANAGE` |
| `AdminPermissionApiController` | `GET /api/admin/permission/all` | `ROLES_VIEW` **or** `USERS_MANAGE` |
| `AdminDepartmentApiController` | `GET /api/admin/department/paginated` | `DEPARTMENTS_VIEW` |
| | `POST` · `PUT /{departmentId}` · `DELETE /{departmentId}` | `DEPARTMENTS_MANAGE` |
| `AdminSystemSettingApiController` | `GET /api/admin/system-settings/key/{key}` | `SYSTEM_SETTINGS_VIEW` |
| | `PUT /api/admin/system-settings/key/{key}` | `SYSTEM_SETTINGS_MANAGE` — system-wide runtime settings (`AUDIT_ENABLED`, thresholds, branch codes); no restart needed. Client-facing feature gates are on the Client Features screen, not here |
| `AuditLogApiController` | `GET /api/admin/audit/export` | **`AUDIT_EXPORT`** — this rule is matched **before** the one below, deliberately: taking a copy away is a different decision from reading on screen. No seeded role holds it; only `ROLE_ADMIN`. |
| | `GET /api/admin/audit/paginated` · `/stats` · `/health` · `/{id}` | `AUDIT_VIEW` |

### Back-office APIs

All under `/api/back-office/`. Same rule: `ROLE_ADMIN` **or** the authority named.

| Controller | Base path | Permission |
|---|---|---|
| `BackOfficeTransactionApiController` | `/api/back-office/transactions` — `GET paginated` (the ONE back-office history: ordinary transfers for a `TRANSFER_VIEW` holder, the bank's own tax payments for a `ZIMRA_TAX_PAY_INITIATE` / `_APPROVE` holder, both for a holder of both or `ROLE_ADMIN`; decided from the session, department-scoped as before), `GET {id}/report` | `paginated`: `TRANSFER_VIEW` or either tax permission · `{id}/report`: `TRANSFER_VIEW` |
| | `POST initiate`, `POST cancel` | `TRANSFER_INITIATE` |
| | `POST initiate/approval`, `POST approve`, `POST reject` | `TRANSFER_APPROVE` |
| | `POST resend-token`, `POST resendToken/alternateChannel` | `TRANSFER_INITIATE` **or** `TRANSFER_APPROVE` (resends serve both 2FA flows) |
| `BackOfficeRtgsTransactionApiController` | `/api/back-office/transactions/rtgs` — `GET`, `GET /{id}/report`, `GET /download` | `RTGS_VIEW` |
| | `POST /{id}/approve`, `POST /{id}/reject` | `RTGS_APPROVE` |
| `BackOfficeWalletOutcomeApiController` | `/api/back-office/transactions/wallet-outcomes` — `GET` (DataTables page of every held bank↔wallet transfer and held utility payment across all clients, oldest first; each row carries its `state` — `WALLET_CREDIT_UNCONFIRMED` / `WALLET_DEBIT_UNCONFIRMED` / `BANK_CREDIT_UNCONFIRMED` / `UTILITY_PAYMENT_UNCONFIRMED` — its provider (utility rows), the client's name and `checkingAutomatically` — an enquiry job still asks about it, so it cannot be settled yet), `GET /count` (feeds the dashboard chip), `POST /{id}/settle` (`verdict`, `reason`, `verified`, `expectedState` — the state the officer checked; refused when the payment has moved on since or a job is still checking it; answers the row as it now stands, final `responseCode` included) | `WALLET_OUTCOME_PROCESS` — one permission reads AND settles; no `@PreAuthorize`, the URL rule is the whole gate |
| | `POST /{id}/settle` (body `{verdict: PAID\|DECLINED, reason ≤ 500, verified}`) — settles the line on the officer's verdict. Refused (400) unless `verified` is true (the refusal is audited as DENIED first), and when the line was settled meanwhile ("no longer awaiting an outcome"). The reason goes to the audit record (`WALLET_OUTCOME_SETTLED`) only, never onto the transaction. Answers with the line as it now stands: a non-null `state` means still held — a confirmed wallet debit whose bank credit then got no answer | `WALLET_OUTCOME_PROCESS` |
| `BackOfficeBankTaxApiController` | `/api/back-office/zimra` — the bank's OWN ZIMRA tax. **Registration** (delegates to `ZimraRegistrationService`, the service a corporate's own registration uses): `POST registration/verify-tin` · `POST registration` (body `{tin, accounts: [{accountNumber, branchCode}]}` — numbers, not ids; the server inquires every account again and keeps nothing else the browser said) · `POST registration/approve` (the capturer's own confirmation, sends SIGN_UP) · `POST registration/{id}/cancel` · `POST registration/resendToken`, `.../alternateChannel`. **Payments** (delegates to `TransactionService`; there is no list here — bank tax payments are read on `/api/back-office/transactions/paginated`): `POST payments/initiate` (the controller stamps `UTILITY` / `PAYMENT` / `ZIMRA` / `DOMESTIC_TAX` and clears any id; body `{sourceAccountId, amount, currency, beneficiaryAccount: the bank's TIN}`; answers `003` when queued) · `POST payments/initiate/approval`, `approve`, `reject`, `cancel` · `POST payments/resend-token`, `resendToken/alternateChannel` (only for a `BANK_TAX_PAYMENT` action) · `GET payments/{id}/report`. Every by-id endpoint answers 404 for a row that is not a bank tax payment or belongs to another department | `ZIMRA_TAX_PAY_INITIATE` (registration, initiate, cancel) / `ZIMRA_TAX_PAY_APPROVE` (approval, approve, reject, resend) / either (GETs). No `@PreAuthorize`: URL rules + the service gates + the approval engine |
| `BackOfficeTelegraphicTransferApiController` | `/api/back-office/transactions/telegraphic-transfer` — `GET`, `GET /{id}/review`, `GET /download`, `GET /{id}/telegraphic-transfer-application` | `TELEGRAPHIC_TRANSFER_VIEW` |
| | `POST /{id}/approve` | `TELEGRAPHIC_TRANSFER_APPROVE` |
| | `POST /{id}/reject` | `TELEGRAPHIC_TRANSFER_PROCESS` **or** `_APPROVE` |
| | `POST /{id}/process`, `/request-info`, `/resume`, `/notes` | `TELEGRAPHIC_TRANSFER_PROCESS`. Maker-checker is enforced in the service: the approver must differ from the processor. |
| `BackOfficeBatchApiController` | `/api/back-office/batch` — `GET paginated`, `GET {id}/transactions`, `GET {id}/report/{summary\|detailed\|entries\|failed}` | `BATCH_VIEW` |
| | `POST` (upload), `POST cancel` | `BATCH_INITIATE` |
| | `POST initiate/approval`, `POST approve`, `POST reject` | `BATCH_APPROVE` |
| | `POST resendToken[/alternateChannel]` | `BATCH_INITIATE` **or** `BATCH_APPROVE` |
| `BackOfficeBulkOnboardingApiController` | `/api/back-office/onboarding/bulk/{individuals\|corporates}` — onboarding many clients from one CSV or .xlsx file (multipart field `file`). `GET /template?format=xlsx\|csv` (the empty template; .xlsx adds a "How to fill it" sheet) · `POST /check` (reads the file and checks every row: the single onboarding's own rules, no repeated username, company or account within the file, at most 300 accounts per file and one to five per row, each looked up at the bank and accepted only if the bank names a holder who matches the row (an individual: the same mobile, or the same surname and a first name; a corporate: the same company name, ignoring case, punctuation and words like "(Pvt) Ltd") and it is linked to no client yet; the number linked is the one the bank returns; nothing is saved or sent, and the check is recorded as `BULK_ONBOARDING_FILE_CHECKED`) · `POST` (checks again and, only if every row is fine, submits the file as ONE `BULK_ONBOARD_INDIVIDUALS` / `BULK_ONBOARD_CORPORATES` change request; answers `003` with the request id, or `00` with the second-person check off). Both answer the same report: `responseCode` (`00` / `003` / `06` refused), `fileErrors` for a file that could not be read, and per row `errors` and the `accounts` as the bank described them (the holder's name included, for the checker). On approval each row is applied in its own transaction (profile, login, accounts); the request's `outcome` (JSON `{"rows": [...]}`) records every row and is saved after each one, every account link is recorded as `CLIENT_ACCOUNTS_LINKED` and every failed row as `BULK_ONBOARDING_ROW_FAILED`, and the request ends `FAILED`, naming the rows, if any did not land. With the second-person check off a submit applies at once; a `06` saying "Applied in part" means some rows landed. Limits: 200 rows, 1 MB, CSV or .xlsx (old .xls is refused) | `ONBOARDING_INITIATE`. With the check off, also the operation's own permission (`INDIVIDUALS_MANAGE` / `CORPORATE_DETAILS_MANAGE`) and `CORPORATE_ACCOUNTS_MANAGE` |
| `BackOfficeAccountApiController` | `GET /api/back-office/accounts/{accountNumber}/details` | `TRANSFER_INITIATE` **or** `CORPORATE_ACCOUNTS_VIEW` (account inquiry also serves the transfer capture form) |
| | `GET /api/back-office/accounts/client/{clientId}` | `CORPORATE_ACCOUNTS_VIEW` |
| | `DELETE /api/back-office/accounts/client/{clientId}/account/{accountId}` | `CORPORATE_ACCOUNTS_MANAGE` |
| `BackOfficeClientUserApiController` | `/api/back-office/client/{clientId}/user` — `GET /paginated` | `CORPORATE_USERS_VIEW` |
| | `POST /initiatePasswordReset` · `PUT /status` · `PUT /{userId}/details` · `PUT /{userId}/permissions` · `DELETE /{userId}/delete` | `CORPORATE_USERS_MANAGE` |
| `BackOfficeProfileAccessApiController` | `/api/back-office/client/{clientId}/user/{userId}/profile-access` | `PROFILE_ACCESS_VIEW` / `PROFILE_ACCESS_MANAGE` — see [Multi-Profile Access](#multi-profile-access). Matched **before** the generic user rules. |
| `BackOfficeBeneficiaryApiController` | `GET /api/back-office/client/{clientId}/beneficiary/paginated` | `CORPORATE_BENEFICIARIES_VIEW` |
| `BackOfficeStandingOrderApiController` | `/api/back-office/client/{clientId}/standing-order` | `CORPORATE_STANDING_ORDERS_VIEW` (read-only — see [Standing Orders](#standing-orders)) |
| `BackOfficeApprovalTierApiController` / `...AuditLogApiController` | `/api/back-office/client/{clientId}/approval-tiers[/history]` | `APPROVAL_TIERS_VIEW` / `APPROVAL_TIERS_MANAGE` |
| `ClientApiController` (back office) | `GET /api/back-office/client/{clientType}/all`, `GET /{clientType}/paginated` | `CORPORATES_VIEW` |
| | `PUT /{clientId}/details`, `PUT /status` | `CORPORATE_DETAILS_MANAGE` |
| `BackOfficeAttachmentApiController` | `/api/back-office/attachments` (same chunked-upload shape as the client one) | Back-office backstop: any back-office `_VIEW` |
| `BackOfficeUtilityApiController` | `POST /api/back-office/utility/inquiry` | `ZIMRA_PROCESS` |
| | `POST /api/back-office/utility/standing-orders/run-now` | `SYSTEM_SETTINGS_MANAGE` + the `qaStandingOrderRunNowEnabled` flag (**off** by default → 404) |
| `BackOfficeStpMessageApiController` | `/api/back-office/stp/messages` — `GET paginated`, `GET {id}`, `GET business-day-status` (proxied to trustlink-integration) | `STP_MESSAGES_VIEW` |
| | `GET /api/back-office/stp/messages/export` — the filtered list as a CSV download (same filter params as `paginated`; `from`/`to` REQUIRED and capped by the `STP_MESSAGES_MAX_RANGE_DAYS` runtime setting, default 31 — an unbounded sweep is the upstream query that times out; pages the upstream to a 50 000-row cap, truncation announced in the file; recorded on the audit trail as `STP_MESSAGES_EXPORTED`) | `STP_MESSAGES_EXPORT` (own rule ABOVE the view rule — export is never a rider on VIEW) |
| `BackOfficeStpHolidayApiController` | `/api/back-office/stp/holidays` — `GET` (list), `GET business-day-status` / `POST` (add), `DELETE {id}` | `RTGS_HOLIDAYS_VIEW` / `RTGS_HOLIDAYS_MANAGE` |
| `BackOfficeStpMessageActionApiController` | `POST /api/back-office/stp/messages/{id}/resubmit` (body `{reason}`) | `STP_MESSAGE_RESUBMIT_INITIATE` |
| | `POST /api/back-office/stp/messages/{id}/repair` (body `{reason, changes}` — whitelist `beneficiaryAccount`, `beneficiaryName`, `paymentNarration`; values equal to the message's current ones are dropped) | `STP_MESSAGE_REPAIR_INITIATE` |
| | `POST /api/back-office/stp/messages/{id}/reprocess` (body `{reason}` — re-settle a failed inbound credit unchanged) | `STP_MESSAGE_REPROCESS_INITIATE` |
| | `POST /api/back-office/stp/message-actions/initiate/approval`, `POST .../approve`, `POST .../reject` | any of `STP_MESSAGE_RESUBMIT_APPROVE` / `STP_MESSAGE_REPAIR_APPROVE` / `STP_MESSAGE_REPROCESS_APPROVE` (shared decision endpoints; the service routes each request to ITS action's permission). Maker ≠ checker enforced by the standard `QueuedAction` machinery; approval instructs trustlink and a refusal marks the request `FAILED` without disturbing the recorded decision. |
| | `POST /api/back-office/stp/message-actions/{id}/cancel` | any of the three `STP_MESSAGE_*_INITIATE` — service enforces maker-only (or `ROLE_ADMIN`) |
| | `POST /api/back-office/stp/message-actions/resend-token`, `POST .../resendToken/alternateChannel` | any of the three `STP_MESSAGE_*_APPROVE` — a fresh 2FA code for the approval (the CODE is resent; the message is not) |
| | `GET /api/back-office/stp/message-actions/pending[?swiftMessageId=]`, `GET .../pending/ids`, `GET .../pending/list`, `GET .../summary`, `GET .../history?swiftMessageId=` | `STP_MESSAGES_VIEW` (action panel, list row badges, the Awaiting-approval queue, work-queue tiles). `pending/list` is the whole approval queue from LOCAL rows — the upstream search cannot filter on a local pending action, so the tile opens this rather than narrowing the messages table. `history` returns the message's DECIDED requests (rejected/cancelled/failed included) for the journey timeline. |

---



## Web UI Routes

All web UI routes serve server-rendered Thymeleaf templates.

### Authentication Routes

`AuthController` is mapped at **`/auth`** — there are no bare `/login` or `/logout` routes.

| Method | Path | Template / effect |
|---|---|---|
| `GET` | `/auth/login` | `auth/login.html`. Public. Query params `?error=`, `?expired=invalid\|session\|account`, `?logout=success` select the banner message. |
| `POST` | `/auth/login` | Spring Security's `loginProcessingUrl`. |
| `POST` | `/auth/logout` | Audits `LOGOUT`, invalidates the session, deletes `JSESSIONID`, redirects to `/auth/login?logout=success`. |
| `GET` | `/auth/multi-factor-auth` | 2FA code entry page. |
| `GET` | `/auth/change-password/{token}` | Password-reset landing, reached from the emailed link. There is **no** `/auth/forgot-password` or `/auth/reset-password` — a reset is initiated by an admin. |
| `GET` | `/auth/resume` | Returns the user to the page they were on before the login bounce (MFA completion is AJAX, so it cannot rely on Spring's own saved-request redirect). |

**Location:** `AuthController.java`

### Home

`HomeController` maps the bare root. **There is no `/dashboard` route.**

| Method | Path | Template |
|---|---|---|
| `GET` | `/` | `client/index` **or** `backoffice/index`, chosen by authority: a user holding `ROLE_CLIENT` gets the client home; a pure back-office user (any back-office permission, or `ROLE_ADMIN`) gets the back-office dashboard. A user holding **both** is treated as a client. |
| `GET` | `/support` | `home/support` |

Both index templates receive `termsAccepted` — the terms interceptor redirects a non-accepting user back to
`/`, so the back-office dashboard must host the same acceptance modal as the client home.

**Location:** `HomeController.java`

### Transfers

#### Internal Transfer Page
```
GET /transfer/internal
```

**Template:** `client/transfer.html`

**Permission:** `ROLE_CLIENT_INITIATE_TRANSACTION`

**Location:** `ClientTransferController.java`

#### RTGS Transfer Page
```
GET /transfer/rtgs
```

**Template:** `client/transfer.html`

**Permission:** `ROLE_CLIENT_INITIATE_TRANSACTION`

**Additional Data:** Bank directory loaded for beneficiary bank selection

**Location:** `ClientTransferController.java`

#### Own Account Transfer
```
GET /transfer/own
```

**Template:** `client/transfer.html`

**Purpose:** Transfer between user's own accounts

**Location:** `ClientTransferController.java`

#### ZIPIT Transfer
```
GET /transfer/zipit
```

**Template:** `client/transfer.html`

**Purpose:** ZIPIT instant payments

**Location:** `ClientTransferController.java`

#### Telegraphic Transfer
```
GET /transfer/telegraphic
```

**Template:** `client/transfer.html`

**Purpose:** International wire transfers

**Location:** `ClientTransferController.java`

### Transactions

#### Transactions List
```
GET /transactions
```

**Template:** `client/transactions.html`

**Shows:** All client transactions (non-batch)

**Location:** `ClientTransactionController.java`

#### Transaction Details
```
GET /transactions/{transactionId}
```

**Template:** `client/transaction-details.html`

**Path Parameters:**
- `transactionId` - Transaction ID

**Shows:** Complete transaction details, status, approval history

**Location:** `ClientTransactionController.java`

### Batch Payments

#### Batch Payments Page
```
GET /batch-payments
GET /batches
```

**Template:** `client/batch-payments.html`

**Shows:** Upload form and batch list

**Location:** `ClientBatchPaymentController.java`

#### Batch Details
```
GET /batch-payments/{batchId}
GET /batches/{batchId}
```

**Template:** `client/batch-payment-details.html`

**Path Parameters:**
- `batchId` - Batch ID

**Shows:** Batch summary, transaction summary, links to reports

**Location:** `ClientBatchPaymentController.java`

### Service Requests

#### Service Requests List
```
GET /service-requests
```

**Template:** `client/service-requests.html`

**Shows:** List of all service requests with initiation form

**Permission:** Authenticated. `ClientServiceRequestController` carries **no `@Secured`**, and
`/service-requests/**` is **not** in the `hasRole("CLIENT")` matcher list — it falls through to
`anyRequest().authenticated()`. The sidebar link is shown only to clients with a cash-request-eligible
account (`hasCashRequestAccounts` — read-only custodial, or full-access USD bank account when
`ClientFeature.USD_CASH_REQUESTS` is on; wallets excluded), which is presentation, not access control.

**Location:** `ClientServiceRequestController.java`

#### Service Request Details
```
GET /service-requests/{requestId}
```

**Template:** `client/service-request-detail.html`

**Path Parameters:**
- `requestId` - Service Request ID

**Shows:** Request details, approval status, approve/reject/cancel actions

**Permission:** Authenticated (as above). The approve/reject **actions** require
`ROLE_CLIENT_APPROVE_TRANSACTION`, enforced by `AuthorizationService` when the API is called — not by a guard
on this page.

**Location:** `ClientServiceRequestController.java`

### Accounts

| Method | Path | Purpose |
|---|---|---|
| `GET` | `/accounts` | Linked accounts list |
| `GET` | `/accounts/{accountId}/details` | Account detail |
| `GET` | `/accounts/{accountId}/statement` | Statement view |

**Location:** `ClientAccountController.java`

### User Profile

```
GET /user/profile
```

**Purpose:** The signed-in user's own details, permission matrix and password change

**Location:** `UserController.java` — mapped at `/user/` (**not** `/profile`, and **not** `/settings`; neither
route exists)

⚠️ **Do not confuse this with `/profiles`** (plural) — that is the **multi-profile** "My Profiles" page
(`ClientProfileController`), listing the companies a user can switch into. Different feature, different page.

### Other client routes

| Path | Controller | Notes |
|---|---|---|
| `GET /standing-orders`, `/standing-orders/new`, `/standing-orders/{orderId}` | `ClientStandingOrderController` | Recurring payments |
| `GET /beneficiaries`, `/beneficiaries/{beneficiaryId}` | `ClientBeneficiaryController` | |
| `GET /service-request-batches`, `/service-request-batches/{batchId}` | `ClientServiceRequestBatchController` | CSV cash-request batches |
| `GET /profiles` | `ClientProfileController` | My Profiles (multi-profile). Redirects a single-profile user home. |
| `GET /payment/airtime`, `/payment/zimra/domestic`, `/payment/zimra/customs` | `ClientPaymentController` | Class-level `@Secured("ROLE_CLIENT_INITIATE_TRANSACTION")` |
| `GET /payment/zimra/registration` | `ClientZimraController` | ZIMRA Tax Accounts (the corporate's own registration). Deliberately NOT `@Secured`: feature off, an individual, or a non-initiator is redirected home with a toast (the same three conditions that hide the nav entry, `canManageZimraRegistration`) |
| `GET /exchange-rates` | `ExchangeRatesController` | Shared by client and back office; authenticated, no permission |
| `GET /support` | `HomeController` | |

### Back-office pages

Every one is gated by a granular authority in `SecurityConfig` (plus the `ROLE_ADMIN` bypass).

| Path | Controller | Permission |
|---|---|---|
| `GET /back-office/clients/corporates` · `/individuals` | `BackOfficeClientController` | `CORPORATES_VIEW` |
| `GET /back-office/clients/corporates/{id}` and `/{id}/accounts` | | `CORPORATE_ACCOUNTS_VIEW` (the bare landing renders the accounts tab) |
| `GET /{id}/users`, `/{id}/users/{userId}` | | `CORPORATE_USERS_VIEW` |
| `GET /{id}/beneficiaries`, `/{id}/beneficiaries/{beneficiaryId}` | | `CORPORATE_BENEFICIARIES_VIEW` |
| `GET /{id}/standing-orders`, `/{id}/standing-orders/{orderId}` | | `CORPORATE_STANDING_ORDERS_VIEW` |
| `GET /{id}/approval-tiers` | | `APPROVAL_TIERS_VIEW` |
| `GET /{id}/details` | | `CORPORATE_DETAILS_VIEW` |
| `GET /back-office/transactions`, `/{transactionId}` | `BackOfficeTransactionController` | History (transfers + the bank's own tax payments, each viewer's own kind): `TRANSFER_VIEW` or `ZIMRA_TAX_PAY_INITIATE` / `_APPROVE` · `/{transactionId}`: the ONE detail page for every kind of back-office transaction (`BackOfficeTransactionKind`). The URL rule admits a holder of any kind's view permission; the controller then requires the session participant's row, the viewer's department and `kind.mayView()`, and answers every miss like a missing row (redirect to the history). `apiBase` / `canDecide` / `canCancel` are set from the row's kind |
| `GET /back-office/transactions/rtgs`, `/{transactionId}` | `BackOfficeRtgsTransactionController` | `RTGS_VIEW` |
| `GET /back-office/transactions/wallet-outcomes` | `BackOfficeWalletOutcomeController` | `WALLET_OUTCOME_PROCESS` |
| `GET /back-office/transactions/telegraphic-transfer`, `/{transactionId}` | `BackOfficeTelegraphicTransferController` | `TELEGRAPHIC_TRANSFER_VIEW` |
| `GET /back-office/batch-payments`, `/{batchId}` | `BackOfficeBatchPaymentController` | `BATCH_VIEW` |
| `GET /back-office/transfer/rtgs` | `BackOfficeTransferController` | `TRANSFER_INITIATE` |
| `GET /back-office/zimra/tin-verification`, `/customs` | `BackOfficeZimraController` | `ZIMRA_VIEW` |
| `GET /back-office/zimra/registration` | `BackOfficeBankTaxController` | ZIMRA Tax Accounts (Payments menu; the bank's own registration) — `ZIMRA_TAX_PAY_INITIATE` |
| `GET /back-office/zimra/domestic` | `BackOfficeBankTaxController` | ZIMRA Domestic Tax (Payments menu; the bank's own tax) — `ZIMRA_TAX_PAY_INITIATE` |

### Admin pages

| Path | Controller | Permission |
|---|---|---|
| `GET /admin/users`, `/admin/users/{userId}` | `AdminUserController` | `USERS_VIEW` |
| `GET /admin/roles` | `AdminRoleController` | `ROLES_VIEW` **or** `USERS_MANAGE` |
| `GET /admin/permissions` | `AdminPermissionController` | `ROLES_VIEW` **or** `USERS_MANAGE` |
| `GET /admin/departments` | `AdminDepartmentController` | `DEPARTMENTS_VIEW` |
| `GET /admin/system-settings` | `AdminSystemSettingController` | `SYSTEM_SETTINGS_VIEW` |
| `GET /admin/audit`, `/admin/audit/dashboard` | `AdminAuditController` | `AUDIT_VIEW`. The dashboard exists because **every failure mode of an audit trail is silent** — it shows recording on/off, last record, fallback backlog and partition runway, so that "the trail stopped" looks different from "a quiet day". |





## Response Codes

Defined in `util/ResponseCodes.java`. **Two families coexist and MUST NOT be mixed up.** Their lengths are the
tell: two characters = an approval-workflow outcome; three = a core-banking transaction outcome.

### Two-character action codes

Approval-workflow outcomes on `ActionResponseDto`, `BalanceInquiryResponse` and entity `responseCode` fields.
The front end branches on these via `isSuccessfulResponse` / `isResponseCode` in `helper.js`.

| Constant | Code | Meaning |
|---|---|---|
| `SUCCESS` | `"00"` | Approved / succeeded |
| `PARTIALLY_APPROVED` | `"01"` | EXTENDED auth — one more approver needed |
| `REJECTED` | `"02"` | Rejected |
| `FORBIDDEN` | `"03"` | Caller lacks the permission (e.g. approving without `ROLE_CLIENT_APPROVE_TRANSACTION`, or self-approval) |
| `NOT_FOUND` | **`"04"`** | Resource not found |
| `INVALID_REQUEST` | **`"06"`** | Invalid request or state |
| `SYSTEM_ERROR` | `"96"` | **Approval-workflow** failures only. A failed *transaction* takes `"006"`, below. |

> ⚠️ **`04` is NOT_FOUND and `06` is INVALID_REQUEST.** Earlier revisions of this document had these two
> **swapped**. Check `ResponseCodes.java`, not your memory.

### Three-character transaction codes

The core-banking convention — `TransactionUtil.isSuccessful` checks `"000"`.

| Constant | Code | Meaning |
|---|---|---|
| `TRAN_SUCCESS` | `"000"` | Settled |
| `TRAN_PENDING_AUTHORIZATION` | `"003"` | Stamped on a resource while it awaits authorization |
| `TRAN_PENDING_BACK_OFFICE_PROCESSING` | `"003"` | Same wire value; a distinct name so back-office-processed flows (telegraphic transfers) read as "approved, awaiting back office" at the call site rather than the misleading "pending authorization" |
| `TRAN_INVALID` | `"004"` | Invalid transaction |
| `TRAN_PROCESSING_ERROR` | `"006"` | A transaction that **definitively failed** — ours or an upstream's |

> ⚠️ **A failed transaction is `"006"`, NEVER `"096"`.** `096` is zimswitch's code for *an outcome it does not
> yet know* — the money may have moved, and `resolveZipitStatus` deliberately keeps polling on it. Using one
> string for both "it failed" and "we don't know" is exactly how a stranded payment ends up looking settled.

**Quirk:** the two families make `"00"` and `"000"` both mean success in different contexts. Parse on the
field's family, not on a substring.





## Authentication & Authorization

### Required Headers

**Session Cookie:** All requests require valid session cookie from login

### Permission Requirements

**Client users** — the entire client API is gated by `hasRole("CLIENT")` and nothing else. The finer
permissions exist and are meaningful, but they gate **sidebar links**, the two `@Secured` capture pages, and
**business-logic checks inside the services** — not HTTP rules:

- `ROLE_CLIENT` — base client access; the **only** thing the client API rule checks
- `ROLE_CLIENT_ACCOUNT_BALANCE` / `ROLE_CLIENT_ACCOUNT_STATEMENT` — account views
- `ROLE_CLIENT_INITIATE_TRANSACTION` — the `@Secured` transfer/payment capture pages + sidebar
- `ROLE_CLIENT_APPROVE_TRANSACTION` — checked by `AuthorizationService` (returns `03` if absent)
- `ROLE_CLIENT_VIEW_TRANSACTIONS` — sidebar/report visibility

(There is no `ROLE_CLIENT_VIEW_REPORTS`; the enum value is `ROLE_CLIENT_VIEW_TRANSACTIONS`.)

**Back office / admin** — gated by **granular authority** in `SecurityConfig`, one permission per business
action per domain (`BATCH_VIEW`, `BATCH_APPROVE`, `RTGS_APPROVE`, `CORPORATE_USERS_MANAGE`,
`APPROVAL_TIERS_MANAGE`, `SYSTEM_SETTINGS_MANAGE`, `AUDIT_VIEW`, `AUDIT_EXPORT`, …). Roles are **database
bundles** of those permissions; nine are seeded (Teller, Teller Supervisor, Operations Officer, Operations
Supervisor, International Banking Officer, International Banking Supervisor, System Support, System Support
Supervisor, Auditor).

⚠️ The old `ROLE_BACK_OFFICE_*` names are `PermissionScope.LEGACY` — retained so pre-migration database rows
still resolve, but **checked by zero URL rules and zero sidebar expressions**. Do not gate anything on them.

`ROLE_ADMIN` is the hardcoded break-glass authority allowed by every back-office rule.

Full table: [role-access-matrix.md](role-access-matrix.md).





## Error Handling

### Global Error Responses

All API errors return consistent format:

```json
{
  "timestamp": "2024-01-07T14:30:00",
  "status": 400,
  "error": "Bad Request",
  "message": "Validation failed",
  "path": "/api/client/transaction/initiate"
}
```

### Common Validation Errors

**400 BAD_REQUEST:**
- Missing required fields
- Invalid field values
- Validation constraint violations

**401 UNAUTHORIZED:**
- Not authenticated
- Session expired

**403 FORBIDDEN:**
- Authenticated but lacks required permission

**404 NOT_FOUND:**
- Resource not found
- Invalid ID provided

**500 INTERNAL_SERVER_ERROR:**
- Unexpected system error
- Database errors
- External service failures





## Rate Limiting

**Current Implementation:** None

**Known Issue:** API endpoints have no rate limiting (see CODE_ISSUES.md)

**Risk:** Vulnerable to brute force attacks, especially:
- Login endpoint
- 2FA token verification
- Password reset





## CORS Configuration

**Current Implementation:** Not explicitly configured

**Default Behavior:** Same-origin only

**Note:** If cross-origin access needed, CORS configuration required in SecurityConfig





## API Versioning

**Current Version:** v1 (in base URI `/api/`)

**Strategy:** URI versioning

**Future Versions:** Would use `/api/v2/`, `/api/v3/`, etc.





## Pagination

**Current Implementation:** Server-side pagination using DataTables format

Server-side pagination has been implemented for the main listing endpoints. These endpoints follow the DataTables server-side processing protocol.

### Paginated Endpoints Available

| Endpoint | Purpose | Search Field |
|----------|---------|--------------|
| `GET /api/client/transaction/paginated` | Client transactions | Beneficiary name, reference |
| `GET /api/client/batch/paginated` | Client batch payments | Batch reference |
| `GET /api/client/service-request/paginated` | Client service requests | Reference |
| `GET /api/client/service-request-batch/paginated` | Client cash-request batches | Batch reference |
| `GET /api/client/beneficiary/paginated` | Client beneficiaries | Name, account |
| `GET /api/client/standing-order/paginated` | Client standing orders | Reference |
| `GET /api/back-office/client/{type}/paginated` | Corporate/Individual clients | Client name |
| `GET /api/back-office/transactions/paginated` | Back-office transactions | Reference |
| `GET /api/back-office/batch/paginated` | Back-office batches | Batch reference |
| `GET /api/back-office/client/{clientId}/standing-order/paginated` | Corporate standing orders | Reference |
| `GET /api/back-office/client/{clientId}/beneficiary/paginated` | Corporate beneficiaries | Name |
| `GET /api/admin/user/paginated`, `/role/paginated`, `/department/paginated`, `/audit/paginated` | Admin lists | Varies |

### Request Parameters

All paginated endpoints accept these query parameters:

| Parameter | Type | Required | Description |
|-----------|------|----------|-------------|
| `draw` | int | Yes | DataTables draw counter (for request tracking) |
| `start` | int | Yes | First record offset (0-based) |
| `length` | int | Yes | Number of records per page (max 100) |
| `search` | string | No | Search term for filtering |

### Response Format

```json
{
  "draw": 1,
  "start": 0,
  "recordsTotal": 150,
  "recordsFiltered": 150,
  "data": [ /* array of DTOs */ ]
}
```

- `recordsTotal` - Total records in database (before filtering)
- `recordsFiltered` - Total records after search filter applied

### Legacy `/all` endpoints

Mostly **removed**. `GET /api/client/transaction/all` and `GET /api/client/service-request/all` no longer
exist — use `/paginated`.

Still present and unbounded: `GET /api/client/batch/all`, `GET /api/client/beneficiary/all`,
`GET /api/back-office/client/{clientType}/all`. Prefer `/paginated` for anything user-facing.





## Request/Response Examples

### Complete Transaction Flow

**1. Initiate Transaction:**
```bash
POST /api/client/transaction/initiate
Content-Type: application/json

{
  "sourceAccountId": "acc-123",
  "beneficiaryAccount": "9876543210",
  "beneficiaryName": "Jane Smith",
  "amount": 5000.00,
  "currency": "USD",
  "narration": "Invoice #INV-2024-001",
  "type": "TRANSFER",
  "extendedType": "RTGS"
}

Response:
{
  "responseCode": "003",
  "resourceId": "txn-456",
  "actionId": "action-789",
  "responseDescription": "Transaction initiated and pending authorization"
}
```

**2. Initiate Approval (Approver):**
```bash
POST /api/client/transaction/initiate/approval

{
  "requestId": "txn-456"
}

Response:
{
  "responseCode": "00",
  "actionId": "action-789",
  "reference": "ref-abc-123",
  "deliveryChannel": "email",
  "responseDescription": "Token sent to email"
}
```

**3. Approve with Token:**
```bash
POST /api/client/transaction/approve

{
  "resourceId": "txn-456",
  "actionId": "action-789",
  "token": "123456",
  "reference": "ref-abc-123"
}

Response:
{
  "id": "txn-456",
  "status": "COMPLETED",
  "responseCode": "000",
  "reference": "TXN20240107143000",
  "processed": "2024-01-07T14:30:00"
}
```





## Known Issues and Limitations

### Critical Issues

1. **No Rate Limiting**
   - All endpoints vulnerable to brute force
   - Risk: HIGH
   - See: CODE_ISSUES.md

2. **No API Documentation**
   - No Swagger/OpenAPI spec
   - Risk: LOW - developer experience
   - This document serves as interim documentation

3. **Session-Only Authentication**
   - No token-based auth (JWT, OAuth)
   - Limits: Cannot support mobile apps or third-party integrations
   - Risk: LOW - architectural limitation

### Resolved Issues

1. **~~No Pagination~~** ✅ (Resolved January 2026)
   - Server-side pagination now available via `/paginated` endpoints
   - Most legacy `/all` endpoints have since been removed (transactions, service requests); a few remain
   - See [Pagination](#pagination) section for details





### Quirks and Workarounds

1. **Response Code Inconsistency**
   - Mix of "00", "000", "003" for success/pending
   - Requires careful response parsing

2. **Mixed Content Types**
   - Some file downloads use `application/{format}` instead of proper MIME types
   - Example: `application/pdf` vs `application/octet-stream`

3. **No API Key Authentication**
   - Only session-based auth available
   - Workaround: Use session cookies in automated clients

4. **Form-Based Batch Upload**
   - Batch upload uses form-data instead of JSON
   - Reason: File upload requires multipart

5. **Approval Token Endpoint Duplication**
   - Resend token endpoints duplicated across transaction, batch, and MFA controllers
   - All call same underlying service
   - Could be consolidated

6. **No Batch Operations**
   - Cannot approve/reject multiple transactions in single request
   - Each transaction requires separate API call

7. **Transaction Details Not in Transaction DTOs**
   - Some transaction details only available via web UI, not API
   - Example: Approval history not fully exposed in API response





## Related Documentation

- **[Transaction Flow](../flows/transaction-flow.md)** - Transaction processing logic
- **[Batch Payment Flow](../flows/batch-payment-flow.md)** - Batch payment processing
- **[Service Request Flow](../flows/service-request-flow.md)** - Service request processing
- **[Approval Workflow](../flows/approval-workflow.md)** - Approval mechanism details
- **[Authentication Flow](../flows/authentication-flow.md)** - Login and 2FA details
- **[Potential Issues](potential-issues.md)** - Known technical issues
- **[Security Analysis](security-analysis.md)** - Security concerns





## Summary

The REST API provides:
- ✅ Complete transaction lifecycle endpoints
- ✅ Batch payment upload and management
- ✅ Approval workflow integration
- ✅ File download endpoints (PDFs, CSVs)
- ✅ Consistent JSON request/response format
- ✅ 2FA integration for approvals
- ✅ Server-side pagination for listing endpoints

Areas that need improvement:
- ⚠️ No rate limiting (security risk)
- ⚠️ No API documentation (Swagger/OpenAPI)
- ⚠️ Response code inconsistency
- ⚠️ Session-only auth (limits mobile/third-party integration)

The API successfully serves the web UI and handles daily operations. Rate limiting and proper API documentation would enhance security and developer experience.

## For a separate frontend: the admin portal

The admin portal's server uses this application exactly as the back office's own pages do, through two additions.

**Where the sign-in stands** — `GET /api/auth/session` (open to anyone; it says nothing about a person before the code step is passed):

| Field | When |
|---|---|
| `csrf` (`headerName`, `parameterName`, `token`) | Always. Send it on every POST, PUT and DELETE. It changes at sign-in, so read it again after the password step |
| `signedIn` | Always |
| `codeRequired`, `code` (`actionId`, `reference`, `channel`) | After a right password, until the code is entered |
| `termsAccepted`, `user` (`id`, `username`, `fullName`, `email`, `participantId`, `participantName`, `departmentId`, `departmentName`, `permissions`) | Once signed in |

Signing in, step by step: `GET /api/auth/session` → form `POST /auth/login` (`username`, `password`, `_csrf`; a redirect to `/auth/multi-factor-auth` means the password was right, `/auth/login?error` that it was not) → `GET /api/auth/session` for the code step and the new token → `POST /api/multi-factor-auth` `{actionId, reference, token}` → `GET /api/auth/session` (`signedIn: true`) → `POST /api/user/acceptTerms` if `termsAccepted` is false. Sign out with `POST /auth/logout`.

**Any staff or customer page as JSON** — `GET` the page's own address with `Accept: application/json` and the reply is the data the page's controller prepared, instead of the page. The same security rule and the same controller decide it. A database entity is never included; it is named in `_omitted`, and read through its own API. The page-wide flags some pages carry (`clientFeatures`, `hasCashRequestAccounts`, `sessionTimeoutMillis` and the like) can be ignored by a staff frontend; a customer frontend uses them to decide which menus to show, as the customer pages do.
