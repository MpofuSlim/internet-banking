package zw.co.innbucks.online.banking.service;

import zw.co.innbucks.core.jpa.JpaCrudService;
import zw.co.innbucks.online.banking.domain.model.Anchor;
import zw.co.innbucks.online.banking.domain.model.Participant;

import java.util.List;

public interface AnchorService extends JpaCrudService<Anchor> {

	Anchor createFromCorporate(String participantId, String notes);

	List<Anchor> getActiveAnchors();

	List<Anchor> getAllAnchors();

	Anchor updateAnchor(String anchorId, String notes, String contactEmail, String contactPhone, String address);

	Anchor activate(String anchorId);

	Anchor deactivate(String anchorId);

	List<Participant> getAvailableCorporates();
}
