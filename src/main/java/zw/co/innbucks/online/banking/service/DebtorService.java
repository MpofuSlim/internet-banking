package zw.co.innbucks.online.banking.service;

import zw.co.innbucks.core.jpa.JpaCrudService;
import zw.co.innbucks.online.banking.domain.model.Debtor;
import zw.co.innbucks.online.banking.domain.model.Participant;

import java.util.List;

public interface DebtorService extends JpaCrudService<Debtor> {

	Debtor createFromCorporate(String participantId, String notes);

	List<Debtor> getActiveDebtors();

	List<Debtor> getActiveDebtorsForClient(String currentClientId);

	List<Debtor> getAllDebtors();

	Debtor updateDebtor(String debtorId, String notes);

	Debtor activate(String debtorId);

	Debtor deactivate(String debtorId);

	List<Participant> getAvailableCorporates();
}
