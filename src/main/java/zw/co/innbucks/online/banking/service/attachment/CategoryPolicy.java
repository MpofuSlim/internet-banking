package zw.co.innbucks.online.banking.service.attachment;

import lombok.Builder;
import lombok.Singular;
import lombok.Value;
import zw.co.innbucks.online.banking.domain.enums.AttachmentCategory;
import zw.co.innbucks.online.banking.domain.enums.ExtendedType;
import zw.co.innbucks.online.banking.domain.enums.OwnerType;
import zw.co.innbucks.online.banking.domain.enums.UploadedRole;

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

	/**
	 * Who may UPLOAD under this category. Empty means either side, which is the case for every category a
	 * client raises as part of their own request.
	 * <p>
	 * Load-bearing for the bank's own evidence: a SWIFT settlement proof is uploaded by International
	 * Banking and merely READ by the client, so without this a client could post one themselves and it
	 * would render back as a bank document. The category alone cannot express that — it is chosen by the
	 * caller in the request body.
	 */
	@Singular("allowedUploadedRole")
	Set<UploadedRole>        allowedUploadedRoles;

	/** True when {@code role} may upload under this category. */
	public boolean permitsUploadBy(UploadedRole role) {
		return allowedUploadedRoles.isEmpty() || allowedUploadedRoles.contains(role);
	}
}
