# Online Banking - Project Overview

**Version:** 1.0.5-SNAPSHOT
**Ecosystem:** InnBucks Middleware
**Project:** Online Banking
**Last Updated:** January 2026

## Table of Contents

- [What is This Project?](#what-is-this-project)
- [Technology Stack](#technology-stack)
- [Project Structure](#project-structure)
- [Core Features](#core-features)
- [Authorization Types](#authorization-types)
- [External Service Integrations](#external-service-integrations)
- [Caching Strategy](#caching-strategy)
- [Security Features](#security-features)
- [Scheduled Jobs](#scheduled-jobs)
- [Database Schema](#database-schema)
- [API Endpoints](#api-endpoints)
- [Deployment & Monitoring](#deployment--monitoring)
- [Configuration Management](#configuration-management)
- [Transaction Limits](#transaction-limits)
- [Important Notes for Developers](#important-notes-for-developers)
- [Related Documentation](#related-documentation)
- [Quick Start (for Developers)](#quick-start-for-developers)
- [Support & Troubleshooting](#support--troubleshooting)





## What is This Project?

InnBucks Online Banking is a secure, web-based banking platform that enables corporate and individual clients to perform banking operations remotely. It provides a comprehensive suite of features including internal transfers, RTGS payments, bank-to-wallet transactions, and batch payment processing through a multi-factor authenticated, role-based access control system.

The application serves as a self-service banking portal where authorized users can initiate transactions, manage approvals, and monitor their banking activities - all while maintaining strict security controls and compliance with banking regulations.





## Technology Stack

### Core Framework
- **Language:** Java 17
- **Framework:** Spring Boot 3.2.4
- **Cloud:** Spring Cloud 2023.0.1
- **Build Tool:** Maven


### Key Dependencies

**Security & Authentication:**
- Spring Security 6 (session-based authentication)
- BCrypt password hashing (10 rounds)
- Email/SMS 2FA integration
- Concurrent session control

**Data & Caching:**
- PostgreSQL (database)
- JPA/Hibernate (ORM)
- Hazelcast (distributed caching)

**UI & Templates:**
- Thymeleaf (server-side rendering)
- Thymeleaf Spring Security 6 integration
- Thymeleaf Layout Dialect

**Messaging & Communication:**
- Spring Mail (email delivery)
- Spring Cloud OpenFeign (external service clients)

**Utilities:**
- iText PDF 5.5.13.3 (PDF report generation)
- Apache Commons CSV 1.10.0 (CSV processing)
- UAP-Java 1.6.1 (user agent parsing)





## Project Structure

```
online-banking/
├── src/main/java/zw/co/innbucks/online/banking/
│   ├── OnlineBankingApplication.java      # Main entry point
│   ├── config/                            # Configuration classes
│   │   ├── SecurityConfig.java            # Security & session setup
│   │   ├── HazelcastConfig.java           # Distributed cache setup
│   │   ├── MailConfig.java                # Email configuration
│   │   └── FeignConfig.java               # External service clients
│   ├── controller/                        # Web controllers (20+ controllers)
│   │   ├── AuthController.java            # Login, 2FA, password reset
│   │   ├── DashboardController.java       # User dashboard
│   │   ├── TransactionController.java     # Transaction initiation
│   │   ├── BatchController.java           # Batch payment uploads
│   │   ├── ApprovalController.java        # Transaction approvals
│   │   ├── ReportController.java          # PDF/CSV report generation
│   │   └── ... (15+ more controllers)
│   ├── service/                           # Business logic layer (30+ services)
│   │   ├── SecurityService.java           # 2FA and authentication
│   │   ├── TransactionService.java        # Transaction processing
│   │   ├── BatchService.java              # Batch payment processing
│   │   ├── AuthorizationService.java      # Approval workflow
│   │   └── ... (25+ more services)
│   ├── domain/                            # JPA entities and DTOs (50+ classes)
│   │   ├── User.java                      # User entity
│   │   ├── QueuedAction.java              # Approval entity
│   │   ├── BatchedTransaction.java        # Batch transaction entity
│   │   └── ... (40+ more domain classes)
│   ├── repository/                        # JPA repositories (25+ repositories)
│   ├── security/                          # Security utilities
│   └── utils/                             # Utility classes
├── src/main/resources/
│   ├── application.properties             # Spring configuration
│   ├── hazelcast.xml                      # Cache configuration
│   ├── templates/                         # Thymeleaf HTML templates
│   │   ├── login.html                     # Login page
│   │   ├── dashboard.html                 # User dashboard
│   │   ├── transactions/                  # Transaction views
│   │   ├── batch/                         # Batch payment views
│   │   └── approvals/                     # Approval views
│   └── static/                            # CSS, JS, images
└── docs/                                  # Documentation
    ├── README.md                          # Documentation index
    ├── flows/                             # Process flows (4 files)
    │   ├── authentication-flow.md         # Login, 2FA, session management
    │   ├── transaction-flow.md            # Individual transaction processing
    │   ├── batch-payment-flow.md          # CSV upload and batch processing
    │   └── approval-workflow.md           # Multi-level approval system
    └── guides/                            # Technical guides (10 files)
        ├── architecture.md                # System architecture and design patterns
        ├── configuration.md               # Configuration and deployment
        ├── caching.md                     # Distributed caching strategy
        ├── integrations.md                # External services integration
        ├── security.md                    # Security implementation
        ├── security-analysis.md           # Security vulnerabilities and OWASP analysis
        ├── data-model.md                  # Database schema and entities
        ├── api-endpoints.md               # REST API and web routes
        ├── scheduled-jobs.md              # Background jobs
        └── potential-issues.md            # Known issues and tech debt
```





## Core Features

### 1. Authentication & Authorization
- Multi-factor authentication (2FA) with email/SMS delivery
- Role-based access control (RBAC) with multiple user roles:
  - MAKER - Initiates transactions
  - VERIFIER - First-level approval
  - APPROVER - Final approval
  - ADMIN - System administration
  - VIEW_ONLY - Read-only access
- Session-based authentication with concurrent session limits
- Password reset with email verification
- Account lockout after failed login attempts (5 attempts)
- Device and browser tracking

### 2. Transaction Processing
- **Internal Transfers** - InnBucks wallet-to-wallet transfers
- **RTGS Payments** - Real-Time Gross Settlement to banks
- **Bank to Wallet** - Transfer from bank account to InnBucks wallet
- **Wallet to Bank** - Transfer from InnBucks wallet to bank account
- **Salary Disbursement** - Bulk salary payment processing
- Transaction status tracking (PENDING, APPROVED, REJECTED, REVERSED)
- Store-and-Forward (SAF) reversal mechanism

### 3. Approval Workflow
- Three-tier approval system:
  - **SIMPLE** - No approval required (direct posting)
  - **BASIC** - Single approval (Maker-Checker)
  - **EXTENDED** - Dual approval (Maker-Verifier-Approver)
- QueuedAction-based approval tracking
- 2FA required for approvals
- Approval expiration (24-hour window)
- Bulk approval support

### 4. Batch Payment Processing
- CSV file upload for bulk transactions
- Validation and preview before processing
- Support for multiple transaction types in one batch
- Bulk debit from source account
- Individual transaction tracking within batches
- Batch summary reporting
- Maximum 1000 transactions per batch

### 5. Reporting & Analytics
- PDF statement generation
- CSV export for transactions
- Date range filtering
- Transaction history by status
- Batch payment reports
- Usage metrics tracking
- Audit trail for approvals

### 6. User Management
- Self-service password reset
- Email verification for new users
- Profile management
- Session management (view/revoke active sessions)
- Multi-role assignment per user
- Account activation/deactivation





## Authorization Types

The system supports three distinct authorization types for different operational needs:

### SIMPLE Authorization
- Direct transaction posting without approval
- Used for low-risk, pre-approved operations
- Immediate execution upon submission
- Typically limited to small amounts

### BASIC Authorization
- Single-level approval (Maker-Checker)
- Maker initiates, Approver finalizes
- Suitable for standard transactions
- Most common authorization type

### EXTENDED Authorization
- Dual-level approval (Maker-Verifier-Approver)
- Maker initiates → Verifier reviews → Approver finalizes
- Required for high-value or high-risk transactions
- Maximum security and oversight





## External Service Integrations

The application integrates with several external services:

### InnBucks Services
- **BankersRealm** - Core banking backend for transaction processing
- **Veengu** - Wallet-to-bank and bank-to-wallet operations
- **Auth Profile** - User authentication and profile management

### Communication Services
- **Email Service** - 2FA token and notification delivery
- **SMS Service** - 2FA token delivery via SMS

### Third-Party Services
- **RTGS Gateway** - Real-Time Gross Settlement system
- **SWIFT Gateway** - International payment processing

See **[docs/guides/integrations.md](docs/guides/integrations.md)** for complete integration documentation.





## Caching Strategy

### Hazelcast (Distributed Cache)
Used for data shared across multiple instances:
- **2FA Tokens** - Email/SMS tokens (5 min TTL)
- **Session Data** - User session information
- **User Credentials** - Authentication cache (30 min TTL)
- **Approval States** - QueuedAction tracking
- **Account Balances** - Balance inquiry cache (5 min TTL)

**Configuration:** `src/main/resources/hazelcast.xml`





## Security Features

1. **Session-Based Authentication** - Secure server-side session storage
2. **BCrypt Password Hashing** - 10 rounds for password security
3. **Two-Factor Authentication** - Email/SMS token verification
4. **CSRF Protection** - Cross-Site Request Forgery prevention
5. **Session Fixation Protection** - New session on authentication
6. **Concurrent Session Control** - Maximum 3 sessions per user
7. **Account Lockout** - 5 failed attempts = 30 min lockout
8. **Role-Based Access Control** - Fine-grained permission system
9. **Approval Workflow** - Multi-level transaction authorization
10. **Audit Logging** - Comprehensive activity tracking

**Security Concerns Identified:**
- Clear text 2FA token logging (HIGH RISK)
- Hardcoded API secrets in configuration (CRITICAL)
- Username enumeration vulnerability (MEDIUM RISK)
- Missing rate limiting on login endpoints (HIGH RISK)

See **[docs/guides/security.md](docs/guides/security.md)** for security implementation details and **[docs/guides/security-analysis.md](docs/guides/security-analysis.md)** for OWASP Top 10 assessment and remediation steps.





## Scheduled Jobs

The application runs 14 background jobs for automated processing:

### Transaction Processing Jobs
1. **Process Pending RTGS** - Every 5 minutes (Mon-Fri, 8am-5pm)
2. **Process Pending Transfers** - Every 5 minutes (Mon-Fri, 8am-5pm)
3. **Process Pending Wallet to Bank** - Every 5 minutes (Mon-Fri, 8am-5pm)
4. **Process Pending Bank to Wallet** - Every 5 minutes (Mon-Fri, 8am-5pm)

### SWIFT Message Processing Jobs
5. **Send MT940 Reports** - Daily at 6:00 AM
6. **Send MT950 Reports** - Daily at 6:30 AM
7. **Process MT103 Payments** - Every 30 minutes (Mon-Fri, 8am-5pm)

### Batch Processing Jobs
8. **Process Pending Batches** - Every 10 minutes
9. **Process Batch Transactions** - Every 5 minutes
10. **Finalize Completed Batches** - Every 15 minutes

### Maintenance & Reporting Jobs
11. **Clean Expired Tokens** - Daily at 2:00 AM
12. **Clean Old Sessions** - Daily at 3:00 AM
13. **Generate Daily Reports** - Daily at 11:00 PM
14. **Generate Monthly Transaction Summary** - 1st of each month at 5:00 AM

See **[docs/guides/scheduled-jobs.md](docs/guides/scheduled-jobs.md)** for complete job details.





## Database Schema

The application uses PostgreSQL with 50+ tables organized into these main categories:

### Core Tables
- **users** - User accounts and credentials
- **user_roles** - Role assignments
- **user_sessions** - Active session tracking
- **user_login_history** - Authentication audit trail

### Transaction Tables
- **queued_actions** - Approval workflow tracking
- **batched_transactions** - Batch transaction details
- **batched_transaction_items** - Individual batch items
- **transaction_log** - Transaction audit trail

### Security Tables
- **two_factor_tokens** - 2FA token storage
- **password_reset_tokens** - Password reset tracking
- **failed_login_attempts** - Lockout management

### Configuration Tables
- **authorization_types** - SIMPLE, BASIC, EXTENDED definitions
- **transaction_types** - Available transaction types
- **user_permissions** - Role-permission mappings

See **[docs/guides/data-model.md](docs/guides/data-model.md)** for complete schema documentation.





## API Endpoints

The application exposes both web UI routes and REST API endpoints:

### Authentication Endpoints
- `POST /login` - User login with credentials
- `POST /verify-2fa` - Two-factor authentication verification
- `POST /forgot-password` - Initiate password reset
- `POST /reset-password` - Complete password reset
- `GET /logout` - User logout

### Transaction Endpoints
- `GET /transactions` - View transaction history
- `POST /transactions/rtgs` - Initiate RTGS payment
- `POST /transactions/transfer` - Internal transfer
- `POST /transactions/wallet-to-bank` - Wallet to bank transfer
- `POST /transactions/bank-to-wallet` - Bank to wallet transfer

### Approval Endpoints
- `GET /approvals/pending` - View pending approvals
- `POST /approvals/{id}/approve` - Approve transaction
- `POST /approvals/{id}/reject` - Reject transaction
- `POST /approvals/bulk-approve` - Approve multiple transactions

### Batch Payment Endpoints
- `POST /batch/upload` - Upload CSV file
- `GET /batch/{id}/preview` - Preview batch before processing
- `POST /batch/{id}/submit` - Submit batch for processing
- `GET /batch/{id}/status` - Check batch status

See **[docs/guides/api-endpoints.md](docs/guides/api-endpoints.md)** for complete API reference.





## Deployment & Monitoring

### Spring Boot Actuator
Actuator endpoints for monitoring:
- `/actuator/health` - Application health status
- `/actuator/metrics` - Application metrics
- `/actuator/info` - Build and version information

### Logging
- Framework: Logback
- Configuration: `logback-spring.xml`
- Log Levels: INFO (production), DEBUG (development)
- Log Files: `logs/online-banking.log`

### Environment Profiles
- `dev` - Development environment
- `staging` - Pre-production testing
- `prod` - Production environment

**Active Profile:** Configured via `spring.profiles.active` property





## Configuration Management

The application uses Spring Cloud Config for centralized configuration:

**Local Configuration:**
- `application.properties` - Base configuration
- `application-{profile}.properties` - Environment-specific overrides

**Externalized Configuration:**
- Database connection settings
- External service URLs (BankersRealm, Veengu, Auth Profile)
- Email/SMS gateway credentials
- Hazelcast cluster settings
- Session timeout values
- Transaction limits

**Important:** Never commit sensitive credentials to version control. All secrets should be externalized to config server or environment variables.





## Transaction Limits

Default transaction limits (configurable per client):

| Transaction Type | Minimum | Maximum | Daily Limit |
|-----------------|---------|---------|-------------|
| Internal Transfer | $1 | $10,000 | $50,000 |
| RTGS Payment | $1 | $50,000 | $100,000 |
| Wallet to Bank | $1 | $5,000 | $20,000 |
| Bank to Wallet | $1 | $5,000 | $20,000 |
| Batch Payment | $1 | $1,000,000 | $5,000,000 |

Limits are enforced at the service layer and can be customized per client account.





## Important Notes for Developers

### Test Accounts
Development test accounts exist in the database with pre-configured roles and authorization types. See `src/main/resources/data.sql` for test data initialization.

### 2FA Bypass
In development mode, 2FA tokens are logged to console output for testing. **This must be disabled in production.**

### Batch Upload Format
CSV files must follow this format:
```csv
accountNumber,amount,narration,transactionType
3012345678901,100.00,Salary Payment,INTERNAL_TRANSFER
3019876543210,250.50,Vendor Payment,RTGS
```

See **[docs/flows/batch-payment-flow.md](docs/flows/batch-payment-flow.md)** for complete CSV specifications.

### Approval Expiration
QueuedActions expire after 24 hours. The cleanup job runs daily at 2:00 AM to remove expired approvals.

### Session Management
Users can have maximum 3 concurrent sessions. When the limit is reached, the oldest session is automatically invalidated.





## Related Documentation

For detailed information on specific flows and components, see **[docs/README.md](docs/README.md)**.

**To apply this documentation structure to a new project, see documentation-guide.md in the core service** - a comprehensive guide with all the steps, standards, and best practices used to create this documentation.

**Documentation sections:**

**Flows:**
- [docs/flows/authentication-flow.md](docs/flows/authentication-flow.md) - Login, 2FA, session management, password reset, and RBAC
- [docs/flows/transaction-flow.md](docs/flows/transaction-flow.md) - Individual transaction processing from initiation to completion
- [docs/flows/batch-payment-flow.md](docs/flows/batch-payment-flow.md) - CSV upload, bulk debit, and batch transaction processing
- [docs/flows/approval-workflow.md](docs/flows/approval-workflow.md) - Multi-level approval system with SIMPLE, BASIC, and EXTENDED authorization

**Guides:**
- [docs/guides/architecture.md](docs/guides/architecture.md) - System architecture, design patterns, and deployment topology
- [docs/guides/configuration.md](docs/guides/configuration.md) - Configuration management, deployment, and environment setup
- [docs/guides/caching.md](docs/guides/caching.md) - Hazelcast distributed caching strategy and implementation
- [docs/guides/integrations.md](docs/guides/integrations.md) - External services and backend microservices integration
- [docs/guides/security.md](docs/guides/security.md) - Security implementation, authentication, authorization, and best practices
- [docs/guides/security-analysis.md](docs/guides/security-analysis.md) - Security vulnerabilities and OWASP Top 10 assessment
- [docs/guides/data-model.md](docs/guides/data-model.md) - Database schema, entities, relationships, and data patterns
- [docs/guides/api-endpoints.md](docs/guides/api-endpoints.md) - REST API and web UI route documentation
- [docs/guides/scheduled-jobs.md](docs/guides/scheduled-jobs.md) - Background job processing, schedules, and task details
- [docs/guides/potential-issues.md](docs/guides/potential-issues.md) - Known issues, technical debt, and troubleshooting





## Quick Start (for Developers)

1. **Prerequisites:**
   - Java 17+ installed
   - Maven 3.6+ installed
   - PostgreSQL 12+ running
   - SMTP server configured (for email 2FA)

2. **Database Setup:**
   ```bash
   createdb online_banking
   psql -d online_banking -f src/main/resources/schema.sql
   psql -d online_banking -f src/main/resources/data.sql
   ```

3. **Configuration:**
   - Copy `application.properties.example` to `application.properties`
   - Update database connection settings
   - Configure email/SMS gateway credentials
   - Set external service URLs (BankersRealm, Veengu, Auth Profile)

4. **Build & Run:**
   ```bash
   mvn clean install
   mvn spring-boot:run
   ```

5. **Access Application:**
   - Web UI: `http://localhost:8080`
   - Health Check: `http://localhost:8080/actuator/health`

6. **Test Login:**
   - Use test accounts from `data.sql`
   - 2FA tokens will be logged to console in dev mode





## Support & Troubleshooting

### Common Issues

**Issue: Application fails to start**
- Check database connection settings in `application.properties`
- Ensure PostgreSQL is running and accessible
- Verify database schema is initialized

**Issue: 2FA tokens not received**
- Check email/SMS gateway configuration
- Verify SMTP server is accessible
- Check application logs for email delivery errors
- In dev mode, check console output for logged tokens

**Issue: Transaction stuck in PENDING status**
- Check scheduled job execution (see actuator metrics)
- Verify external service connectivity (BankersRealm, Veengu)
- Check transaction_log table for error messages

**Issue: Session timeout too short/long**
- Adjust `server.servlet.session.timeout` in `application.properties`
- Default: 30 minutes
- Maximum: 8 hours (configurable)

**Issue: Batch upload fails validation**
- Verify CSV format matches specification
- Check for missing required fields
- Ensure account numbers are valid
- Verify amounts are properly formatted (decimal with 2 places)

**Issue: Hazelcast clustering not working**
- Check `hazelcast.xml` network configuration
- Verify firewall allows multicast/TCP-IP discovery
- Check cluster member list in actuator metrics

### Getting Help

For additional support:
1. Check **[docs/guides/potential-issues.md](docs/guides/potential-issues.md)** for known issues
2. Review application logs in `logs/online-banking.log`
3. Check actuator health endpoint for service status
4. Review security analysis for security-related concerns





## License

Proprietary - InnBucks Internal Use Only
