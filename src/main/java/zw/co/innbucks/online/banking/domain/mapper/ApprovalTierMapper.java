package zw.co.innbucks.online.banking.domain.mapper;

import org.mapstruct.AfterMapping;
import org.mapstruct.Builder;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;
import zw.co.innbucks.core.mapper.BaseMapper;
import zw.co.innbucks.online.banking.domain.dto.ApprovalTierDto;
import zw.co.innbucks.online.banking.domain.dto.ApprovalTierLimitDto;
import zw.co.innbucks.online.banking.domain.dto.TierMemberDto;
import zw.co.innbucks.online.banking.domain.model.ApprovalTier;
import zw.co.innbucks.online.banking.domain.model.ApprovalTierLimit;
import zw.co.innbucks.online.banking.domain.model.User;

import java.util.Set;

@Mapper(componentModel = "spring", builder = @Builder(disableBuilder = true))
public abstract class ApprovalTierMapper extends BaseMapper<ApprovalTierDto, ApprovalTier> {

	// Members are projected to TierMemberDto for read responses. memberIds is left null
	// on the read side because the UI uses the members[] list directly.
	@Mapping(target = "members", source = "members")
	@Mapping(target = "memberIds", ignore = true)
	@Override
	public abstract ApprovalTierDto mapFromDomain(ApprovalTier tier);

	// memberIds → User entities is resolved by ApprovalTierServiceImpl (mapper has no
	// repository access). Same pattern as previously used for the (now-removed) approver group.
	@Mapping(target = "members", ignore = true)
	@Override
	public abstract ApprovalTier mapToDomain(ApprovalTierDto dto);

	// Sub-mappings — MapStruct picks these up for collection children automatically.
	public abstract ApprovalTierLimitDto mapLimit(ApprovalTierLimit limit);

	@Mapping(target = "approvalTier", ignore = true)
	public abstract ApprovalTierLimit mapLimit(ApprovalTierLimitDto dto);

	@Mapping(target = "userId", source = "id")
	public abstract TierMemberDto mapMember(User user);

	public abstract Set<TierMemberDto> mapMembers(Set<User> users);

	// Wire the back-reference on each limit after the parent is built. Without this the
	// inverse side of the @OneToMany is null and Hibernate won't persist the FK.
	@AfterMapping
	protected void linkLimitsBack(@MappingTarget ApprovalTier tier) {
		if (tier.getLimits() != null) {
			tier.getLimits().forEach(limit -> limit.setApprovalTier(tier));
		}
	}
}
