package zw.co.innbucks.online.banking.repository;

import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.enums.TranStatus;
import zw.co.innbucks.online.banking.domain.model.Batch;

import java.util.List;
import java.util.Optional;

public interface BatchRepository extends JpaCrudRepository<Batch> {

	List<Batch> findAllByClientIdOrderByUpdatedDesc(String clientId);

	List<Batch> findAllByStatusIn(List<TranStatus> status);

	Optional<Batch> findFirstByIdAndClientId(String batchId, String clientId);

}
