package zw.co.innbucks.online.banking.repository;

import org.springframework.stereotype.Repository;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.enums.ReviewVisibility;
import zw.co.innbucks.online.banking.domain.model.BackOfficeReviewEvent;

import java.util.List;

@Repository
public interface BackOfficeReviewEventRepository extends JpaCrudRepository<BackOfficeReviewEvent> {

	List<BackOfficeReviewEvent> findAllByReviewIdOrderByCreatedAsc(String reviewId);

	List<BackOfficeReviewEvent> findAllByReviewIdAndVisibilityOrderByCreatedAsc(String reviewId, ReviewVisibility visibility);
}
