package zw.co.innbucks.online.banking.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import zw.co.innbucks.online.banking.config.JacksonConfig.SanitizingStringDeserializer;
import zw.co.innbucks.online.banking.domain.dto.ChangePasswordDto;
import zw.co.innbucks.online.banking.domain.dto.TransactionDto;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The sanitizer is the ONE boundary that keeps invisible characters out of every JSON entry point:
 * accounts pasted with a leading space have already reached the switch and bounced there ("Invalid
 * account at FBC"). These tests pin both halves of the contract: user-typed values are cleaned, and
 * password fields are left byte-exact (login is a form post the sanitizer never sees, so a trimmed
 * change-password + an untrimmed login would strand the user behind a permanent lock).
 */
class JacksonConfigTest {

	private ObjectMapper mapper;

	@BeforeEach
	void setUp() {
		mapper = new ObjectMapper();
		mapper.registerModule(new JacksonConfig().jsonInputSanitizerModule());
	}

	@Test
	@DisplayName("leading/trailing whitespace is stripped from JSON string fields")
	void stripsEdgeWhitespace() throws Exception {
		var dto = mapper.readValue("{\"beneficiaryAccount\":\" 4827523800762 \"}", TransactionDto.class);

		assertThat(dto.getBeneficiaryAccount()).isEqualTo("4827523800762");
	}

	@Test
	@DisplayName("non-breaking and zero-width characters are removed")
	void removesInvisibleCharacters() throws Exception {
		// NBSP edges + a zero-width space and a BOM hidden inside the number
		var json = "{\"beneficiaryAccount\":\" 4827​5238﻿00762 \"}";
		var dto = mapper.readValue(json, TransactionDto.class);

		assertThat(dto.getBeneficiaryAccount()).isEqualTo("4827523800762");
	}

	@Test
	@DisplayName("interior spacing in free text survives; exotic spaces fold to plain spaces")
	void preservesInteriorSpacing() throws Exception {
		// narration typed with a non-breaking space pasted mid-sentence
		var json = "{\"narration\":\" ZINARA - RETINAH CAR AGS 0409 \"}";
		var dto = mapper.readValue(json, TransactionDto.class);

		assertThat(dto.getNarration()).isEqualTo("ZINARA - RETINAH CAR AGS 0409");
	}

	@Test
	@DisplayName("password fields are left byte-exact")
	void leavesPasswordFieldsUntouched() throws Exception {
		var dto = mapper.readValue(
				"{\"currentPassword\":\" old pass \",\"newPassword\":\" new pass \",\"confirmPassword\":\" new pass \"}",
				ChangePasswordDto.class);

		assertThat(dto.getCurrentPassword()).isEqualTo(" old pass ");
		assertThat(dto.getNewPassword()).isEqualTo(" new pass ");
		assertThat(dto.getConfirmPassword()).isEqualTo(" new pass ");
	}

	@Test
	@DisplayName("sanitize() edge cases: null, empty and blank values")
	void sanitizeEdgeCases() {
		assertThat(SanitizingStringDeserializer.sanitize(null)).isNull();
		assertThat(SanitizingStringDeserializer.sanitize("")).isEmpty();
		// an all-whitespace value collapses to empty so required-field validation still fires
		assertThat(SanitizingStringDeserializer.sanitize("  ​ ")).isEmpty();
		assertThat(SanitizingStringDeserializer.sanitize("unchanged")).isEqualTo("unchanged");
	}
}
