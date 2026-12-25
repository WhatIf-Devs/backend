package com.whatif.domain.ai.service.prompt;

/**
 * 작업 하나에 쓰는 시스템 지시문과 출력 스키마 JSON 문자열.
 *
 * @param systemInstruction Gemini 시스템 지시문
 * @param responseSchema    Gemini 출력 스키마 JSON 문자열
 */
public record AiPrompt(String systemInstruction, String responseSchema) {
}
