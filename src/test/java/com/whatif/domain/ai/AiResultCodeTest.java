package com.whatif.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.whatif.domain.ai.controller.AiSuccessCode;
import com.whatif.domain.ai.exception.AiErrorCode;
import com.whatif.global.exception.ResultCodeRegistry;

/** AI 결과 코드가 docs/api-spec.md 02·03·04의 코드·문구와 같은지 확인한다. */
class AiResultCodeTest {

	@Test
	@DisplayName("AI 성공 코드 3개는 명세의 상태·코드·문구와 같다")
	void successCodesMatchSpec() {
		assertThat(AiSuccessCode.values())
			.extracting(AiSuccessCode::getHttpStatus, AiSuccessCode::getCode, AiSuccessCode::getMessage)
			.containsExactly(
				tuple(HttpStatus.OK, "AI200_1", "답변을 만들었습니다."),
				tuple(HttpStatus.OK, "AI200_2", "요약을 만들었습니다."),
				tuple(HttpStatus.OK, "AI200_3", "이름을 제안했습니다."));
	}

	@Test
	@DisplayName("AI 에러 코드 7개는 명세의 상태·코드·문구와 같다")
	void errorCodesMatchSpec() {
		assertThat(AiErrorCode.values())
			.extracting(AiErrorCode::getHttpStatus, AiErrorCode::getCode, AiErrorCode::getMessage)
			.containsExactly(
				tuple(HttpStatus.BAD_REQUEST, "AI400_1", "질문을 입력해 주세요."),
				tuple(HttpStatus.BAD_REQUEST, "AI400_2", "질문은 200자까지 입력할 수 있어요."),
				tuple(HttpStatus.BAD_REQUEST, "AI400_3", "대화 버전 정보가 올바르지 않아요."),
				tuple(HttpStatus.BAD_REQUEST, "AI400_4", "이름 제안 정보가 올바르지 않아요."),
				tuple(HttpStatus.UNPROCESSABLE_CONTENT, "AI422_1", "버전이 너무 많아요. 저장하거나 정리해 주세요."),
				tuple(HttpStatus.TOO_MANY_REQUESTS, "AI429_1", "잠시 후 다시 물어봐 주세요."),
				tuple(HttpStatus.SERVICE_UNAVAILABLE, "AI503_1",
					"일시적인 오류로 요청을 처리하지 못했어요. 다시 한 번 물어봐 주시겠어요?"));
	}

	@Test
	@DisplayName("AI 결과 코드는 다른 결과 코드와 겹치지 않고 코드 문자열로 찾을 수 있다")
	void registryFindsAiCodesWithoutDuplicates() {
		// 같은 코드가 두 번 나오면 생성자에서 예외가 난다 (앱 기동 실패와 같은 조건)
		ResultCodeRegistry registry = new ResultCodeRegistry();

		assertThat(registry.find("AI200_1")).contains(AiSuccessCode.CHAT_ANSWERED);
		assertThat(registry.find("AI400_4")).contains(AiErrorCode.INVALID_SCENARIO_NAME_REQUEST);
		assertThat(registry.find("AI503_1")).contains(AiErrorCode.AI_UNAVAILABLE);
	}

}
