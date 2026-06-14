package zw.co.innbucks.online.banking.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import zw.co.innbucks.core.jpa.JpaCrudService;
import zw.co.innbucks.online.banking.domain.dto.AccountBranchDto;
import zw.co.innbucks.online.banking.domain.dto.RtgsStpThresholdDto;
import zw.co.innbucks.online.banking.domain.model.SystemSetting;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

public interface SystemSettingService extends JpaCrudService<SystemSetting> {

	Optional<SystemSetting> findByKey(String key);

	SystemSetting update(String key, String value, boolean enabled);

	Page<SystemSetting> searchByKey(String key, Pageable pageable);

	List<RtgsStpThresholdDto> getRtgsStpThresholds();

	List<AccountBranchDto> getAccountBranches();

	void validateAccountBranch(String branchCode);

	// --- Invoice discounting settings ---
	int getInvoiceDiscountingMinTenorDays();

	BigDecimal getInvoiceDiscountingDefaultDiscountRate();

	BigDecimal getInvoiceDiscountingDefaultFeeRate();

	BigDecimal getInvoiceDiscountingMaxInvoiceAmount();

	Integer getInvoiceDiscountingMaxInvoiceAgeDays();

	String getInvoiceDiscountingRecourseTerms();
}
