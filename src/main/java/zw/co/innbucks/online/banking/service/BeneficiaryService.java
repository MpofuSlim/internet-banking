package zw.co.innbucks.online.banking.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import zw.co.innbucks.online.banking.domain.dto.ActionApprovalRequest;
import zw.co.innbucks.online.banking.domain.dto.ActionResponseDto;
import zw.co.innbucks.online.banking.domain.enums.BeneficiaryType;
import zw.co.innbucks.online.banking.domain.model.Beneficiary;

import zw.co.innbucks.core.jpa.JpaCrudService;

import java.util.List;
import java.util.Optional;

public interface BeneficiaryService extends JpaCrudService<Beneficiary> {

	ActionResponseDto create(Beneficiary beneficiary);

	ActionResponseDto createFromTransaction(Beneficiary beneficiary);

	List<Beneficiary> getClientBeneficiaries(String clientId);

	List<Beneficiary> getActiveBeneficiaries(String clientId);

	List<Beneficiary> getActiveBeneficiariesByType(String clientId, BeneficiaryType type);

	Optional<Beneficiary> getClientBeneficiary(String clientId, String beneficiaryId);

	Page<Beneficiary> getClientBeneficiariesPaged(String clientId, Pageable pageable);

	Page<Beneficiary> searchClientBeneficiaries(String clientId, String search, Pageable pageable);

	Beneficiary processApproval(ActionApprovalRequest request);

	void archive(String beneficiaryId);

	void cancel(String beneficiaryId);

	void updateUsage(String beneficiaryId);
}
