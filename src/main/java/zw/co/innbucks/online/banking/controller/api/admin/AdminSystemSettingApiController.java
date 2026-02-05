package zw.co.innbucks.online.banking.controller.api.admin;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import zw.co.innbucks.core.api.AbstractApi;
import zw.co.innbucks.core.dto.DataTableDto;
import zw.co.innbucks.core.jpa.JpaCrudService;
import zw.co.innbucks.core.mapper.BaseMapper;
import zw.co.innbucks.online.banking.domain.dto.SystemSettingDto;
import zw.co.innbucks.online.banking.domain.dto.UpdateSystemSettingRequest;
import zw.co.innbucks.online.banking.domain.mapper.SystemSettingMapper;
import zw.co.innbucks.online.banking.domain.model.SystemSetting;
import zw.co.innbucks.online.banking.service.SystemSettingService;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

@Slf4j
@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/admin/system-settings")
public class AdminSystemSettingApiController extends AbstractApi<SystemSettingDto, SystemSetting> {

	protected final SystemSettingService systemSettingService;
	protected final SystemSettingMapper  mapper;

	@GetMapping
	ResponseEntity<DataTableDto<SystemSettingDto>> getSettingsPaginated(
			@RequestParam("draw") int draw,
			@RequestParam("start") int start,
			@RequestParam("length") int length,
			@RequestParam(value = "search", required = false) String search) {

		int page = start / length;
		Pageable pageable = PageRequest.of(page, length, Sort.Direction.ASC, "key");

		Page<SystemSetting> settingsPage;
		if (StringUtils.hasText(search)) {
			settingsPage = systemSettingService.searchByKey(search, pageable);
		} else {
			settingsPage = systemSettingService.findAll(pageable);
		}

		DataTableDto<SystemSettingDto> dataTable = DataTableDto.<SystemSettingDto>builder()
				.draw(draw)
				.start(start)
				.recordsTotal(settingsPage.getTotalElements())
				.recordsFiltered(settingsPage.getTotalElements())
				.data(mapper.mapFromDomainList(settingsPage.getContent()))
				.build();

		return ResponseEntity.ok(dataTable);
	}

	@GetMapping("/key/{key}")
	ResponseEntity<SystemSettingDto> getSettingByKey(@PathVariable String key) {
		var setting = systemSettingService.findByKey(key)
				.orElseThrow(() -> new IllegalArgumentException("Setting not found: " + key));
		return ResponseEntity.ok(mapper.mapFromDomain(setting));
	}

	@PutMapping("/key/{key}")
	ResponseEntity<SystemSettingDto> updateSettingByKey(
			@PathVariable String key,
			@RequestBody UpdateSystemSettingRequest request) {
		var setting = systemSettingService.update(key, request.getValue(), request.isEnabled());
		return ResponseEntity.ok(mapper.mapFromDomain(setting));
	}

	@Override
	protected JpaCrudService<SystemSetting> getService() {
		return systemSettingService;
	}

	@Override
	protected BaseMapper<SystemSettingDto, SystemSetting> getMapper() {
		return mapper;
	}
}
