package zw.co.innbucks.online.banking.service;

import zw.co.innbucks.online.banking.domain.model.InternationalBank;

import java.io.InputStream;
import java.util.List;

/**
 * International bank directory (SWIFT/BIC) for the TT beneficiary-bank picker.
 * Read-mostly: one-off CSV import seeds it; no CRUD page in Phase 1.
 */
public interface InternationalBankService {

	/**
	 * Type-ahead search across bank name, SWIFT code and country. A blank query returns
	 * the first banks alphabetically so the picker is never empty. limit is clamped to
	 * [1, 50] — the directory has 100k+ rows and is never sent whole to the browser.
	 */
	List<InternationalBank> search(String query, int limit);

	/**
	 * One-off directory import. CSV with header: swiftCode,bankName,country,city,branch.
	 * Rows missing swift/name/country and rows whose SWIFT already exists are skipped —
	 * re-running an import never duplicates or overwrites. Returns the number imported.
	 */
	int importCsv(InputStream csv);
}
