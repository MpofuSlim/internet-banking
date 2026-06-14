package zw.co.innbucks.online.banking.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeReviewStatus;
import zw.co.innbucks.online.banking.domain.enums.ReviewResourceType;
import zw.co.innbucks.online.banking.domain.model.BackOfficeReview;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.Optional;

@Repository
public interface BackOfficeReviewRepository extends JpaCrudRepository<BackOfficeReview> {

	@EntityGraph(attributePaths = "reviewEvents")
	Optional<BackOfficeReview> findFirstByResourceTypeAndResourceId(ReviewResourceType resourceType, String resourceId);

	/**
	 * BO list query. The service normalizes the filters before calling: statuses is never
	 * empty (defaults to all values), reference/participantName are ''-blank with LIKE
	 * wildcards escaped, and the date bounds always carry values.
	 */
	@Query("SELECT r FROM BackOfficeReview r WHERE r.resourceType = :resourceType " +
			"AND r.status IN :statuses " +
			"AND r.created BETWEEN :from AND :to " +
			"AND (:reference = '' OR LOWER(r.reference) LIKE LOWER(CONCAT('%', :reference, '%'))) " +
			"AND (:participantName = '' OR LOWER(r.participantName) LIKE LOWER(CONCAT('%', :participantName, '%')))")
	Page<BackOfficeReview> findReviews(@Param("resourceType") ReviewResourceType resourceType,
			@Param("statuses") Collection<BackOfficeReviewStatus> statuses,
			@Param("from") LocalDateTime from,
			@Param("to") LocalDateTime to,
			@Param("reference") String reference,
			@Param("participantName") String participantName,
			Pageable pageable);
}
