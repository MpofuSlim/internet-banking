package zw.co.innbucks.online.banking.repository;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.test.context.ActiveProfiles;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;
import zw.co.innbucks.online.banking.domain.model.Permission;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@ActiveProfiles("test")
class PermissionsRepositoryTest {

	@Autowired
	private TestEntityManager em;

	@Autowired
	private PermissionsRepository repository;

	private Permission persist(SystemPermission name, boolean softDeleted) {
		Permission p = Permission.builder().name(name).description(name.name()).build();
		if (softDeleted) {
			p.setDeleted(LocalDateTime.now());
		}
		return em.persistFlushFind(p);
	}

	@Test
	@DisplayName("findAllByNameLike excludes soft-deleted permissions (native query honours deleted is null)")
	void findAllByNameLikeExcludesSoftDeleted() {
		persist(SystemPermission.USERS_VIEW, false);
		persist(SystemPermission.USERS_MANAGE, true); // soft-deleted, same USERS prefix
		em.clear();

		List<Permission> matches = repository.findAllByNameLike("USERS");

		assertThat(matches)
				.extracting(Permission::getName)
				.containsExactly(SystemPermission.USERS_VIEW);
	}
}
