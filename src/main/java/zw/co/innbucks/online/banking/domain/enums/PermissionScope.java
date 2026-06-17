package zw.co.innbucks.online.banking.domain.enums;

/**
 * Partitions {@link SystemPermission} values by who they apply to.
 * The role-matrix UI and role validation only ever operate on BACK_OFFICE
 * values; LEGACY values exist solely so historic database rows keep resolving
 * while the startup migration converts users to roles.
 */
public enum PermissionScope {

	/** Hardcoded break-glass authority (ROLE_ADMIN) — never assignable through roles. */
	SYSTEM,

	/** Granular back office permissions — the only scope composable into roles. */
	BACK_OFFICE,

	/** Client-side permissions, assigned directly per user (not via roles). */
	CLIENT,

	/** Retired role-bundle values kept only for migration; remove in the cleanup release. */
	LEGACY
}
