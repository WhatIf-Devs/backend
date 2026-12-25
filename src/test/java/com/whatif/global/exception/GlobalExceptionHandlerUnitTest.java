package com.whatif.global.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;

import com.whatif.global.response.ApiResponse;

/** 실제 요청으로 만들기 어려운 메서드 검증 실패를 직접 넘겨 확인한다. */
class GlobalExceptionHandlerUnitTest {

	private final GlobalExceptionHandler handler = new GlobalExceptionHandler(new ResultCodeRegistry());
	private final ServletWebRequest request = new ServletWebRequest(new MockHttpServletRequest("GET", "/api/v1/test"));

	@Test
	@DisplayName("반환값 검증 실패(500)는 입력 오류로 바꾸지 않고 COMMON500_1로 응답한다")
	void returnValueValidationIsServerError() {
		HandlerMethodValidationException exception = mock(HandlerMethodValidationException.class);

		ResponseEntity<Object> response = handler.handleHandlerMethodValidationException(
			exception, new HttpHeaders(), HttpStatus.INTERNAL_SERVER_ERROR, request);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
		assertThat(((ApiResponse<?>)response.getBody()).code()).isEqualTo("COMMON500_1");
	}

	@Test
	@DisplayName("입력 검증 실패(400)는 기존처럼 검증 코드로 응답한다")
	void inputValidationIsBadRequest() {
		HandlerMethodValidationException exception = mock(HandlerMethodValidationException.class);
		given(exception.getParameterValidationResults()).willReturn(List.of());

		ResponseEntity<Object> response = handler.handleHandlerMethodValidationException(
			exception, new HttpHeaders(), HttpStatus.BAD_REQUEST, request);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(((ApiResponse<?>)response.getBody()).code()).isEqualTo("COMMON400_1");
	}

}
