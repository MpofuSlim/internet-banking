package zw.co.innbucks.online.banking.domain.model;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Where;
import zw.co.innbucks.core.jpa.AbstractEntity;
import zw.co.innbucks.online.banking.domain.enums.SystemPermission;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "permissions",
		indexes = {
				@Index(name = "permission_name_index", columnList = "name")
		})
@Where(clause = "deleted is null")
public class Permission extends AbstractEntity {

	@Enumerated(EnumType.STRING)
	private SystemPermission name;
	private String           description;
}
