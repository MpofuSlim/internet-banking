# Changelog

All notable changes to the Online Banking project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).




## [Unreleased]

### Added
- Save and reuse beneficiary details for future transfers
  - Create beneficiaries for internal (InnBucks) and external (RTGS) accounts
  - Beneficiaries go through your company's approval process before they can be used
  - Search your saved beneficiaries by name, account, or bank when making a transfer
    - Your most recently used beneficiaries appear first
    - Use keyboard arrow keys and Enter to quickly select a beneficiary
    - Source account currency automatically filters to matching beneficiaries
  - Pay a beneficiary directly from their details page with the "Pay This Beneficiary" button
  - Or continue entering details manually - saved beneficiaries are optional
  - Save a beneficiary directly from the transfer form with the "Save as beneficiary" option
  - View, cancel, or archive beneficiaries from the new Beneficiaries page
  - Back office can view client beneficiaries for support and audit purposes

- RTGS Straight-Through Processing (STP) controls
  - Back office can review RTGS transactions before they are sent
  - Flag specific customers to require manual approval for all their RTGS transfers
  - Set amount thresholds per currency - transfers above the limit need review
  - View pending reviews at Back Office → RTGS Transactions
  - Approve to send, or reject with a reason
  - Email notifications alert the team when transactions need attention
  - Download filtered transaction reports as a ZIP file with separate CSVs per currency
  - View transaction details with STP status and download payment confirmation
  - Daily RTGS reports now generate faster with correct account holder names
  - Login and error pages now display correctly regardless of theme settings
  - Feature is off by default until thresholds are configured

- System Settings management for administrators (Admin → System Settings)
  - View and manage system-wide configuration settings
  - Search settings by key name
  - Create new settings with optional JSON validation
  - Edit existing settings with formatted JSON display
  - Enable or disable individual settings without deleting them
  - Disabled settings are ignored by the system (e.g., disabled thresholds won't apply)

### Improved
- Bank list on the "Add Beneficiary" form now loads from the server instead of a fixed list
  - New banks added to the system will appear automatically
- Beneficiaries page stays highlighted in the sidebar when viewing beneficiary details
- "Add Beneficiary" form now only shows fields relevant to your selection
  - Account Name appears after selecting RTGS or after validating an internal account
  - The Validate button shows a loading spinner while checking the account
- You can now choose a currency (USD or ZWG) when adding a beneficiary
  - Account validation uses the selected currency
  - Currency is displayed on the beneficiary list, details page, and back office view
  - Changing currency clears any previous account validation
- Success and error messages on the beneficiary form now appear as toast notifications
  - Consistent with the style used across other pages like batch payments
- Cancelling or archiving a beneficiary now shows a confirmation message before the page refreshes
  - You can see the result of your action before the page navigates away
- Action buttons (Approve, Reject, Archive) now use the same soft colour style as the rest of the app
- Dates on the beneficiary list now display in the same format as other pages (e.g. "06 Feb 2026 14:30")
- Status labels in the back office beneficiary table now display without underscores (e.g. "PARTIALLY APPROVED")

### Fixed
- Creating a new beneficiary no longer fails with "Invalid account number" after validating the account
  - The account check now completes correctly on the first attempt
- Repeated account checks during beneficiary creation are now faster
  - The system remembers recent account lookups for 5 minutes to avoid unnecessary delays
- Error messages now display clearly when something goes wrong
  - No more confusing technical pages appearing in pop-ups
  - Helpful messages guide you on what to do next
- Toast notifications now handle missing elements gracefully
  - No more page errors when toast element is not present
- Password requirements now visible before you start typing
  - See what's needed upfront instead of after an error
- Password field label now correctly linked to password input
  - Screen readers properly announce "Password" when focused
- Dark theme color now displays correctly
  - Fixed missing # in hex color value across all pages
- Dark mode now stays on when you navigate between pages
  - Your theme choice is remembered as you use the app
  - Error pages now also respect your dark mode preference

### Changed
- Improved accessibility for screen reader users
  - Password visibility toggles now keyboard accessible
  - Decorative images no longer announced by screen readers
  - Password label correctly linked to input field

### Removed
- Unused "remember me" feature configuration
  - Cleaned up settings that were never active

### Security
- Cancelling a request now fully closes it for approvers too
  - Previously, an approver with the page already open could still approve a cancelled request
  - Cancellation now immediately invalidates the approval action across all request types (transfers, batches, service requests, beneficiaries)
- Fixed potential security issue in notification messages
  - Messages now display safely without executing code
- Fixed potential security issue in user name displays
- Fixed potential security issue in currency displays
- Fixed potential security issue in exchange rate displays




## [1.0.5] - 2026-01-30

### Added
- Faster loading for large lists with search and pagination
  - Transactions list loads faster with search capability
  - Batch payments list loads faster with search capability
  - Corporate clients list (back office) loads faster with search capability
- Weekly usage report showing private banking customer activity
  - Track registration dates, last logins, and recent transactions
  - Automatic email delivery every Monday morning
- Back office can now update corporate user usernames
  - Correct username typos that prevent users from logging in
  - User receives email notification when their username changes
- Back office can now permanently remove corporate users
  - Remove users who have left the company from the user list
  - Transaction history is preserved for record-keeping
  - Staff cannot delete their own account
- Back office can now unlink accounts from corporate clients
  - Remove account links when no longer needed
  - Account history is preserved for record-keeping
- Back office staff can now process batch payments for walk-in customers
  - Validate any bank account before uploading batch file
  - Same features as client batch payments (internal transfers, RTGS)
  - Tellers initiate, Supervisors approve
  - View individual transactions and reject specific entries as needed
  - Download summary, detailed, and failed payment reports
- Users can change their password from the profile page
  - Verify current password before allowing change
  - Password policy enforced (8-30 characters, mixed case, numbers, special characters)
  - Stay logged in after password change with success notification
- Monthly transaction summary report delivered on the 1st of each month
- Back office can now edit corporate user contact details
  - Update first name, last name, email, and mobile number
  - Changes are tracked for audit purposes
  - Username remains protected and cannot be changed
- Back office can now manage corporate user permissions
  - Toggle individual permissions on or off
  - View Transactions is automatically enabled when Initiate or Approve is selected
- Back office can activate, deactivate, and reset passwords from the user detail page
  - Previously only available from the users list
- Back office can now edit corporate client settings from a new "Details" tab
  - Update company name, email, authorization level, and two-factor authentication
  - Activate or deactivate clients directly from the details page
  - All changes are logged with the staff member's name for audit tracking

### Changed
- Improve SWIFT message delivery reliability
- Adjust SWIFT notification scheduling
- Update batch payments UI ordering for consistency
- Streamline corporate users list for easier navigation
  - Click "View" to access all user actions on the detail page
  - Activate, deactivate, reset password, and delete options available in one place
- Simplify back office navigation to match client side structure
  - Separate "Transfers" dropdown for RTGS transfers
  - Standalone "Transactions" and "Batch Payments" menu items
- Report email recipients can now be configured per environment

### Fixed
- Resolve SWIFT message timing issues
- Sessions now stay active while you are using the application
- Form errors now display correctly when submitting incomplete information
  - Error messages appear next to the fields that need attention
  - Forms clear properly when closing and reopening
- Individual entries rejected within a batch now stay rejected when the batch is approved
- Batch payments using bulk debit now process correctly after approval
  - Previously, approved batch entries would remain stuck waiting for processing
- Batches pending verification can now be cancelled
  - Allows users to cancel batch uploads before verification completes
- Batch rejection now properly handles entries still being verified
  - Ensures all pending entries are rejected when a batch is declined

### Security
- Stronger password protection
- Better session security
- Improved login security to prevent account discovery
- Verification codes no longer appear in system logs
- Better protection against unauthorized requests
- More accurate device tracking for security logs




## [1.0.4] - 2025-11-29

### Added
- Automatic reversal of failed transactions
  - Detect failed payments and reverse the original debit
  - Group multiple reversals for efficient processing
  - Retry up to 25 times before stopping
- Tax waiver option for payroll batches
- Success and failure counts for batch payments

### Changed
- Improve transaction processing speed
- Improve error handling in background jobs




## [1.0.3] - 2025-09-23

### Added
- Daily RTGS report with separate USD and ZWG summaries
  - Automatic email delivery at 12:05 PM on weekdays
- Daily reconciliation report with all processed transactions
- Daily payroll transaction summary sent at 6:05 AM

### Changed
- Reports only generate in production environment




## [1.0.2] - 2025-08-07

### Added
- Multi-level approval system based on company settings
  - Simple: Transactions process immediately
  - Basic: One approver required
  - Extended: Two approvers required
  - One-time code required for each approval step
  - Full audit trail of all approvals
- Batch payments via CSV upload
  - Upload up to 1000 transactions at once
  - Support for internal transfers and RTGS payments
  - Choose single debit for all payments or separate debits
  - Preview and validate before processing

### Changed
- More detailed transaction status updates
- Improve email notifications for pending approvals




## [1.0.1] - 2025-07-17

### Added
- Two-factor authentication for sensitive actions
  - Receive 6-digit code via email or SMS
  - Codes expire automatically for security
  - Request new code if needed
  - Account locks after too many wrong attempts
- Multiple transfer options
  - RTGS: Send to other banks in real-time
  - Internal: Move money between InnBucks wallets
  - Own Account: Transfer between your accounts
  - Wallet to Bank: Send from wallet to bank account
  - Bank to Wallet: Send from bank to wallet
- Faster page loads through data caching
  - Exchange rates refresh every 32 minutes
  - Bank list refreshes every 12 hours

### Fixed
- Improve session security
- Better handling of multiple login sessions




## [1.0.0] - 2025-03-11

### Added
- Initial release of online banking platform
- Secure login with account lockout after 3 failed attempts
- User roles: Client, Admin, and Back Office
- Single transaction creation with recipient validation
- Dashboard with account balances and transaction history
- Statement downloads




[Unreleased]: https://github.com/innbucks/online-banking/compare/v1.0.5...HEAD
[1.0.5]: https://github.com/innbucks/online-banking/compare/v1.0.4...v1.0.5
[1.0.4]: https://github.com/innbucks/online-banking/compare/v1.0.3...v1.0.4
[1.0.3]: https://github.com/innbucks/online-banking/compare/v1.0.2...v1.0.3
[1.0.2]: https://github.com/innbucks/online-banking/compare/v1.0.1...v1.0.2
[1.0.1]: https://github.com/innbucks/online-banking/compare/v1.0.0...v1.0.1
[1.0.0]: https://github.com/innbucks/online-banking/releases/tag/v1.0.0
