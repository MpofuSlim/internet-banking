package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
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
	@DisplayName("getSystemPermissions()")
	class SystemPerms {

		@Test
		void excludesRootRoleGroups() {
			Permission p = TestFixtures.permission(SystemPermission.ROLE_CLIENT_INITIATE_TRANSACTION);
			when(repository.findAllByNameNotIn(Arrays.asList(SystemPermission.ROLE_CLIENT, SystemPermission.ROLE_BACK_OFFICE)))
					.thenReturn(List.of(p));

			assertThat(service.getSystemPermissions()).containsExactly(p);
		}
	}

	@Nested
	@DisplayName("getNumberOfPermissions()")
	class Count {

		@Test
		void delegatesToRepository() {
			when(repository.countAllByNameNotIn(anyList())).thenReturn(5L);
			assertThat(service.getNumberOfPermissions()).isEqualTo(5L);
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
