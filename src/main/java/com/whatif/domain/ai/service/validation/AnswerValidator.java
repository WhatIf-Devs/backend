package com.whatif.domain.ai.service.validation;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import com.whatif.domain.ai.service.validation.NumberExtractor.Extracted;

/**
 * AI 가 만든 문장을 검증해요 (ai/tests/reference/validate_answer.py 의 check).
 * 숫자 대조 → 금지 표현 → 지시형 → 이자 언급 → 문장 수 → 길이 → 해요체 순서로 보고, 실패 이유를 모두 모아요.
 */
public class AnswerValidator {

	public static final List<String> FORBIDDEN_PHRASES =
		List.of("반드시", "무조건", "확실히", "추천", "가장 좋은", "1위", "보장", "투자하");
	private static final List<String> INTEREST_WORDS = List.of("이자", "금리", "세금", "수익률");
	private static final Pattern SENTENCE_BREAK =
		Pattern.compile("(?<=[.!?])\\s+", Pattern.UNICODE_CHARACTER_CLASS);
	private static final Pattern HAEYO_ENDING = Pattern.compile("(요|죠)[.!?]?$");

	public ValidationResult validate(String text, AllowedNumbers allowed, AnswerKind kind) {
		if (text == null || text.isBlank()) {
			return ValidationResult.of(List.of("empty"));
		}
		List<String> reasons = new ArrayList<>();
		checkNumbers(text, allowed, kind, reasons);
		for (String phrase : FORBIDDEN_PHRASES) {
			if (text.contains(phrase)) {
				reasons.add("forbidden_phrase:" + phrase);
			}
		}
		if (text.contains("세요")) {
			reasons.add("imperative");
		}
		if (kind != AnswerKind.EXPLAIN_TERM && INTEREST_WORDS.stream().anyMatch(text::contains)) {
			reasons.add("interest_mention");
		}
		if (kind.maxSentences() != null && countSentences(text) > kind.maxSentences()) {
			reasons.add("too_many_sentences");
		}
		if (text.codePointCount(0, text.length()) > kind.maxLength()) {
			reasons.add("too_long");
		}
		if (kind != AnswerKind.SCENARIO_NAME && !HAEYO_ENDING.matcher(text.strip()).find()) {
			reasons.add("not_haeyo");
		}
		return ValidationResult.of(reasons);
	}

	private void checkNumbers(String text, AllowedNumbers allowed, AnswerKind kind, List<String> reasons) {
		Set<BigDecimal> amounts = allowed.amountsMan().stream()
			.map(AnswerValidator::toAmountKey).collect(Collectors.toSet());
		Set<BigDecimal> percents = allowed.percents().stream()
			.map(BigDecimal::stripTrailingZeros).collect(Collectors.toSet());
		Set<Integer> years = allowed.months().stream()
			.map(month -> Integer.parseInt(month.substring(0, 4))).collect(Collectors.toSet());
		Set<Integer> monthsOfYear = allowed.months().stream()
			.map(month -> Integer.parseInt(month.substring(5))).collect(Collectors.toSet());

		for (Extracted number : NumberExtractor.extract(text)) {
			String reason = kind == AnswerKind.EXPLAIN_TERM
				? "number_in_term"
				: mismatchReason(number, allowed, amounts, percents, years, monthsOfYear);
			if (reason != null) {
				reasons.add(reason + ":" + number.raw());
			}
		}
	}

	/** 허용된 숫자면 null, 아니면 실패 이유 이름을 돌려줘요. */
	private String mismatchReason(Extracted number, AllowedNumbers allowed, Set<BigDecimal> amounts,
		Set<BigDecimal> percents, Set<Integer> years, Set<Integer> monthsOfYear) {
		Object value = number.value();
		return switch (number.type()) {
			case MONEY -> amounts.contains(toAmountKey((BigDecimal)value)) ? null : "amount_mismatch";
			case PERCENT -> percents.contains(((BigDecimal)value).stripTrailingZeros()) ? null : "percent_not_allowed";
			case YEAR_MONTH -> allowed.months().contains(value) ? null : "month_mismatch";
			case YEAR -> years.contains(value) ? null : "year_mismatch";
			case PERIOD_YEARS, PERIOD_MONTHS -> allowed.periods().contains(value) ? null : "period_mismatch";
			case MONTH -> monthsOfYear.contains(value) ? null : "month_mismatch";
			case VERSION -> allowed.versions().contains(value) ? null : "version_mismatch";
			case UNKNOWN -> "unknown_number";
		};
	}

	/** 금액은 절댓값을 소수 첫째 자리까지 반올림(HALF_UP)해서 비교해요. 5.8 과 5.80 을 같게 봐요. */
	private static BigDecimal toAmountKey(BigDecimal amount) {
		return amount.abs().setScale(1, RoundingMode.HALF_UP);
	}

	private static long countSentences(String text) {
		return Arrays.stream(SENTENCE_BREAK.split(text.strip()))
			.filter(part -> !part.isBlank())
			.count();
	}

}
