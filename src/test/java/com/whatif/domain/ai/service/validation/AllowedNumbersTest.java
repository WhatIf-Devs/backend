package com.whatif.domain.ai.service.validation;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class AllowedNumbersTest {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private static AllowedNumbers from(String json) {
		return AllowedNumbers.from(MAPPER.readTree(json));
	}

	@Test
	@DisplayName("achievementRate 는 비율로만 들어가고 금액에는 들어가지 않는다")
	void 달성률() {
		AllowedNumbers allowed = from("""
			{"summary": {"achievementRate": 93, "shortfall": 70}}
			""");

		assertThat(allowed.percents()).containsExactly(new BigDecimal("93"));
		assertThat(allowed.amountsMan()).containsExactly(new BigDecimal("70"));
	}

	@Test
	@DisplayName("periodMonths 와 monthsToDeadline 은 기간으로만 들어간다")
	void 기간() {
		AllowedNumbers allowed = from("""
			{"condition": {"periodMonths": 12}, "goal": {"monthsToDeadline": 7, "amount": 1000}}
			""");

		assertThat(allowed.periods()).containsExactlyInAnyOrder(12, 7);
		assertThat(allowed.amountsMan()).containsExactly(new BigDecimal("1000"));
	}

	@Test
	@DisplayName("versionNo 와 no 는 버전으로만 들어가고 versionNos·repeat 는 어디에도 넣지 않는다")
	void 버전() {
		AllowedNumbers allowed = from("""
			{"versions": [{"versionNo": 1}, {"no": 2}], "versionNos": [1, 2], "events": [{"repeat": 3}]}
			""");

		assertThat(allowed.versions()).containsExactlyInAnyOrder(1, 2);
		assertThat(allowed.amountsMan()).isEmpty();
	}

	@Test
	@DisplayName("중첩된 금액은 절댓값으로, YYYY-MM 문자열은 달로 모으고 불리언·null 은 무시한다")
	void 금액과_달() {
		AllowedNumbers allowed = from("""
			{"events": [{"month": "2027-05", "amount": -150, "fixed": true, "memo": null}],
			 "diff": {"finalAsset": 5.8}, "name": "2027년 계획"}
			""");

		assertThat(allowed.amountsMan()).containsExactlyInAnyOrder(new BigDecimal("150"), new BigDecimal("5.8"));
		assertThat(allowed.months()).containsExactly("2027-05");
	}

	@Test
	@DisplayName("입력에서 만든 허용 숫자로 검증하면 입력 밖의 금액은 실패한다")
	void 검증과_연결() {
		JsonNode input = MAPPER.readTree("""
			{"summary": {"finalAsset": 930, "shortfall": 70, "achievementRate": 93}}
			""");
		AnswerValidator validator = new AnswerValidator();

		assertThat(validator.validate("목표에 70만원 모자라요.", AllowedNumbers.from(input), AnswerKind.SUMMARY).passed())
			.isTrue();
		assertThat(validator.validate("목표의 93%예요.", AllowedNumbers.from(input), AnswerKind.SUMMARY).passed())
			.isTrue();
		assertThat(validator.validate("목표에 93만원 모자라요.", AllowedNumbers.from(input), AnswerKind.SUMMARY).reasons())
			.containsExactly("amount_mismatch:93만원");
	}

}
