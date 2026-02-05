package zw.co.innbucks.online.banking.repository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;
import zw.co.innbucks.core.jpa.JpaCrudRepository;
import zw.co.innbucks.online.banking.domain.model.SystemSetting;

import java.util.Optional;

@Repository
public interface SystemSettingRepository extends JpaCrudRepository<SystemSetting> {

	Optional<SystemSetting> findByKey(String key);

	Page<SystemSetting> findByKeyContainingIgnoreCase(String key, Pageable pageable);
}
