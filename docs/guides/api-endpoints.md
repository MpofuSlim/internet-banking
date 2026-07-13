# API Endpoints

**Last Updated:** January 2026

This document provides a comprehensive reference for all REST API endpoints and web UI routes in the InnBucks Online Banking system.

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

**Location:** `src/main/java/zw/co/innbucks/online/banking/controller/api/AuthApiController.java:31-52`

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

**Location:** `src/main/java/zw/co/innbucks/online/banking/controller/api/UserApiController.java:40-62`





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

**Location:** `MultiFactorAuthApiController.java:30-37`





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

**Location:** `MultiFactorAuthApiController.java:39-44`





#### Resend Token to Alternate Channel

```
POST /api/multi-factor-auth/resendToken/alternateChannel
```

**Purpose:** Resends 2FA token to alternate channel (EMAIL ↔ SMS)

**Request Body:** Same as resendToken

**Response:** Same as resendToken

**Location:** `MultiFactorAuthApiController.java:46-51`





### Transactions

All transaction endpoints are under `/api/client/transaction/`

**Required Permission:** `ROLE_CLIENT_INITIATE_TRANSACTION` (initiate)
**Required Permission:** `ROLE_CLIENT_APPROVE_TRANSACTION` (approve)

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

**Location:** `ClientTransactionApiController.java:51-57`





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

**Location:** `ClientTransactionApiController.java:59-65`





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

**Location:** `ClientTransactionApiController.java:67-73`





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

**Location:** `ClientTransactionApiController.java:82-94`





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

**Location:** `ClientTransactionApiController.java:75-80`





#### Get All Transactions

```
GET /api/client/transaction/all
```

**Purpose:** Retrieves all transactions for the current client

**Query Parameters:** None

**Response:** Array of transaction DTOs

```json
[
  {
    "id": "txn-id-1",
    "amount": 1000.00,
    "currency": "USD",
    "status": "COMPLETED",
    "beneficiaryName": "John Doe",
    "created": "2024-01-07T10:00:00",
    "processed": "2024-01-07T10:05:00"
  }
]
```

**Note:** Returns all non-batch transactions (batchId is null)

**Location:** `ClientTransactionApiController.java:118-123`

**Deprecation Note:** Use `/paginated` endpoint instead for better performance.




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

**Location:** `ClientTransactionApiController.java:125-151`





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

**Location:** `ClientTransactionApiController.java:117-128`





#### Resend Transaction Approval Token

```
POST /api/client/transaction/resendToken
POST /api/client/transaction/resendToken/alternateChannel
```

**Purpose:** Resends approval token (same or alternate channel)

**Request/Response:** Same as multi-factor-auth resend endpoints

**Location:** `ClientTransactionApiController.java:96-108`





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
- `batchType` - `INTERNAL_TRANSFER` or `RTGS_TRANSFER`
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

**Location:** `ClientBatchApiController.java:121-134`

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

**Location:** `ClientBatchApiController.java:57-63`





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

**Location:** `ClientBatchApiController.java:65-71`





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

**Location:** `ClientBatchApiController.java:80-91`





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

**Location:** `ClientBatchApiController.java:73-78`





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

**Location:** `ClientBatchApiController.java:114-119`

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

**Location:** `ClientBatchApiController.java:121-147`





#### Get Batch Transactions

```
GET /api/client/batch/{batchId}/transactions
```

**Purpose:** Retrieves all transactions within a batch

**Path Parameters:**
- `batchId` - Batch ID

**Response:** Array of transaction DTOs

**Location:** `ClientBatchApiController.java:114-119`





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

**Location:** `ClientBatchApiController.java:136-147`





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

**Location:** `ClientBatchApiController.java:149-160`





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

**Location:** `ClientBatchApiController.java:162-173`





#### Resend Batch Approval Token

```
POST /api/client/batch/resendToken
POST /api/client/batch/resendToken/alternateChannel
```

**Purpose:** Resends batch approval token

**Request/Response:** Same as transaction resend endpoints

**Location:** `ClientBatchApiController.java:93-105`




### Standing Orders

Recurring monthly payments (INTERNAL + RTGS). Schedule is approved once at creation per the participant's `AuthType`; each occurrence then auto-processes via `StandingOrderProcessor` cron — unless `requireAuthPerExecution=true`, in which case each monthly run goes through full maker-checker.

**Required Permission:** `ROLE_CLIENT_INITIATE_TRANSACTION` (initiate, pause, resume, cancel) — `ROLE_CLIENT_APPROVE_TRANSACTION` (approve, reject)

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

**Required Permission:** Any back-office role per `SecurityConfig` `/api/back-office/**` matcher (`ADMIN`, `BACK_OFFICE`, `BACK_OFFICE_SYSTEM_SUPPORT`, `BACK_OFFICE_SYSTEM_SUPPORT_SUPERVISOR`)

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
| `POST` | `/api/back-office/utility/standing-orders/run-now?date=YYYY-MM-DD&orderId=...` | Manually trigger the standing-order processor for a specific date and/or single order. **Restricted to `ROLE_ADMIN` or `ROLE_BACK_OFFICE_SYSTEM_SUPPORT_SUPERVISOR`** via `@Secured`. Useful for surgical retry simulations or replaying a missed cron tick. |

**Location:** `BackOfficeUtilityApiController.java`

---

### Service Requests

All service request endpoints are under `/api/client/service-request/`

**Required Permission:** `ROLE_CLIENT_INITIATE_TRANSACTION` (initiate)
**Required Permission:** `ROLE_CLIENT_APPROVE_TRANSACTION` (approve)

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
- For CASH_INSTRUCTION: Source account must be read-only

**Location:** `ClientServiceRequestApiController.java:40-46`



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

**Location:** `ClientServiceRequestApiController.java:48-54`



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

**Location:** `ClientServiceRequestApiController.java:56-62`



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

**Location:** `ClientServiceRequestApiController.java:71-82`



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

**Location:** `ClientServiceRequestApiController.java:64-69`



#### Get All Service Requests

```
GET /api/client/service-request/all
```

**Purpose:** Retrieves all service requests for the current client

**Response:** Array of ServiceRequestDto

**Location:** `ClientServiceRequestApiController.java:98-103`



#### Resend Service Request Approval Token

```
POST /api/client/service-request/resendToken
POST /api/client/service-request/resendToken/alternateChannel
```

**Purpose:** Resends approval token (same or alternate channel)

**Request/Response:** Same as transaction resend endpoints

**Location:** `ClientServiceRequestApiController.java:84-96`



---

### Approval Tiers

Authority-level configuration and approval progress for clients on `AuthType.TIERED`. Back office configures 1-5 authority levels per corporate client (name, member list, required-approvals quorum, per-currency USD/ZWG max amounts — strictly increasing across levels) from the corporate client → Approval Authority Levels tab. Each user holds exactly one level. Actions route to the lowest level whose limit covers the amount + currency and are approvable by anyone at or above that level.

#### Back-office configuration

**Required Permission:** Any back-office role per `SecurityConfig` `/api/back-office/**` matcher (`ADMIN`, `BACK_OFFICE`, `BACK_OFFICE_SYSTEM_SUPPORT`, `BACK_OFFICE_SYSTEM_SUPPORT_SUPERVISOR`)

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
for the target company. Gated by the runtime flag `MULTI_PROFILE_ACCESS_ENABLED` — every endpoint below
**refuses** (not merely hides) when it is off. See [Multi-Profile Access flow](../flows/multi-profile-access-flow.md).

#### Back-office link management

**Required Permission:** `PROFILE_ACCESS_VIEW` (reads) / `PROFILE_ACCESS_MANAGE` (writes) — matched
*before* the generic `/api/back-office/client/*/user/**` rules.

| Method | Path | Purpose |
|---|---|---|
| `GET` | `/api/back-office/client/{clientId}/user/{userId}/profile-access` | Home company (first, `home=true`, no `linkId`) plus every link — **including suspended ones**, so the card can offer to restore them. |
| `GET` | `.../profile-access/linkable-companies` | Companies still grantable: **active** participants of any client type (corporate **or individual**), minus the home company and anything already linked. |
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



## Web UI Routes

All web UI routes serve server-rendered Thymeleaf templates.

### Authentication Routes

#### Login Page
```
GET /login
```

**Template:** `login.html`

**Public Access:** Yes (pre-authentication)

#### Logout
```
POST /logout
```

**Effect:** Terminates user session, redirects to login

### Home/Dashboard

#### Client Dashboard
```
GET /
GET /dashboard
```

**Template:** `client/dashboard.html`

**Permission:** Authenticated client users

### Transfers

#### Internal Transfer Page
```
GET /transfer/internal
```

**Template:** `client/transfer.html`

**Permission:** `ROLE_CLIENT_INITIATE_TRANSACTION`

**Location:** `ClientTransferController.java:32-36`

#### RTGS Transfer Page
```
GET /transfer/rtgs
```

**Template:** `client/transfer.html`

**Permission:** `ROLE_CLIENT_INITIATE_TRANSACTION`

**Additional Data:** Bank directory loaded for beneficiary bank selection

**Location:** `ClientTransferController.java:38-45`

#### Own Account Transfer
```
GET /transfer/own
```

**Template:** `client/transfer.html`

**Purpose:** Transfer between user's own accounts

**Location:** `ClientTransferController.java:47-51`

#### ZIPIT Transfer
```
GET /transfer/zipit
```

**Template:** `client/transfer.html`

**Purpose:** ZIPIT instant payments

**Location:** `ClientTransferController.java:53-57`

#### Telegraphic Transfer
```
GET /transfer/telegraphic
```

**Template:** `client/transfer.html`

**Purpose:** International wire transfers

**Location:** `ClientTransferController.java:59-63`

### Transactions

#### Transactions List
```
GET /transactions
```

**Template:** `client/transactions.html`

**Shows:** All client transactions (non-batch)

**Location:** `ClientTransactionController.java:24-28`

#### Transaction Details
```
GET /transactions/{transactionId}
```

**Template:** `client/transaction-details.html`

**Path Parameters:**
- `transactionId` - Transaction ID

**Shows:** Complete transaction details, status, approval history

**Location:** `ClientTransactionController.java:31-44`

### Batch Payments

#### Batch Payments Page
```
GET /batch-payments
GET /batches
```

**Template:** `client/batch-payments.html`

**Shows:** Upload form and batch list

**Location:** `ClientBatchPaymentController.java:33-41`

#### Batch Details
```
GET /batch-payments/{batchId}
GET /batches/{batchId}
```

**Template:** `client/batch-payment-details.html`

**Path Parameters:**
- `batchId` - Batch ID

**Shows:** Batch summary, transaction summary, links to reports

**Location:** `ClientBatchPaymentController.java:44-63`

### Service Requests

#### Service Requests List
```
GET /service-requests
```

**Template:** `client/service-requests.html`

**Shows:** List of all service requests with initiation form

**Permission:** `ROLE_CLIENT_INITIATE_TRANSACTION`

**Location:** `ClientServiceRequestController.java:27-37`

#### Service Request Details
```
GET /service-requests/{requestId}
```

**Template:** `client/service-request-detail.html`

**Path Parameters:**
- `requestId` - Service Request ID

**Shows:** Request details, approval status, approve/reject/cancel actions

**Permission:** `ROLE_CLIENT_APPROVE_TRANSACTION` (for approval actions)

**Location:** `ClientServiceRequestController.java:39-60`

### Accounts

#### Accounts List
```
GET /accounts
```

**Template:** `client/accounts.html`

**Shows:** All linked accounts with balances

### Settings/Profile

#### User Profile
```
GET /profile
GET /settings
```

**Template:** `client/profile.html`

**Shows:** User details, preferences, 2FA settings





## Response Codes

### Success Codes

| Code | Meaning | Context |
|------|---------|---------|
| `"00"` | Success/Approved | Action approved (transactions, batches) |
| `"000"` | Success | Token operations, completed transactions |

### Partial Success

| Code | Meaning | Context |
|------|---------|---------|
| `"01"` | Partially Approved | EXTENDED auth, need one more approver |
| `"003"` | Pending | Transaction initiated, awaiting approval |

### Rejection/Cancellation

| Code | Meaning | Context |
|------|---------|---------|
| `"02"` | Rejected/Cancelled | Transaction/batch rejected or cancelled |

### Errors

| Code | Meaning | Context |
|------|---------|---------|
| `"03"` | Unauthorized | User lacks permission for action |
| `"04"` | Invalid | Invalid request or state |
| `"06"` | Not Found | Resource not found |
| `"96"` | System Error | Unexpected error occurred |

**Quirk:** Inconsistent use of "00" vs "000" for success throughout codebase





## Authentication & Authorization

### Required Headers

**Session Cookie:** All requests require valid session cookie from login

### Permission Requirements

**Client Users:**
- `ROLE_CLIENT` - Basic client access
- `ROLE_CLIENT_INITIATE_TRANSACTION` - Can initiate transactions/batches
- `ROLE_CLIENT_APPROVE_TRANSACTION` - Can approve transactions/batches
- `ROLE_CLIENT_VIEW_REPORTS` - Can view reports

**Back Office:**
- `ROLE_BACK_OFFICE_TELLER` - Teller operations
- `ROLE_BACK_OFFICE_TELLER_SUPERVISOR` - Supervisor approvals
- `ROLE_BACK_OFFICE_SYSTEM_SUPPORT` - Account management
- `ROLE_ADMIN` - Full system access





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
| `GET /api/back-office/client/{type}/paginated` | Corporate/Individual clients | Client name |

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

### Legacy Endpoints

The `/all` endpoints remain available for backward compatibility but return unbounded results. Use `/paginated` endpoints for better performance with large datasets.

### Implementation Guide

See `docs/SERVER_SIDE_PAGINATION_GUIDE.md` for adding pagination to new tables.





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
   - Legacy `/all` endpoints retained for backward compatibility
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
