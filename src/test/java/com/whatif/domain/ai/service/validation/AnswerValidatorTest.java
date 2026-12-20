package com.whatif.domain.ai.service.validation;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class AnswerValidatorTest {

	/** AI 팀이 관리하는 원본 파일을 복사하지 않고 그대로 읽어요. 그래들 테스트는 프로젝트 폴더에서 돌아요. */
	private static final Path CASES_FILE = Path.of("ai", "tests", "validator.cases.json");
	private static final JsonNode CASES = JsonMapper.builder().build().readTree(CASES_FILE.toFile());

	private final AnswerValidator validator = new AnswerValidator();

	static Stream<Arguments> cases() {
		return CASES.get("cases").values().stream()
			.map(c -> Arguments.of("#" + c.get("id").asInt() + " " + c.get("answer").asString(), c));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("cases")
	@DisplayName("validator.cases.json 케이스마다 통과 여부와 실패 이유 종류가 기대값과 같다")
	void 케이스_파일(String name, JsonNode testCase) {
		ValidationResult result = validator.validate(
			testCase.get("answer").asString(),
			toAllowed(testCase.get("allowed")),
			AnswerKind.fromKey(testCase.get("kind").asString()));

		Set<String> prefixes = result.reasons().stream()
			.map(reason -> reason.split(":", 2)[0])
			.collect(Collectors.toSet());
		Set<String> expected = testCase.get("expectedReasonPrefixes").values().stream()
			.map(JsonNode::asString)
			.collect(Collectors.toSet());
		assertThat(result.passed()).as("reasons=%s", result.reasons())
			.isEqualTo(testCase.get("expectedPass").asBoolean());
		assertThat(prefixes).isEqualTo(expected);
	}

	@Test
	@DisplayName("금지 표현 목록이 케이스 파일의 forbiddenPhrases 와 같다")
	void 금지_표현_목록() {
		assertThat(AnswerValidator.FORBIDDEN_PHRASES)
			.containsExactlyElementsOf(CASES.get("forbiddenPhrases").values().stream()
				.map(JsonNode::asString).toList());
	}

	@Test
	@DisplayName("빈 문장이면 empty 하나로 실패한다")
	void 빈_문장() {
		ValidationResult result = validator.validate("  ", AllowedNumbers.empty(), AnswerKind.SUMMARY);

		assertThat(result.passed()).isFalse();
		assertThat(result.reasons()).containsExactly("empty");
	}

	@Test
	@DisplayName("억 단위 금액과 소수 금액을 만원으로 바꿔 BigDecimal 로 비교한다")
	void 억_단위와_소수_금액() {
		AllowedNumbers allowed = amounts("12000", "5.80");

		assertThat(validator.validate("1억 2,000만원이 돼요.", allowed, AnswerKind.SUMMARY).passed()).isTrue();
		assertThat(validator.validate("매달 5.8만원 더 필요해요.", allowed, AnswerKind.SUMMARY).passed()).isTrue();
		assertThat(validator.validate("1억 3,000만원이 돼요.", allowed, AnswerKind.SUMMARY).reasons())
			.containsExactly("amount_mismatch:1억 3,000만원");
	}

	@Test
	@DisplayName("음수 기호(U+2212)가 붙은 금액은 절댓값으로 비교한다")
	void 음수_금액() {
		ValidationResult result = validator.validate("−130만원 차이예요.", amounts("130"), AnswerKind.SUMMARY);

		assertThat(result.passed()).as("reasons=%s", result.reasons()).isTrue();
	}

	@Test
	@DisplayName("전각 숫자로 쓴 금액도 숫자로 잡아 대조한다")
	void 전각_숫자() {
		ValidationResult result = validator.validate("１３０만원 더 쌓여요.", amounts("120"), AnswerKind.SUMMARY);

		assertThat(result.reasons()).containsExactly("amount_mismatch:１３０만원");
	}

	@Test
	@DisplayName("기간은 개월과 년(×12)을 허용 기간과 대조한다")
	void 기간() {
		AllowedNumbers allowed = new AllowedNumbers(Set.of(), Set.of(), Set.of(), Set.of(12, 24), Set.of());

		assertThat(validator.validate("12개월 뒤에 닿아요.", allowed, AnswerKind.SUMMARY).passed()).isTrue();
		assertThat(validator.validate("2년 뒤에 닿아요.", allowed, AnswerKind.SUMMARY).passed()).isTrue();
		assertThat(validator.validate("6개월 뒤에 닿아요.", allowed, AnswerKind.SUMMARY).reasons())
			.containsExactly("period_mismatch:6개월");
		assertThat(validator.validate("3년 뒤에 닿아요.", allowed, AnswerKind.SUMMARY).reasons())
			.containsExactly("period_mismatch:3년");
	}

	@Test
	@DisplayName("단위 없는 숫자는 unknown_number 로 실패한다")
	void 단위_없는_숫자() {
		ValidationResult result = validator.validate("3번 더 모으면 돼요.", AllowedNumbers.empty(), AnswerKind.SUMMARY);

		assertThat(result.reasons()).containsExactly("unknown_number:3");
	}

	@Test
	@DisplayName("글자 수 상한을 넘으면 too_long, 경계값은 통과한다")
	void 글자_수_경계() {
		String atLimit = "가".repeat(29) + "요";
		String overLimit = "가".repeat(30) + "요";

		assertThat(validator.validate(atLimit, AllowedNumbers.empty(), AnswerKind.SCENARIO_NAME).passed()).isTrue();
		assertThat(validator.validate(overLimit, AllowedNumbers.empty(), AnswerKind.SCENARIO_NAME).reasons())
			.containsExactly("too_long");
	}

	@Test
	@DisplayName("문장 수 상한을 넘으면 too_many_sentences 로 실패한다")
	void 문장_수() {
		ValidationResult result = validator.validate("늘어요. 줄어요.", AllowedNumbers.empty(), AnswerKind.SUMMARY);

		assertThat(result.reasons()).containsExactly("too_many_sentences");
	}

	@Test
	@DisplayName("해요체로 끝나지 않으면 not_haeyo 로 실패하고, 상황 이름은 보지 않는다")
	void 해요체() {
		assertThat(validator.validate("자산이 늘어난다.", AllowedNumbers.empty(), AnswerKind.SUMMARY).reasons())
			.containsExactly("not_haeyo");
		assertThat(validator.validate("내 집 마련 계획", AllowedNumbers.empty(), AnswerKind.SCENARIO_NAME).passed())
			.isTrue();
	}

	private static AllowedNumbers amounts(String... values) {
		return new AllowedNumbers(Stream.of(values).map(BigDecimal::new).collect(Collectors.toSet()),
			Set.of(), Set.of(), Set.of(), Set.of());
	}

	/** 케이스 파일의 allowed 는 이미 만들어진 허용 숫자 모음이라 그대로 옮겨요. */
	private static AllowedNumbers toAllowed(JsonNode allowed) {
		return new AllowedNumbers(
			read(allowed, "amountsMan", JsonNode::decimalValue),
			read(allowed, "percents", JsonNode::decimalValue),
			read(allowed, "months", JsonNode::asString),
			read(allowed, "periods", JsonNode::intValue),
			read(allowed, "versions", JsonNode::intValue));
	}

	private static <T> Set<T> read(JsonNode allowed, String field, Function<JsonNode, T> mapper) {
		JsonNode array = allowed.get(field);
		if (array == null) {
			return Set.of();
		}
		return array.values().stream().map(mapper).collect(Collectors.toSet());
	}

}
