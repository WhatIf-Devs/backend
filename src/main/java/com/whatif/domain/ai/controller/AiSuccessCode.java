package com.whatif.domain.ai.controller;

import org.springframework.http.HttpStatus;

import com.whatif.global.response.ResultCode;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** 명세 02·03·04의 AI 성공 코드. 문구는 docs/api-spec.md 그대로 쓴다. */
@Getter
@RequiredArgsConstructor
public enum AiSuccessCode implements ResultCode {

	CHAT_ANSWERED(HttpStatus.OK, "AI200_1", "답변을 만들었습니다."),
	SUMMARY_CREATED(HttpStatus.OK, "AI200_2", "요약을 만들었습니다."),
	SCENARIO_NAME_SUGGESTED(HttpStatus.OK, "AI200_3", "이름을 제안했습니다.");

	private final HttpStatus httpStatus;
	private final String code;
	private final String message;

}
