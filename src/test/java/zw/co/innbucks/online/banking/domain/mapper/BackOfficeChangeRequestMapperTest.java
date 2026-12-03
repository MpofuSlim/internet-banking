package zw.co.innbucks.online.banking.domain.mapper;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeChangeRequestStatus;
import zw.co.innbucks.online.banking.domain.enums.BackOfficeOperation;
import zw.co.innbucks.online.banking.domain.model.BackOfficeChangeRequest;
import zw.co.innbucks.online.banking.support.MockSecurityContext;
import zw.co.innbucks.online.banking.support.TestFixtures;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The masking the checker queue depends on.
 *
 * <p>A change request's payload is free-form JSON of whatever the maker submitted, so it can carry a
 * password, a one-time code or a full account number — and the queue is read by more people than may
 * act on it. Without masking, a screen built to help a second officer check a change becomes the
 * easiest place in the bank to read a credential in clear, and it stays readable for as long as the
 * request row lives.
 *
 * <p>The expectations here are the audit trail's rules, deliberately: credentials are dropped
 * entirely, identifiers keep their last four characters so a person can still recognise the account
 * they are approving. Two sets of rules would drift, and the one on screen is the one nobody
 * reviews.
 */
class BackOfficeChangeRequestMapperTest {

	private final ObjectMapper                  objectMapper = new ObjectMapper();
	private final BackOfficeChangeRequestMapper mapper       = new BackOfficeChangeRequestMapper(objectMapper);

	@AfterEach
	void clearSecurityContext() {
		MockSecurityContext.clear();
	}

	private static BackOfficeChangeRequest request(String payload, String beforeSnapshot, String createdBy) {

		return BackOfficeChangeRequest.builder()
				.operation(BackOfficeOperation.CREATE_CORPORATE_USER)
				.status(BackOfficeChangeRequestStatus.PENDING_AUTHORIZATION)
				.clientId("client-1")
				.clientName("Acme Corp")
				.targetId("target-1")
				.displayName("jsmith")
				.createdBy(createdBy)
				.payload(payload)
				.beforeSnapshot(beforeSnapshot)
				.build();
	}

	private Map<String, Object> parse(String json) throws Exception {

		return objectMapper.readValue(json, new TypeReference<LinkedHashMap<String, Object>>() {});
	}

	@Nested
	@DisplayName("masking the captured documents")
	class Masking {

		@Test
		void credentialsAreDroppedFromThePayload() throws Exception {

			var payload = "{\"username\":\"jsmith\",\"password\":\"S3cret-Pass\",\"token\":\"884412\"}";

			var masked = parse(mapper.toDto(request(payload, null, "user-1"), "John Smith").getPayload());

			assertThat(masked).containsEntry("password", "****");
			assertThat(masked).containsEntry("token", "****");
			// The clear value must not survive anywhere in the document — asserting only the masked
			// key would still pass if the original were copied to a second field.
			assertThat(masked.values()).doesNotContain("S3cret-Pass", "884412");
		}

		@Test
		void credentialsAreDroppedFromTheBeforeSnapshotToo() throws Exception {

			// The snapshot is the OTHER half of the checker's diff. Masking one side and not the
			// other leaves the credential on screen in the "old value" column.
			var snapshot = "{\"username\":\"jsmith\",\"password\":\"Previous-Pass\"}";

			var masked = parse(mapper.toDto(request(null, snapshot, "user-1"), "John Smith").getBeforeSnapshot());

			assertThat(masked).containsEntry("password", "****");
			assertThat(masked.values()).doesNotContain("Previous-Pass");
		}

		@Test
		void anAccountNumberIsShownInFullSoTheCheckerCanCheckIt() throws Exception {

			// Masking an account number here would defeat the screen: a checker approving an account
			// link exists to verify it is the RIGHT account, and four digits cannot answer that. The
			// same staff already see the number in full on the screen where it is entered — a
			// credential is the thing they must never see, and that is masked above.
			var payload = "{\"accountNumber\":\"0100140914401\",\"accountType\":\"CURRENT\"}";

			var masked = parse(mapper.toDto(request(payload, null, "user-1"), "John Smith").getPayload());

			assertThat(masked).containsEntry("accountNumber", "0100140914401");
			// Sibling fields whose NAME merely contains "account" must survive intact too — a type
			// rendered as a mangled fragment of itself is a change nobody can review.
			assertThat(masked).containsEntry("accountType", "CURRENT");
		}

		@Test
		void ordinaryFieldsSurviveUntouched() throws Exception {

			// Over-masking is its own failure: a checker who cannot read the change cannot check it,
			// and will approve on the maker's word instead.
			var payload = "{\"firstName\":\"John\",\"lastName\":\"Smith\","
					+ "\"email\":\"john.smith@example.com\",\"active\":true}";

			var masked = parse(mapper.toDto(request(payload, null, "user-1"), "John Smith").getPayload());

			assertThat(masked)
					.containsEntry("firstName", "John")
					.containsEntry("lastName", "Smith")
					.containsEntry("email", "john.smith@example.com")
					.containsEntry("active", true);
		}

		/**
		 * No payload captured today nests a credential — but the payload is whatever DTO the capture
		 * endpoint received, so the day one grows a nested object a top-level-only sweep would put its
		 * contents on screen with nothing to signal that anything had changed.
		 */
		@Test
		void credentialsAreMaskedInsideNestedObjectsAndLists() throws Exception {

			var payload = "{\"credential\":{\"username\":\"jsmith\",\"password\":\"Secret-1\"},"
					+ "\"logins\":[{\"token\":\"abc123\",\"channel\":\"EMAIL\"}]}";

			var dto = mapper.toDto(request(payload, null, "user-1"), "John Smith");

			// The whole document, checked as text: whatever the shape, the secret must not be in it.
			assertThat(dto.getPayload()).doesNotContain("Secret-1", "abc123");
			// ...and the surrounding fields still survive, or the checker cannot read the change.
			assertThat(dto.getPayload()).contains("jsmith", "EMAIL");
		}

		@Test
		void nullAndBlankDocumentsPassStraightThrough() {

			// Most operations store no before-snapshot at all (there is nothing yet to have changed).
			// Turning that null into "{}" would make the detail panel render an empty diff rather
			// than the "nothing to compare" it actually is.
			var dto = mapper.toDto(request(null, "   ", "user-1"), "John Smith");

			assertThat(dto.getPayload()).isNull();
			assertThat(dto.getBeforeSnapshot()).isEqualTo("   ");
		}

		@Test
		void anUnreadableDocumentBecomesAnEmptyObjectRatherThanTheRawString() {

			// A document we cannot parse is one we cannot prove is safe to show, so it is replaced
			// wholesale. Falling back to the raw string would hand the screen exactly the content the
			// masking exists to withhold — and the checker still has the operation, target and maker
			// to act on.
			var truncated = mapper.toDto(request("{\"password\":\"S3cret-Pass\"", null, "user-1"),
					"John Smith");
			var notJsonAtAll = mapper.toDto(request("password=S3cret-Pass", null, "user-1"),
					"John Smith");
			// A JSON array parses as JSON but is not the object shape the sanitizer walks, so it
			// takes the same route rather than being passed along unmasked.
			var wrongShape = mapper.toDto(request("[\"S3cret-Pass\"]", null, "user-1"), "John Smith");

			assertThat(truncated.getPayload()).isEqualTo("{}");
			assertThat(notJsonAtAll.getPayload()).isEqualTo("{}");
			assertThat(wrongShape.getPayload()).isEqualTo("{}");
		}
	}

	@Nested
	@DisplayName("ownRequest — the flag the queue hides an unusable approve button behind")
	class Ownership {

		@Test
		void isTrueWhenTheViewerCapturedTheRequest() {

			MockSecurityContext.setDefaultUser();

			assertThat(mapper.toDto(request(null, null, TestFixtures.USER_ID), "John Smith").isOwnRequest())
					.isTrue();
		}

		@Test
		void isFalseForSomebodyElsesRequest() {

			// The real maker-checker refusal lives in the approval service; this flag only decides
			// what the screen offers. Getting it backwards would either hide the approve button from
			// the one person allowed to press it, or offer it to the maker and answer with a bare
			// access-denied.
			MockSecurityContext.setDefaultUser();

			assertThat(mapper.toDto(request(null, null, "another-officer"), "Jane Doe").isOwnRequest())
					.isFalse();
		}

		@Test
		void isFalseWhenTheRequestNamesNoMaker() {

			MockSecurityContext.setDefaultUser();

			assertThat(mapper.toDto(request(null, null, null), null).isOwnRequest()).isFalse();
		}

		@Test
		void isFalseWhenThereIsNoSignedInUserToCompareAgainst() {

			// No security context resolves the current user to an empty id. That must never match a
			// stored maker id and hand an anonymous caller a request marked as their own.
			assertThat(mapper.toDto(request(null, null, TestFixtures.USER_ID), "John Smith").isOwnRequest())
					.isFalse();
		}
	}

	@Test
	@DisplayName("a file request's outcome reaches the screen as written (one entry per row); others have none")
	void carriesTheOutcome() throws Exception {
		var request = request("{}", null, "user-1");
		request.setOutcome("{\"rows\":[{\"row\":2,\"displayName\":\"Jane Moyo (jane.moyo)\",\"applied\":true,"
				+ "\"clientId\":\"client-9\",\"message\":null}]}");

		var outcome = parse(mapper.toDto(request, "John Smith").getOutcome());

		assertThat(outcome.get("rows")).asList().singleElement()
				.satisfies(row -> {
					@SuppressWarnings("unchecked")
					var entry = (Map<String, Object>) row;
					assertThat(entry).containsEntry("clientId", "client-9").containsEntry("applied", true);
				});
		assertThat(mapper.toDto(request("{}", null, "user-1"), "John Smith").getOutcome()).isNull();
	}
}
