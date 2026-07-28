package zw.co.innbucks.online.banking.controller.api.admin;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import zw.co.innbucks.online.banking.domain.dto.ClientFeatureMatrixDto;
import zw.co.innbucks.online.banking.domain.dto.ClientFeatureOverrideDto;
import zw.co.innbucks.online.banking.service.ClientFeatureService;

import java.util.List;

import static zw.co.innbucks.core.api.AbstractApi.BASE_URI;

/**
 * The client feature matrix — which capabilities each client type may use. Gated on the existing
 * SYSTEM_SETTINGS permissions rather than new ones: seeded roles are only ever created, never
 * re-synced, so a brand new permission reaches nobody on an existing install without deploy SQL.
 */
@Slf4j
@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping(BASE_URI + "/admin/client-features")
public class AdminClientFeatureApiController {

	private final ClientFeatureService clientFeatureService;

	@GetMapping
	ResponseEntity<List<ClientFeatureMatrixDto>> getMatrix() {

		return ResponseEntity.ok(clientFeatureService.getMatrix());
	}

	@PutMapping
	ResponseEntity<List<ClientFeatureMatrixDto>> updateMatrix(@RequestBody List<ClientFeatureMatrixDto> matrix) {

		return ResponseEntity.ok(clientFeatureService.updateMatrix(matrix));
	}

	/**
	 * Single-client exceptions. Client-scoped but still feature administration, so they sit here under the
	 * same permission as the matrix rather than under the corporate/individual client APIs — one place, one
	 * permission, for every way a feature can be switched.
	 */
	@GetMapping("/client/{clientId}")
	ResponseEntity<List<ClientFeatureOverrideDto>> getClientFeatures(@PathVariable String clientId) {

		return ResponseEntity.ok(clientFeatureService.getClientOverrides(clientId));
	}

	/** Records or clears one exception. A null {@code override} returns the client to its type's rule. */
	@PutMapping("/client/{clientId}")
	ResponseEntity<List<ClientFeatureOverrideDto>> setClientFeature(@PathVariable String clientId,
	                                                                @RequestBody ClientFeatureOverrideDto request) {

		return ResponseEntity.ok(clientFeatureService.setClientOverride(
				clientId, request.getFeature(), request.getOverride()));
	}
}
