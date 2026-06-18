package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.online.banking.domain.model.Group;
import zw.co.innbucks.online.banking.repository.GroupRepository;
import zw.co.innbucks.online.banking.repository.UserRepository;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GroupServiceImplTest {

	private static final String GROUP_ID       = "group-123";
	private static final String PARTICIPANT_ID = "participant-1";

	@Mock private GroupRepository groupRepository;
	@Mock private UserRepository  userRepository;

	private GroupServiceImpl service;

	@BeforeEach
	void setUp() {

		service = new GroupServiceImpl(groupRepository, userRepository);

		lenient().when(groupRepository.saveAndFlush(any(Group.class))).thenAnswer(i -> {
			Group group = i.getArgument(0);
			if (group.getId() == null) {
				group.setId(GROUP_ID);
			}
			return group;
		});
	}

	private Group group(String name) {

		return Group.builder()
				.name(name)
				.participantId(PARTICIPANT_ID)
				.active(true)
				.build();
	}

	@Nested
	class Create {

		@Test
		void createsDepartmentAndTrimsName() {

			when(groupRepository.existsByParticipantIdAndNameIgnoreCase(PARTICIPANT_ID, "Retail")).thenReturn(false);

			Group created = service.create(group("  Retail  "));

			assertThat(created.getId()).isEqualTo(GROUP_ID);
			assertThat(created.getName()).isEqualTo("Retail");
		}

		@Test
		void rejectsDuplicateName() {

			when(groupRepository.existsByParticipantIdAndNameIgnoreCase(PARTICIPANT_ID, "Retail")).thenReturn(true);

			assertThatThrownBy(() -> service.create(group("Retail")))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("already exists");
			verify(groupRepository, never()).saveAndFlush(any());
		}

		@Test
		void rejectsBlankName() {

			assertThatThrownBy(() -> service.create(group("  ")))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("name is required");
		}
	}

	@Nested
	class Update {

		private Group persisted() {

			Group group = group("Retail");
			group.setId(GROUP_ID);
			lenient().when(groupRepository.findById(GROUP_ID)).thenReturn(Optional.of(group));
			return group;
		}

		@Test
		void updatesNameDescriptionAndActive() {

			persisted();
			when(groupRepository.existsByParticipantIdAndNameIgnoreCase(PARTICIPANT_ID, "Retail Banking"))
					.thenReturn(false);

			Group incoming = group("Retail Banking");
			incoming.setId(GROUP_ID);
			incoming.setDescription("Front counter");
			incoming.setActive(false);

			Group updated = service.update(incoming);

			assertThat(updated.getName()).isEqualTo("Retail Banking");
			assertThat(updated.getDescription()).isEqualTo("Front counter");
			assertThat(updated.isActive()).isFalse();
		}

		@Test
		void allowsNoOpSaveWithSameName() {

			// renaming check must not trip on the department's own row
			persisted();

			Group incoming = group("Retail");
			incoming.setId(GROUP_ID);
			incoming.setActive(false);

			assertThat(service.update(incoming).isActive()).isFalse();
			verify(groupRepository, never()).existsByParticipantIdAndNameIgnoreCase(any(), any());
		}

		@Test
		void rejectsRenamingToExistingName() {

			persisted();
			when(groupRepository.existsByParticipantIdAndNameIgnoreCase(PARTICIPANT_ID, "Operations"))
					.thenReturn(true);

			Group incoming = group("Operations");
			incoming.setId(GROUP_ID);

			assertThatThrownBy(() -> service.update(incoming))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("already exists");
		}

		@Test
		void rejectsUnknownDepartment() {

			when(groupRepository.findById("missing")).thenReturn(Optional.empty());

			Group incoming = group("Retail");
			incoming.setId("missing");

			assertThatThrownBy(() -> service.update(incoming))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Department not found");
		}
	}

	@Nested
	class Delete {

		private void persisted() {

			Group group = group("Retail");
			group.setId(GROUP_ID);
			lenient().when(groupRepository.findByIdAndParticipantId(GROUP_ID, PARTICIPANT_ID))
					.thenReturn(Optional.of(group));
			lenient().when(groupRepository.findById(GROUP_ID)).thenReturn(Optional.of(group));
		}

		@Test
		void rejectsDeletingDepartmentWithAssignedUsers() {

			persisted();
			when(userRepository.countAllByGroupId(GROUP_ID)).thenReturn(3L);

			assertThatThrownBy(() -> service.delete(GROUP_ID, PARTICIPANT_ID))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("3 user(s)");
			verify(groupRepository, never()).saveAndFlush(any());
		}

		@Test
		void rejectsUnknownDepartment() {

			when(groupRepository.findByIdAndParticipantId("missing", PARTICIPANT_ID)).thenReturn(Optional.empty());

			assertThatThrownBy(() -> service.delete("missing", PARTICIPANT_ID))
					.isInstanceOf(ValidationException.class)
					.hasMessageContaining("Department not found");
		}

		@Test
		void softDeletesUnassignedDepartment() {

			persisted();
			when(userRepository.countAllByGroupId(GROUP_ID)).thenReturn(0L);

			service.delete(GROUP_ID, PARTICIPANT_ID);

			verify(groupRepository).saveAndFlush(any(Group.class));
		}
	}
}
