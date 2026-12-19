package com.whatif.domain.ai.service.validation;

import java.util.List;

/**
 * 검증 결과. reasons 는 "amount_mismatch:130만원" 처럼 "이유:원문" 또는 "이유" 형식이에요.
 */
public record ValidationResult(boolean passed, List<String> reasons) {

	public ValidationResult {
		reasons = List.copyOf(reasons);
	}

	public static ValidationResult of(List<String> reasons) {
		return new ValidationResult(reasons.isEmpty(), reasons);
	}

}
