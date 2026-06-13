package zw.co.innbucks.online.banking.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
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

	@Query("SELECT r FROM Role r WHERE " +
			"LOWER(r.name) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\' OR " +
			"LOWER(r.description) LIKE LOWER(CONCAT('%', :search, '%')) ESCAPE '\\'")
	Page<Role> searchRoles(@Param("search") String search, Pageable pageable);

}
