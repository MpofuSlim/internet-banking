package zw.co.innbucks.online.banking.controller.api.admin;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.ExceptionHandler;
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

	@Override
	protected Page<SystemSetting> findAllWithSearch(String search, Pageable pageable) {

		return systemSettingService.searchByKey(search, pageable);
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

	/**
	 * Save-time validation refuses a bad value by throwing IllegalArgumentException (see
	 * SystemSettingServiceImpl.ValueShape). Nothing else in the app handles that type, so without this
	 * the refusal left the container to render a 500 HTML error page and the admin's toast read
	 * "Server error. Please try again later." — which reads as a system fault and hides the one thing
	 * they need to know: which key, and what is wrong with the value they typed.
	 *
	 * Deliberately scoped to THIS controller rather than the global advice: turning every stray
	 * IllegalArgumentException in the application into a 400 carrying its own message would both leak
	 * internals and disguise genuine server faults as client mistakes. The settings screen's messages
	 * are written for the person editing.
	 *
	 * Plain-text 400, byte-identical in shape to core's ValidationException handler, because
	 * helper.js getSafeErrorMessage passes a short non-HTML body straight through to the toast.
	 * Logged at WARN, not ERROR: a mistyped setting value is an expected user mistake, and at ERROR
	 * it lands a full stack trace in the stream that gets grepped during incidents.
	 */
	@ExceptionHandler(IllegalArgumentException.class)
	ResponseEntity<String> handleInvalidSettingValue(IllegalArgumentException ex) {

		log.warn("System setting rejected: {}", ex.getMessage());
		return ResponseEntity.badRequest()
				.contentType(MediaType.TEXT_PLAIN)
				.body(ex.getMessage());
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
