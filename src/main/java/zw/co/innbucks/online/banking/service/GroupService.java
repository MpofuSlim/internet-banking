package zw.co.innbucks.online.banking.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import zw.co.innbucks.core.jpa.JpaCrudService;
import zw.co.innbucks.online.banking.domain.model.Group;

import java.util.List;
import java.util.Optional;

public interface GroupService extends JpaCrudService<Group> {

	/** Active groups for a participant — what the user/department selectors offer. */
	List<Group> getParticipantGroups(String participantId);

	/** Every group for a participant, active or not — the admin departments list. */
	List<Group> getAllForParticipant(String participantId);

	Page<Group> getPaged(String participantId, Pageable pageable);

	Page<Group> search(String participantId, String search, Pageable pageable);

	Optional<Group> getGroup(String groupId);

	/** Scoped fetch — a participant may only resolve its own groups. */
	Optional<Group> getGroup(String groupId, String participantId);

	Group create(Group group);

	Group update(Group group);

	/** Blocked while any user is still assigned to the group. */
	void delete(String id, String participantId);

	long countUsersInGroup(String groupId);

	/** Live user count per group id, one query — the departments table shows it per row. */
	java.util.Map<String, Long> getUserCountsByGroup();
}
