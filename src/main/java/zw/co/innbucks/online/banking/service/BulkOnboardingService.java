package zw.co.innbucks.online.banking.service;

import org.springframework.web.multipart.MultipartFile;
import zw.co.innbucks.online.banking.domain.dto.bulk.BulkOnboardingReportDto;
import zw.co.innbucks.online.banking.domain.enums.BulkOnboardingType;

/**
 * Onboarding many clients from one file. A file is checked row by row (the bank is asked about every
 * account), and only a file with no bad row can be submitted — as ONE change request, decided with
 * one approval, applied row by row.
 */
public interface BulkOnboardingService {

	/** The empty template: "csv" or "xlsx". */
	byte[] template(BulkOnboardingType type, String format);

	/** Reads and checks a file without saving or sending anything. */
	BulkOnboardingReportDto check(BulkOnboardingType type, MultipartFile file);

	/** Checks the file again and, if every row is fine, submits it for approval (or applies it, with the check off). */
	BulkOnboardingReportDto submit(BulkOnboardingType type, MultipartFile file);
}
