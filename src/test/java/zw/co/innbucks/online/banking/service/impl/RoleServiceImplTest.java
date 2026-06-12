package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.model.Role;
import zw.co.innbucks.online.banking.repository.RoleRepository;
import zw.co.innbucks.online.banking.repository.UserRepository;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RoleServiceImplTest {

	private static final String ROLE_ID = "role-123";

	@Mock
	private RoleRepository roleRepository;
	@Mock
	private UserRepository userRepository;
	@Mock
	private zw.co.innbucks.online.banking.service.PermissionService permissionService;

	private RoleServiceImpl service;

	@BeforeEach
	void setUp() {

		service = new RoleServiceImpl(roleRepository, userRepository, permissionService);

		lenient().when(roleRepository.saveAndFlush(any(Role.class))).thenAnswer(i -> {
			Role role = i.getArgument(0);
			if (role.getId() == null) {
				role.setId(ROLE_ID);
			}
			return role;
		});
	}

	private Role customRole(SystemPermission... permissions) {

		return Role.builder()
				.name("Payments Clerk")
				.description("Handles payments")
				.permissions(new HashSet<>(TestFixtures.permissionSet(permissions)))
				.build();
	}

	@Nested
	class Create {

		@Test
		void createsCustomRoleWithBackOfficePermissions() {

			when(roleRepository.existsByName("Payments Clerk")).thenReturn(false);

			Role created = service.create(customRole(SystemPermission.BATCH_VIEW, SystemPermission.BATCH_INITIATE));

			assertThat(created.getId()).isEqualTo(ROLE_ID);
			assertThat(created.isSystemRole()).isFalse();
		}

		@Test
		void forcesSystemRoleFalseEvenWhenRequested() {

			when(roleRepository.existsByName(anyString())).thenReturn(false);

			Role role = customRole(SystemPermission.BATCH_VIEW);
			role.setSystemRole(true);

			assertThat(service.create(role).isSystemRole()).isFalse();
		}

		@Test
		void rejectsDuplicateName() {

			when(roleRepository.existsByName("Payments Clerk")).thenReturn(true);

			assertThatThrownBy(() -> service.create(customRole(SystemPermission.BATCH_VIEW)))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("already exists");
			verify(roleRepository, never()).saveAndFlush(any());
		}

		@Test
		void rejectsBlankName() {

			Role role = customRole(SystemPermission.BATCH_VIEW);
			role.setName("   ");

			assertThatThrownBy(() -> service.create(role))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("name is required");
		}

		@Test
		void rejectsEmptyPermissionSet() {

			Role role = customRole();

			assertThatThrownBy(() -> service.create(role))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("at least one permission");
		}

		@Test
		void rejectsNonBackOfficePermissions() {

			assertThatThrownBy(() -> service.create(customRole(SystemPermission.ROLE_CLIENT_ACCOUNT_BALANCE)))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("back office permissions");
		}

		@Test
		void rejectsLegacyAndSystemScopedPermissions() {

			assertThatThrownBy(() -> service.create(customRole(SystemPermission.ROLE_BACK_OFFICE_TELLER)))
					.isInstanceOf(ValidationException.class);
			assertThatThrownBy(() -> service.create(customRole(SystemPermission.ROLE_ADMIN)))
					.isInstanceOf(ValidationException.class);
		}
	}

	@Nested
	class Update {

		private Role persisted(boolean systemRole) {

			Role role = customRole(SystemPermission.BATCH_VIEW);
			role.setId(ROLE_ID);
			role.setSystemRole(systemRole);
			lenient().when(roleRepository.findById(ROLE_ID)).thenReturn(Optional.of(role));
			return role;
		}

		@Test
		void updatesPermissionSetOnSystemRole() {

			Role existing = persisted(true);

			Role incoming = customRole(SystemPermission.BATCH_VIEW, SystemPermission.BATCH_APPROVE);
			incoming.setId(ROLE_ID);
			incoming.setName(existing.getName());

			Role updated = service.update(incoming);

			assertThat(updated.getPermissions()).hasSize(2);
			assertThat(updated.isSystemRole()).isTrue();
		}

		@Test
		void rejectsRenamingSystemRole() {

			persisted(true);

			Role incoming = customRole(SystemPermission.BATCH_VIEW);
			incoming.setId(ROLE_ID);
			incoming.setName("Renamed");

			assertThatThrownBy(() -> service.update(incoming))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("System role names cannot be changed");
		}

		@Test
		void rejectsRenamingToExistingName() {

			persisted(false);
			when(roleRepository.existsByName("Taken")).thenReturn(true);

			Role incoming = customRole(SystemPermission.BATCH_VIEW);
			incoming.setId(ROLE_ID);
			incoming.setName("Taken");

			assertThatThrownBy(() -> service.update(incoming))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("already exists");
		}

		@Test
		void allowsRenamingCustomRole() {

			persisted(false);
			when(roleRepository.existsByName("Renamed")).thenReturn(false);

			Role incoming = customRole(SystemPermission.BATCH_VIEW);
			incoming.setId(ROLE_ID);
			incoming.setName("Renamed");

			assertThat(service.update(incoming).getName()).isEqualTo("Renamed");
		}

		@Test
		void rejectsUnknownRole() {

			when(roleRepository.findById("missing")).thenReturn(Optional.empty());

			Role incoming = customRole(SystemPermission.BATCH_VIEW);
			incoming.setId("missing");

			assertThatThrownBy(() -> service.update(incoming))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Role not found");
		}
	}

	@Nested
	class Delete {

		private Role persisted(boolean systemRole) {

			Role role = customRole(SystemPermission.BATCH_VIEW);
			role.setId(ROLE_ID);
			role.setSystemRole(systemRole);
			lenient().when(roleRepository.findById(ROLE_ID)).thenReturn(Optional.of(role));
			return role;
		}

		@Test
		void rejectsDeletingSystemRole() {

			persisted(true);

			assertThatThrownBy(() -> service.delete(ROLE_ID))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("System roles cannot be deleted");
		}

		@Test
		void rejectsDeletingRoleHeldByUsers() {

			persisted(false);
			when(userRepository.countAllByRoles_Id(ROLE_ID)).thenReturn(2L);

			assertThatThrownBy(() -> service.delete(ROLE_ID))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("2 user(s)");
		}

		@Test
		void softDeletesUnassignedCustomRole() {

			Role role = persisted(false);
			when(userRepository.countAllByRoles_Id(ROLE_ID)).thenReturn(0L);

			service.delete(ROLE_ID);

			assertThat(role.getDeleted()).isNotNull();
			verify(roleRepository).saveAndFlush(role);
		}
	}

	@Nested
	class Seeding {

		@Test
		void postIfNotFoundSkipsExistingRole() {

			Role existing = customRole(SystemPermission.BATCH_VIEW);
			existing.setId(ROLE_ID);
			when(roleRepository.findFirstByName("Payments Clerk")).thenReturn(existing);

			Role result = service.postIfNotFound(customRole(SystemPermission.BATCH_VIEW));

			assertThat(result).isSameAs(existing);
			verify(roleRepository, never()).saveAndFlush(any());
		}

		@Test
		void postIfNotFoundInsertsNewRole() {

			when(roleRepository.findFirstByName("Payments Clerk")).thenReturn(null);

			Role result = service.postIfNotFound(customRole(SystemPermission.BATCH_VIEW));

			assertThat(result.getId()).isEqualTo(ROLE_ID);
		}
	}

	@Nested
	class Queries {

		@Test
		void countUsersWithRoleDelegatesToUserRepository() {

			when(userRepository.countAllByRoles_Id(ROLE_ID)).thenReturn(5L);

			assertThat(service.countUsersWithRole(ROLE_ID)).isEqualTo(5);
		}

		@Test
		void getByNameWrapsNullAsEmpty() {

			when(roleRepository.findFirstByName("Ghost")).thenReturn(null);

			assertThat(service.getByName("Ghost")).isEmpty();
		}
	}
}
