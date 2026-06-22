package zw.co.innbucks.online.banking.service.impl;

import lombok.SneakyThrows;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.ObjectUtils;
import zw.co.innbucks.core.exception.ValidationException;
import zw.co.innbucks.core.jpa.AbstractJpaCrudService;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.model.Group;
import zw.co.innbucks.online.banking.repository.GroupRepository;
import zw.co.innbucks.online.banking.repository.UserRepository;
import zw.co.innbucks.online.banking.service.GroupService;
import zw.co.innbucks.online.banking.util.ServiceUtils;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

@Slf4j
@Service
@Transactional
public class GroupServiceImpl extends AbstractJpaCrudService<Group> implements GroupService {

	final GroupRepository groupRepository;
	final UserRepository  userRepository;

	public GroupServiceImpl(GroupRepository groupRepository, UserRepository userRepository) {

		this.groupRepository = groupRepository;
		this.userRepository = userRepository;
	}

	@Override
	public JpaCrudRepository<Group> getRepository() {

		return groupRepository;
	}

	@Override
	@Transactional(readOnly = true)
	public List<Group> getParticipantGroups(String participantId) {

		return groupRepository.findAllByParticipantIdAndActiveTrueOrderByNameAsc(participantId);
	}

	@Override
	@Transactional(readOnly = true)
	public List<Group> getAllForParticipant(String participantId) {

		return groupRepository.findAllByParticipantIdOrderByNameAsc(participantId);
	}

	@Override
	@Transactional(readOnly = true)
	public Page<Group> getPaged(String participantId, Pageable pageable) {

		return groupRepository.findAllByParticipantId(participantId, pageable);
	}

	@Override
	@Transactional(readOnly = true)
	public Page<Group> search(String participantId, String search, Pageable pageable) {

		return groupRepository.searchGroups(participantId, ServiceUtils.escapeLikeWildcards(search), pageable);
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<Group> getGroup(String groupId) {

		return groupRepository.findById(groupId);
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<Group> getGroup(String groupId, String participantId) {

		return groupRepository.findByIdAndParticipantId(groupId, participantId);
	}

	@Override
	@SneakyThrows
	public Group create(Group group) {

		normaliseAndValidate(group);

		if (groupRepository.existsByParticipantIdAndNameIgnoreCase(group.getParticipantId(), group.getName())) {
			throw new ValidationException(
					String.format("A department named '%s' already exists", group.getName()));
		}

		return post(group);
	}

	@Override
	@SneakyThrows
	public Group update(Group group) {

		Group existing = get(group.getId())
				.orElseThrow(() -> new ValidationException("Department not found"));

		normaliseAndValidate(group);

		// Only re-check uniqueness when the name actually changes (a no-op save must not trip on
		// the department's own row). Names are unique per participant, case-insensitively.
		if (!existing.getName().equalsIgnoreCase(group.getName())
				&& groupRepository.existsByParticipantIdAndNameIgnoreCase(existing.getParticipantId(), group.getName())) {
			throw new ValidationException(
					String.format("A department named '%s' already exists", group.getName()));
		}

		existing.setName(group.getName());
		existing.setDescription(group.getDescription());
		existing.setActive(group.isActive());
		return put(existing);
	}

	@Override
	@SneakyThrows
	public void delete(String id, String participantId) {

		Group existing = getGroup(id, participantId)
				.orElseThrow(() -> new ValidationException("Department not found"));

		// Count-then-delete has a TOCTOU window: a user could be assigned to this department between
		// the check and the soft-delete, orphaning their group link to a deleted department. The
		// effect is fail-safe (an orphaned department reference loses team scoping, never grants it)
		// and department admin is a rare single-admin action, so this stays a documented precondition
		// rather than a pessimistic lock. Mirror RoleServiceImpl#delete if this ever needs hardening.
		long assigned = countUsersInGroup(id);
		if (assigned > 0) {
			throw new ValidationException(String.format(
					"Cannot delete department '%s' while %d user(s) are assigned to it",
					existing.getName(), assigned));
		}

		super.delete(id);
	}

	@Override
	@Transactional(readOnly = true)
	public long countUsersInGroup(String groupId) {

		return userRepository.countAllByGroupId(groupId);
	}

	@Override
	@Transactional(readOnly = true)
	public Map<String, Long> getUserCountsByGroup() {

		return userRepository.countUsersGroupedByGroup().stream()
				.collect(Collectors.toMap(row -> (String) row[0], row -> (Long) row[1]));
	}

	@SneakyThrows
	private void normaliseAndValidate(Group group) {

		if (ObjectUtils.isEmpty(group.getName()) || ObjectUtils.isEmpty(group.getName().trim())) {
			throw new ValidationException("Department name is required");
		}
		if (ObjectUtils.isEmpty(group.getParticipantId())) {
			throw new ValidationException("Department participant is required");
		}

		group.setName(group.getName().trim());
	}
}
