package com.whatif.global.security;

import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.whatif.support.IntegrationTestSupport;

class SecurityConfigTest extends IntegrationTestSupport {

	@Test
	@DisplayName("허용 목록에 없는 경로를 로그인 없이 호출하면 COMMON401_1로 응답한다")
	void unauthorized() throws Exception {
		mockMvc.perform(get("/api/v1/scenarios"))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.isSuccess").value(false))
			.andExpect(jsonPath("$.code").value("COMMON401_1"))
			.andExpect(jsonPath("$.message").value("로그인이 필요해요."))
			.andExpect(jsonPath("$.result").value(nullValue()));
	}

	// 컨트롤러가 아직 없어서 404가 나온다. 401이 아니면 로그인 검사를 통과했다는 뜻이다.
	// PR E에서 02 컨트롤러가 생기면 /api/v1/ai/chat의 기대값을 바꿔야 할 수 있다.
	@ParameterizedTest
	@ValueSource(strings = {"/api/v1/ai/chat", "/api/v1/ai/summary", "/api/v1/ai/scenario-name"})
	@DisplayName("AI API 경로는 로그인 없이 호출해도 401이 아니다 (컨트롤러가 아직 없어 COMMON404_1)")
	void aiPathsPermitted(String path) throws Exception {
		mockMvc.perform(post(path))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.isSuccess").value(false))
			.andExpect(jsonPath("$.code").value("COMMON404_1"));
	}

}
