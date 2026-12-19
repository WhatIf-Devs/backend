package com.whatif.domain.ai.service.validation;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 문장에서 숫자를 뽑아요. 참조 구현 PATTERNS 를 위에서부터 차례로 찾고, 찾은 부분은 공백으로 지워
 * 다음 규칙이 같은 숫자를 다시 잡지 않게 해요. 마지막에 남은 숫자는 UNKNOWN 이에요.
 */
final class NumberExtractor {

	enum Type { MONEY, PERCENT, YEAR_MONTH, YEAR, PERIOD_YEARS, PERIOD_MONTHS, MONTH, VERSION, UNKNOWN }

	/** value 타입: MONEY·PERCENT 는 BigDecimal, YEAR_MONTH·UNKNOWN 은 String, 나머지는 Integer. */
	record Extracted(Type type, Object value, String raw) {
	}

	private record Rule(Type type, Pattern pattern, Function<MatchResult, Object> value) {
	}

	/** 파이썬 re 처럼 \d·\s 가 유니코드 숫자·공백도 잡게 해요. 전각 숫자로 검증을 피하지 못하게요. */
	private static Pattern compile(String regex) {
		return Pattern.compile(regex, Pattern.UNICODE_CHARACTER_CLASS);
	}

	private static final List<Rule> RULES = List.of(
		new Rule(Type.MONEY, compile("(\\d[\\d,]*)\\s*억\\s*(?:(\\d[\\d,]*)\\s*만\\s*)?원"),
			m -> number(m.group(1)).multiply(BigDecimal.valueOf(10000))
				.add(m.group(2) != null ? number(m.group(2)) : BigDecimal.ZERO)),
		new Rule(Type.MONEY, compile("(\\d[\\d,]*)\\s*만\\s*(\\d)\\s*천\\s*원"),
			m -> number(m.group(1)).add(number(m.group(2)).movePointLeft(1))),
		new Rule(Type.MONEY, compile("(\\d[\\d,]*(?:\\.\\d+)?)\\s*만\\s*원"),
			m -> number(m.group(1))),
		new Rule(Type.MONEY, compile("(\\d)\\s*천\\s*원"),
			m -> number(m.group(1)).movePointLeft(1)),
		new Rule(Type.PERCENT, compile("(\\d+(?:\\.\\d+)?)\\s*%"),
			m -> number(m.group(1))),
		new Rule(Type.YEAR_MONTH, compile("(\\d{4})\\s*년\\s*(\\d{1,2})\\s*월"),
			m -> "%04d-%02d".formatted(integer(m.group(1)), integer(m.group(2)))),
		new Rule(Type.YEAR, compile("(\\d{4})\\s*년"),
			m -> integer(m.group(1))),
		new Rule(Type.PERIOD_YEARS, compile("(\\d{1,2})\\s*년"),
			m -> integer(m.group(1)) * 12),
		new Rule(Type.PERIOD_MONTHS, compile("(\\d{1,3})\\s*개월"),
			m -> integer(m.group(1))),
		new Rule(Type.MONTH, compile("(\\d{1,2})\\s*월"),
			m -> integer(m.group(1))),
		new Rule(Type.VERSION, compile("[Vv]\\s*(\\d{1,2})"),
			m -> integer(m.group(1)))
	);
	private static final Pattern LEFTOVER_DIGITS = compile("\\d+");

	private NumberExtractor() {
	}

	static List<Extracted> extract(String text) {
		String remaining = text.replace('−', '-').replace('–', '-');
		List<Extracted> found = new ArrayList<>();
		for (Rule rule : RULES) {
			remaining = rule.pattern().matcher(remaining).replaceAll(m -> {
				found.add(new Extracted(rule.type(), rule.value().apply(m), m.group()));
				return " ".repeat(m.group().length());
			});
		}
		Matcher leftover = LEFTOVER_DIGITS.matcher(remaining);
		while (leftover.find()) {
			found.add(new Extracted(Type.UNKNOWN, leftover.group(), leftover.group()));
		}
		return found;
	}

	private static BigDecimal number(String digits) {
		return new BigDecimal(digits.replace(",", ""));
	}

	private static int integer(String digits) {
		return Integer.parseInt(digits);
	}

}
