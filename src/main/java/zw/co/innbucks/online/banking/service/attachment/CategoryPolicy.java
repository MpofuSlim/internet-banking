package zw.co.innbucks.online.banking.service.attachment;

import lombok.Builder;
import lombok.Singular;
import lombok.Value;
import zw.co.innbucks.online.banking.domain.enums.AttachmentCategory;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.OwnerType;

import java.util.Optional;
import java.util.Set;

@Value
@Builder
public class CategoryPolicy {

	OwnerType                ownerType;
	AttachmentCategory       category;
	@Builder.Default
	Optional<ExtendedType>   whenExtendedType = Optional.empty();

	@Builder.Default
	boolean                  required         = false;
	@Builder.Default
	int                      minCount         = 0;
	@Builder.Default
	int                      maxCount         = Integer.MAX_VALUE;

	long                     maxSizeBytes;
	@Builder.Default
	long                     maxTotalSizeBytes = Long.MAX_VALUE;

	@Singular
	Set<String>              allowedMimeTypes;
}
