# Online Banking Documentation

**Last Updated:** January 2026
**Version:** 1.0.5-SNAPSHOT

This directory contains comprehensive documentation for the InnBucks Online Banking service.

## Table of Contents

- [Documentation Structure](#documentation-structure)
- [Quick Links](#quick-links)
- [Project Overview](#project-overview)
- [Technology Stack](#technology-stack)
- [Documentation Standards](#documentation-standards)
- [Navigation](#navigation)
- [Getting Started](#getting-started)
- [Contributing to Documentation](#contributing-to-documentation)
- [Architecture Overview](#architecture-overview)
- [Security Considerations](#security-considerations)




## Documentation Structure

### Guides
Technical guides covering system architecture, configuration, and implementation details:

- **[Architecture](guides/architecture.md)** - System architecture, design patterns, and deployment topology
- **[Configuration](guides/configuration.md)** - Configuration management, deployment, and environment setup
- **[Caching](guides/caching.md)** - Hazelcast distributed caching strategy and implementation
- **[Integrations](guides/integrations.md)** - External services and backend microservices integration
- **[Security](guides/security.md)** - Security implementation, authentication, authorization, and best practices
- **[Security Analysis](guides/security-analysis.md)** - Security vulnerabilities and OWASP Top 10 assessment
- **[Data Model](guides/data-model.md)** - Database schema, entities, relationships, and data patterns
- **[API Endpoints](guides/api-endpoints.md)** - REST API and web UI route documentation
- **[Scheduled Jobs](guides/scheduled-jobs.md)** - Background job processing, schedules, and task details
- **[Potential Issues](guides/potential-issues.md)** - Known issues, technical debt, and troubleshooting

### Flows
Process flow documentation showing how different features work end-to-end:

- **[Authentication Flow](flows/authentication-flow.md)** - Login, 2FA, session management, password reset, and RBAC
- **[Transaction Flow](flows/transaction-flow.md)** - Individual transaction processing from initiation to completion
- **[Batch Payment Flow](flows/batch-payment-flow.md)** - CSV upload, bulk debit, and batch transaction processing
- **[Service Request Flow](flows/service-request-flow.md)** - Service requests for custodial accounts (e.g., cash instructions)
- **[Approval Workflow](flows/approval-workflow.md)** - Multi-level approval system with SIMPLE, BASIC, and EXTENDED authorization

## Quick Links

- [Main README](../README.md) - Project overview and quick start
- [Health Check](http://localhost:8080/actuator/health) - Application health status (when running locally)

## Project Overview

**InnBucks Online Banking** is a Spring Boot 3.2.4-based web application that provides online banking services for InnBucks customers. It enables clients to perform various banking operations including internal transfers, bank-to-wallet transactions, RTGS payments, and batch payment processing through a secure, multi-factor authenticated platform.

**Key Features:**
- Multi-factor authentication (2FA) with email/SMS delivery
- Role-based access control (RBAC) with multiple user roles
- Three-tier approval workflow (SIMPLE, BASIC, EXTENDED)
- Individual and batch payment processing
- RTGS and internal transfer support
- CSV-based bulk payment uploads
- Store-and-Forward (SAF) reversal mechanism
- Automated scheduled jobs for transaction processing
- PDF/CSV report generation

## Technology Stack

### Core
- **Spring Boot 3.2.4** - Application framework
- **Java 17** - Programming language
- **PostgreSQL** - Database
- **Hazelcast** - Distributed caching
- **Thymeleaf** - Server-side templating

### Security
- **Spring Security 6** - Authentication and authorization
- **BCrypt** - Password hashing
- **Session-based authentication** with concurrent session limits

### Integration
- **OpenFeign** - External service clients (BankersRealm, Veengu)
- **Spring Cloud Config** - Centralized configuration

## Documentation Standards

All documentation in this directory follows these standards:

### Markdown Files
- Use kebab-case for filenames (e.g., `authentication-flow.md`)
- Include H1 title matching the file purpose
- Add "Last Updated" date in header
- Include table of contents for files >200 lines
- Link to related documentation in a "Related Documentation" section
- Use code blocks with language tags for syntax highlighting
- Use 5 blank lines between major sections for readability

### Code References
- Include file locations with line numbers where applicable
- Format: `**Location:** src/main/java/package/ClassName.java:123-456`
- Reference specific methods and classes for easy navigation

### Known Issues & Quirks
- Document quirks inline with `**Quirk:**` prefix
- Link to detailed issues in `potential-issues.md`
- Include workarounds and context for future developers

## Navigation

```
docs/
├── README.md                          # This file
├── flows/
│   ├── authentication-flow.md         # Auth and 2FA
│   ├── transaction-flow.md            # Transaction processing
│   ├── batch-payment-flow.md          # Batch payments
│   ├── service-request-flow.md        # Service requests (cash instructions)
│   └── approval-workflow.md           # Multi-level approvals
└── guides/
    ├── architecture.md                # System architecture and design patterns
    ├── configuration.md               # Configuration and deployment
    ├── caching.md                     # Distributed caching strategy
    ├── integrations.md                # External services integration
    ├── security.md                    # Security implementation
    ├── security-analysis.md           # Security vulnerabilities and OWASP analysis
    ├── data-model.md                  # Database schema and entities
    ├── api-endpoints.md               # REST API reference
    ├── scheduled-jobs.md              # Background jobs
    └── potential-issues.md            # Known issues and tech debt
```

## Getting Started

For new developers or LLMs working with this codebase:

1. **Start** with [Authentication Flow](flows/authentication-flow.md) to understand security
2. **Review** [Data Model](guides/data-model.md) to understand the database structure
3. **Explore** [Transaction Flow](flows/transaction-flow.md) for core business logic
4. **Understand** [Approval Workflow](flows/approval-workflow.md) for the approval system
5. **Reference** [API Endpoints](guides/api-endpoints.md) for available operations
6. **Check** [Potential Issues](guides/potential-issues.md) for known quirks and workarounds

## Contributing to Documentation

When updating documentation:

1. Update the "Last Updated" date in the file header
2. Ensure all code examples are tested and accurate
3. Update cross-references if file structure changes
4. Follow the existing formatting and style conventions
5. Add new documents to the appropriate section in this README
6. Use 5 blank lines between major sections for readability
7. Include file location references with line numbers
8. Document quirks and workarounds inline

**For comprehensive documentation guidelines and how to apply this structure to new projects, see documentation-guide.md in the core service.**

## Architecture Overview

```
┌─────────────────┐
│   Web Browser   │
│   (Thymeleaf)   │
└────────┬────────┘
         │
         ↓
┌────────────────────────────────────┐
│     Spring Boot Application        │
│  ┌──────────────────────────────┐  │
│  │  Security Layer              │  │
│  │  - Spring Security 6         │  │
│  │  - Session Management        │  │
│  │  - 2FA Integration           │  │
│  └──────────────────────────────┘  │
│  ┌──────────────────────────────┐  │
│  │  Business Logic Layer        │  │
│  │  - Transaction Service       │  │
│  │  - Batch Service             │  │
│  │  - Authorization Service     │  │
│  │  - Security Service          │  │
│  └──────────────────────────────┘  │
│  ┌──────────────────────────────┐  │
│  │  Data Access Layer           │  │
│  │  - JPA/Hibernate             │  │
│  │  - Repository Pattern        │  │
│  └──────────────────────────────┘  │
└────────┬───────────────────────────┘
         │
         ↓
┌────────────────────────────────────┐
│        PostgreSQL Database         │
│  - Users, Credentials, Tokens      │
│  - Transactions, Batches           │
│  - QueuedActions, Approvals        │
└────────────────────────────────────┘

    ┌─────────────────────┐
    │  External Services  │
    ├─────────────────────┤
    │  BankersRealm       │ ← Bank transactions
    │  Veengu             │ ← Wallet transactions
    │  Auth Profile       │ ← User management
    └─────────────────────┘
```

## Security Considerations

**Critical Security Issues Identified:**
- Clear text 2FA token logging
- Hardcoded API secrets in configuration
- Username enumeration vulnerability
- Missing rate limiting on endpoints

**Strengths:**
- BCrypt password hashing (12 rounds)
- Self-service password change from profile page
- Session fixation protection
- CSRF protection
- Concurrent session limits
- Account lockout after failed attempts

See **[Security](guides/security.md)** for security implementation details and **[Security Analysis](guides/security-analysis.md)** for OWASP Top 10 assessment and remediation steps.
