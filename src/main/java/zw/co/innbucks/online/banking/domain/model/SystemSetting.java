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
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.Where;
import zw.co.innbucks.core.jpa.AbstractEntity;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "system_settings",
		indexes = {
				@Index(name = "system_settings_key_index", columnList = "setting_key"),
				@Index(name = "system_settings_deleted_index", columnList = "deleted")
		})
@Where(clause = "deleted is null")
public class SystemSetting extends AbstractEntity {

	@Column(name = "setting_key", unique = true, nullable = false)
	private String key;

	@Column(name = "setting_value", columnDefinition = "TEXT")
	private String value;

	private String description;

	@Builder.Default
	@Column(nullable = false)
	@ColumnDefault("false")
	private boolean jsonValue = false;

	@Builder.Default
	@Column(nullable = false)
	@ColumnDefault("true")
	private boolean enabled = true;
}
