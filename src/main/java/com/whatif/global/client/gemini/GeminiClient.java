package com.whatif.global.client.gemini;

/** Gemini 호출. 실제 구현(RestGeminiClient)과 키 없이 쓰는 가짜 구현이 이 모양을 따른다. */
public interface GeminiClient {

	/**
	 * 모델이 낸 JSON 문자열을 돌려준다. 생각(thought) 부분은 빠져 있다.
	 *
	 * @throws GeminiClientException 키 없음, 시간 초과, HTTP 오류, 빈 응답, JSON이 아닌 응답
	 */
	String generate(GeminiCall call);

}
