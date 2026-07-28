package zw.co.innbucks.online.banking.domain.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import zw.co.innbucks.core.jpa.AbstractEntity;

/**
 * A named, persistent, monotonic counter. One row per sequence (unique {@code name}); the value is the
 * LAST number issued, incremented under a pessimistic row lock so two nodes never hand out the same
 * number. Currently backs the telegraphic-transfer reference register (see ReferenceSequenceService).
 *
 * Deliberately NOT a Postgres SEQUENCE: the seed is operator-supplied at runtime (config-server), which
 * a database sequence cannot take, and the low issue rate makes a locked row perfectly adequate.
 */
@Getter
@Setter
@Entity
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "number_sequences")
public class NumberSequence extends AbstractEntity {

	@Column(name = "name", nullable = false, unique = true, length = 100)
	private String name;

	/** The last number issued for this sequence; the next call returns this + 1. */
	@Column(name = "current_value", nullable = false)
	private long currentValue;
}
