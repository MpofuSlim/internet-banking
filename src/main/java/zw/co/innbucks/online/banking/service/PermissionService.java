package zw.co.innbucks.online.banking.service;

import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.jpa.JpaCrudService;
import zw.co.innbucks.online.banking.domain.dto.UserRoleMatrix;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.model.Permission;

import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface PermissionService extends JpaCrudService<Permission> {

	/** The capabilities a client user can be granted, as the UI posts them (no ROLE_CLIENT_ prefix). */
	Set<String> VALID_CLIENT_PERMISSION_SUFFIXES = Set.of(
			"ACCOUNT_BALANCE",
			"ACCOUNT_STATEMENT",
			"INITIATE_TRANSACTION",
			"APPROVE_TRANSACTION",
			"VIEW_TRANSACTIONS",
			"CONFIRM_INVOICE"
	);

	Optional<Permission> getPermissionByName(SystemPermission permission);

	List<Permission> getUserEligiblePermissions(String rolePrefix);

	List<UserRoleMatrix> getUserRoleMatrix(Set<Permission> permissions);

	/**
	 * Turns the suffixes a screen ticked ({@code INITIATE_TRANSACTION}, …) into the Permission rows that
	 * actually grant them. Applies the two rules a client mandate has always had:
	 * base {@code ROLE_CLIENT} is ALWAYS included (without it the user cannot log in at all), and
	 * {@code VIEW_TRANSACTIONS} is implied by INITIATE or APPROVE (you cannot act on what you cannot see).
	 *
	 * Shared by the corporate user's own permissions and by each of their profile links, so the two can
	 * never drift into granting subtly different things for the same ticked boxes.
	 *
	 * @throws zw.co.innbucks.core.exception.ValidationException if a suffix is not a client capability —
	 *         this is the gate that stops a crafted payload smuggling a back office permission onto a
	 *         client user or a link.
	 */
	Set<Permission> resolveClientPermissions(Set<String> suffixes) throws ValidationException;

}
