package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.dto.UserRoleMatrix;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.model.Permission;
import zw.co.innbucks.online.banking.repository.PermissionsRepository;
import zw.co.innbucks.online.banking.support.MockSecurityContextExtension;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

@ExtendWith({MockitoExtension.class, MockSecurityContextExtension.class})
class PermissionServiceImplTest {

	@Mock
	private PermissionsRepository repository;

	@InjectMocks
	private PermissionServiceImpl service;

	@Nested
	@DisplayName("getPermissionByName()")
	class ByName {

		@Test
		void presentReturnsOptional() {
			Permission p = TestFixtures.permission(SystemPermission.ROLE_CLIENT);
			when(repository.findFirstByName(SystemPermission.ROLE_CLIENT)).thenReturn(p);
			assertThat(service.getPermissionByName(SystemPermission.ROLE_CLIENT)).contains(p);
		}

		@Test
		void absentReturnsEmpty() {
			when(repository.findFirstByName(SystemPermission.ROLE_ADMIN)).thenReturn(null);
			assertThat(service.getPermissionByName(SystemPermission.ROLE_ADMIN)).isEmpty();
		}
	}

	@Nested
	@DisplayName("postIfNotFound()")
	class PostIfNotFound {

		@Test
		void existingIsReturnedUnchanged() {
			Permission existing = TestFixtures.permission(SystemPermission.ROLE_CLIENT);
			when(repository.findFirstByName(SystemPermission.ROLE_CLIENT)).thenReturn(existing);

			Permission requested = Permission.builder().name(SystemPermission.ROLE_CLIENT).build();
			assertThat(service.postIfNotFound(requested)).isSameAs(existing);
		}

		@Test
		void missingIsPersisted() {
			when(repository.findFirstByName(SystemPermission.ROLE_CLIENT)).thenReturn(null);
			Permission requested = Permission.builder().name(SystemPermission.ROLE_CLIENT).build();
			when(repository.saveAndFlush(requested)).thenReturn(requested);

			assertThat(service.postIfNotFound(requested)).isSameAs(requested);
		}
	}

	@Nested
	@DisplayName("resolveClientPermissions()")
	class ResolveClientPermissions {

		/** Stubs the lookup for every ROLE_CLIENT* permission the tests may ask for. */
		private void permissionsExist() {
			lenient().when(repository.findFirstByName(any(SystemPermission.class)))
					.thenAnswer(i -> TestFixtures.permission(i.getArgument(0)));
		}

		private Set<SystemPermission> names(Set<Permission> permissions) {
			return permissions.stream().map(Permission::getName).collect(Collectors.toSet());
		}

		@Test
		void baseRoleClientIsAlwaysIncluded() throws Exception {
			permissionsExist();

			assertThat(names(service.resolveClientPermissions(Set.of())))
					.containsExactly(SystemPermission.ROLE_CLIENT);
		}

		@Test
		void nullSuffixesStillYieldRoleClient() throws Exception {
			permissionsExist();

			assertThat(names(service.resolveClientPermissions(null)))
					.containsExactly(SystemPermission.ROLE_CLIENT);
		}

		@Test
		void validSuffixesMapToRoleClientPermissions() throws Exception {
			permissionsExist();

			assertThat(names(service.resolveClientPermissions(Set.of("ACCOUNT_BALANCE", "ACCOUNT_STATEMENT"))))
					.containsExactlyInAnyOrder(
							SystemPermission.ROLE_CLIENT,
							SystemPermission.ROLE_CLIENT_ACCOUNT_BALANCE,
							SystemPermission.ROLE_CLIENT_ACCOUNT_STATEMENT);
		}

		@Test
		void initiateImpliesViewTransactions() throws Exception {
			permissionsExist();

			assertThat(names(service.resolveClientPermissions(Set.of("INITIATE_TRANSACTION"))))
					.containsExactlyInAnyOrder(
							SystemPermission.ROLE_CLIENT,
							SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION,
							SystemPermission.ROLE_CLIENT_VIEW_TRANSACTIONS);
		}

		@Test
		void approveImpliesViewTransactions() throws Exception {
			permissionsExist();

			assertThat(names(service.resolveClientPermissions(Set.of("APPROVE_TRANSACTION"))))
					.containsExactlyInAnyOrder(
							SystemPermission.ROLE_CLIENT,
							SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION,
							SystemPermission.ROLE_CLIENT_VIEW_TRANSACTIONS);
		}

		/** The gate that stops a back-office permission being smuggled onto a client link. */
		@Test
		void backOfficeSuffixIsRejected() {
			assertThatThrownBy(() -> service.resolveClientPermissions(Set.of("ROLES_MANAGE")))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("ROLES_MANAGE");
		}

		@Test
		void nonsenseSuffixIsRejected() {
			assertThatThrownBy(() -> service.resolveClientPermissions(Set.of("NONSENSE")))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Invalid permission for client user");
		}
	}

	@Nested
	@DisplayName("getUserRoleMatrix()")
	class RoleMatrix {

		@Test
		void clientUserGetsClientEligibleRolesWithAssignmentStatus() {
			Set<Permission> assigned = TestFixtures.permissionSet(
					SystemPermission.ROLE_CLIENT,
					SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION);

			List<Permission> eligible = Arrays.asList(
					TestFixtures.permission(SystemPermission.ROLE_CLIENT),
					TestFixtures.permission(SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION),
					TestFixtures.permission(SystemPermission.ROLE_CLIENT_APPROVE_TRANSACTION),
					TestFixtures.permission(SystemPermission.ROLE_CLIENT_VIEW_TRANSACTIONS));

			when(repository.findAllByNameLike(String.valueOf(SystemPermission.ROLE_CLIENT))).thenReturn(eligible);

			List<UserRoleMatrix> matrix = service.getUserRoleMatrix(assigned);

			assertThat(matrix).extracting(UserRoleMatrix::getPermissionSuffix)
					.containsExactlyInAnyOrder("INITIATE_TRANSACTION", "APPROVE_TRANSACTION", "VIEW_TRANSACTIONS");

			assertThat(matrix).filteredOn(m -> "INITIATE_TRANSACTION".equals(m.getPermissionSuffix()))
					.singleElement().extracting(UserRoleMatrix::isAssigned).isEqualTo(true);

			assertThat(matrix).filteredOn(m -> "APPROVE_TRANSACTION".equals(m.getPermissionSuffix()))
					.singleElement().extracting(UserRoleMatrix::isAssigned).isEqualTo(false);

			// VIEW_TRANSACTIONS is implicitly assigned when user holds INITIATE or APPROVE
			assertThat(matrix).filteredOn(m -> "VIEW_TRANSACTIONS".equals(m.getPermissionSuffix()))
					.singleElement().extracting(UserRoleMatrix::isAssigned).isEqualTo(true);
		}
	}
}
