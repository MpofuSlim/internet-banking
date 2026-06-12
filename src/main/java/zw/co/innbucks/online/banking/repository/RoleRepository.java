package zw.co.innbucks.online.banking.repository;

import org.springframework.stereotype.Repository;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.model.Role;

import java.util.List;

@Repository
public interface RoleRepository extends JpaCrudRepository<Role> {

	// @Where on Role scopes all of these to non-deleted rows
	Role findFirstByName(String name);

	boolean existsByName(String name);

	List<Role> findAllByOrderByNameAsc();

}
