package zw.co.innbucks.online.banking.repository;

import org.springframework.stereotype.Repository;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.model.SafTransaction;

import java.util.List;

@Repository
public interface SafTransactionRepository extends JpaCrudRepository<SafTransaction> {

	List<SafTransaction> getAllByStatus(TranStatus status);

}
