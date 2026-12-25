package com.whatif.domain.ai.service.validation;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import tools.jackson.databind.JsonNode;

/**
 * AI 답변에 나와도 되는 숫자 모음. 서버가 AI 에 넘긴 입력 안의 값만 허용해요.
 *
 * @param amountsMan 금액(만원)
 * @param percents   비율(%)
 * @param months     달("YYYY-MM")
 * @param periods    기간(개월)
 * @param versions   버전 번호
 */
public record AllowedNumbers(
	Set<BigDecimal> amountsMan,
	Set<BigDecimal> percents,
	Set<String> months,
	Set<Integer> periods,
	Set<Integer> versions
) {

	/** 비율·기간·버전은 금액이 아니라서 금액 모음에 넣지 않아요. */
	private static final Set<String> NOT_AMOUNT_KEYS = Set.of(
		"achievementRate", "periodMonths", "monthsToDeadline", "versionNo", "no", "versionNos", "repeat");
	private static final Pattern YEAR_MONTH = Pattern.compile("\\d{4}-\\d{2}");

	public AllowedNumbers {
		amountsMan = Set.copyOf(amountsMan);
		percents = Set.copyOf(percents);
		months = Set.copyOf(months);
		periods = Set.copyOf(periods);
		versions = Set.copyOf(versions);
	}

	public static AllowedNumbers empty() {
		return new AllowedNumbers(Set.of(), Set.of(), Set.of(), Set.of(), Set.of());
	}

	/** AI 입력 JSON 에서 허용 숫자를 모아요 (참조 구현 allowed_from_input). */
	public static AllowedNumbers from(JsonNode input) {
		Set<BigDecimal> amounts = new HashSet<>();
		Set<BigDecimal> percents = new HashSet<>();
		Set<String> months = new HashSet<>();
		Set<Integer> periods = new HashSet<>();
		Set<Integer> versions = new HashSet<>();
		walkAmountsAndMonths(input, amounts, months);
		collectLabeled(input, percents, periods, versions);
		return new AllowedNumbers(amounts, percents, months, periods, versions);
	}

	private static void walkAmountsAndMonths(JsonNode node, Set<BigDecimal> amounts, Set<String> months) {
		if (node == null) {
			return;
		}
		if (node.isObject()) {
			for (Map.Entry<String, JsonNode> entry : node.properties()) {
				if (!NOT_AMOUNT_KEYS.contains(entry.getKey())) {
					walkAmountsAndMonths(entry.getValue(), amounts, months);
				}
			}
		} else if (node.isArray()) {
			node.values().forEach(child -> walkAmountsAndMonths(child, amounts, months));
		} else if (node.isNumber()) {
			amounts.add(node.decimalValue().abs());
		} else if (node.isString() && YEAR_MONTH.matcher(node.asString()).matches()) {
			months.add(node.asString());
		}
	}

	private static void collectLabeled(JsonNode node, Set<BigDecimal> percents,
		Set<Integer> periods, Set<Integer> versions) {
		if (node == null) {
			return;
		}
		if (node.isObject()) {
			for (Map.Entry<String, JsonNode> entry : node.properties()) {
				String key = entry.getKey();
				JsonNode value = entry.getValue();
				if (key.equals("achievementRate") && value.isNumber()) {
					percents.add(value.decimalValue());
				} else if ((key.equals("periodMonths") || key.equals("monthsToDeadline")) && value.isIntegralNumber()) {
					periods.add(value.intValue());
				} else if ((key.equals("versionNo") || key.equals("no")) && value.isIntegralNumber()) {
					versions.add(value.intValue());
				}
				collectLabeled(value, percents, periods, versions);
			}
		} else if (node.isArray()) {
			node.values().forEach(child -> collectLabeled(child, percents, periods, versions));
		}
	}

}
