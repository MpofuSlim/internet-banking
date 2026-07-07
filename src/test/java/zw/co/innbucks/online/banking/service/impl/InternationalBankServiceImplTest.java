package zw.co.innbucks.online.banking.service.impl;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import zw.co.innbucks.online.banking.domain.model.InternationalBank;
import zw.co.innbucks.online.banking.repository.InternationalBankRepository;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InternationalBankServiceImplTest {

	@Mock
	private InternationalBankRepository repository;

	private InternationalBankServiceImpl service;

	@BeforeEach
	void setUp() {
		service = new InternationalBankServiceImpl(repository);
	}

	@Nested
	class Search {

		@Test
		void blankQueryReturnsFirstBanksAlphabetically() {
			when(repository.findAllBy(any(Pageable.class))).thenReturn(new PageImpl<>(List.of()));

			service.search("  ", 10);

			var pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
			verify(repository).findAllBy(pageableCaptor.capture());
			assertThat(pageableCaptor.getValue().getSort().getOrderFor("bankName")).isNotNull();
			verify(repository, never()).search(anyString(), any());
		}

		@Test
		void queryIsTrimmedAndLikeWildcardsEscaped() {
			when(repository.search(anyString(), any(Pageable.class))).thenReturn(new PageImpl<>(List.of()));

			service.search(" 100%_bank ", 10);

			verify(repository).search(eq("100\\%\\_bank"), any(Pageable.class));
		}

		@Test
		void limitIsClampedToFifty() {
			when(repository.search(anyString(), any(Pageable.class))).thenReturn(new PageImpl<>(List.of()));

			service.search("barclays", 5000);

			var pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
			verify(repository).search(anyString(), pageableCaptor.capture());
			assertThat(pageableCaptor.getValue().getPageSize()).isEqualTo(50);
		}

		@Test
		void nonPositiveLimitIsClampedToOne() {
			when(repository.search(anyString(), any(Pageable.class))).thenReturn(new PageImpl<>(List.of()));

			service.search("barclays", 0);

			var pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
			verify(repository).search(anyString(), pageableCaptor.capture());
			assertThat(pageableCaptor.getValue().getPageSize()).isEqualTo(1);
		}
	}

	@Nested
	class ImportCsv {

		private InputStream csv(String content) {
			return new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8));
		}

		@Test
		void importsValidRowsUppercasingSwift() {
			when(repository.findFirstBySwiftCodeIgnoreCase(anyString())).thenReturn(Optional.empty());

			int imported = service.importCsv(csv("""
					swiftCode,bankName,country,city,branch
					barcgb22,Barclays Bank,United Kingdom,London,Head Office
					SBZAZAJJ,Standard Bank,South Africa,Johannesburg,
					"""));

			assertThat(imported).isEqualTo(2);
			var bankCaptor = ArgumentCaptor.forClass(InternationalBank.class);
			verify(repository, times(2)).save(bankCaptor.capture());
			assertThat(bankCaptor.getAllValues().get(0).getSwiftCode()).isEqualTo("BARCGB22");
			assertThat(bankCaptor.getAllValues().get(1).getBranch()).isNull();
		}

		@Test
		void skipsRowsMissingMandatoryFields() {
			int imported = service.importCsv(csv("""
					swiftCode,bankName,country,city,branch
					,No Swift Bank,Somewhere,,
					BARCGB22,,United Kingdom,,
					BOFAUS3N,Bank of America,,,
					"""));

			assertThat(imported).isZero();
			verify(repository, never()).save(any());
		}

		@Test
		void skipsDuplicatesWithinTheFileAndAgainstTheDatabase() {
			when(repository.findFirstBySwiftCodeIgnoreCase("BARCGB22")).thenReturn(Optional.empty());
			when(repository.findFirstBySwiftCodeIgnoreCase("SBZAZAJJ"))
					.thenReturn(Optional.of(InternationalBank.builder().swiftCode("SBZAZAJJ").build()));

			int imported = service.importCsv(csv("""
					swiftCode,bankName,country,city,branch
					BARCGB22,Barclays Bank,United Kingdom,,
					barcgb22,Barclays Bank Duplicate,United Kingdom,,
					SBZAZAJJ,Standard Bank,South Africa,,
					"""));

			assertThat(imported).isEqualTo(1);
			verify(repository, times(1)).save(any());
		}
	}
}
