package zw.co.innbucks.online.banking.domain.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.Where;
import zw.co.innbucks.core.jpa.AbstractEntity;

/**
 * International (SWIFT/BIC) bank directory backing the TT beneficiary-bank picker.
 * Independent of the domestic RTGS bank list. TT requests denormalize the chosen bank's
 * name + SWIFT at submission — no FK points here, so the directory can be refreshed or
 * replaced by an external source without touching historical requests.
 */
@Getter
@Setter
@Entity
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "international_banks",
		indexes = {
				@Index(name = "idx_intl_bank_name", columnList = "bank_name"),
				@Index(name = "idx_intl_bank_country", columnList = "country"),
				@Index(name = "idx_intl_bank_deleted", columnList = "deleted")
		})
@Where(clause = "deleted is null")
public class InternationalBank extends AbstractEntity {

	@Column(name = "swift_code", nullable = false, unique = true, length = 11)
	private String swiftCode;

	@Column(name = "bank_name", nullable = false)
	private String bankName;

	@Column(name = "country", nullable = false, length = 100)
	private String country;

	@Column(name = "city", length = 100)
	private String city;

	@Column(name = "branch")
	private String branch;
}
