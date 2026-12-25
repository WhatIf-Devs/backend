package com.whatif.global.client.gemini;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * application.yml의 gemini.* 설정.
 * apiKey는 검증하지 않는다. 키가 없어도 앱은 뜨고, 호출할 때 NO_API_KEY로 실패한다.
 */
@Validated
@ConfigurationProperties("gemini")
public record GeminiProperties(
	@NotNull Mode mode,
	String apiKey,
	@NotBlank String baseUrl,
	@NotBlank String interpretModel,
	@NotBlank String answerModel,
	@NotNull Duration connectTimeout,
	@NotNull Duration readTimeout
) {

	public enum Mode { REAL, FAKE }

	public boolean hasApiKey() {
		return apiKey != null && !apiKey.isBlank();
	}

	// record 기본 toString은 모든 값을 찍는다. 설정 오류 로그에 키가 새지 않게 가린다
	@Override
	public String toString() {
		return "GeminiProperties[mode=" + mode + ", apiKey=" + (hasApiKey() ? "****" : "(없음)")
			+ ", baseUrl=" + baseUrl + ", interpretModel=" + interpretModel + ", answerModel=" + answerModel
			+ ", connectTimeout=" + connectTimeout + ", readTimeout=" + readTimeout + "]";
	}

}
