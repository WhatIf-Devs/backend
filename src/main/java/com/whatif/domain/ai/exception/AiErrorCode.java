package com.whatif.domain.ai.exception;

import org.springframework.http.HttpStatus;

import com.whatif.global.response.ResultCode;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** 명세 02·03·04의 AI 에러 코드. 문구는 docs/api-spec.md 그대로 쓴다. */
@Getter
@RequiredArgsConstructor
public enum AiErrorCode implements ResultCode {

	EMPTY_QUESTION(HttpStatus.BAD_REQUEST, "AI400_1", "질문을 입력해 주세요."),
	QUESTION_TOO_LONG(HttpStatus.BAD_REQUEST, "AI400_2", "질문은 200자까지 입력할 수 있어요."),
	INVALID_VERSIONS(HttpStatus.BAD_REQUEST, "AI400_3", "대화 버전 정보가 올바르지 않아요."),
	INVALID_SCENARIO_NAME_REQUEST(HttpStatus.BAD_REQUEST, "AI400_4", "이름 제안 정보가 올바르지 않아요."),
	TOO_MANY_VERSIONS(HttpStatus.UNPROCESSABLE_CONTENT, "AI422_1", "버전이 너무 많아요. 저장하거나 정리해 주세요."),
	TOO_MANY_REQUESTS(HttpStatus.TOO_MANY_REQUESTS, "AI429_1", "잠시 후 다시 물어봐 주세요."),
	AI_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "AI503_1", "일시적인 오류로 요청을 처리하지 못했어요. 다시 한 번 물어봐 주시겠어요?");

	private final HttpStatus httpStatus;
	private final String code;
	private final String message;

}
