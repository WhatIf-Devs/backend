package com.whatif.global.config;

import java.net.http.HttpClient;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import com.whatif.global.client.gemini.GeminiProperties;

/**
 * Gemini 전용 RestClient. 연결 시간 제한은 HttpClient에, 읽기 시간 제한(응답을 기다리는 시간)은 요청마다 건다.
 * 다른 외부 호출과 섞이지 않게 이름(geminiRestClient)으로 주입받는다.
 */
@Configuration
public class GeminiConfig {

	public static final String GEMINI_REST_CLIENT = "geminiRestClient";

	@Bean(GEMINI_REST_CLIENT)
	public RestClient geminiRestClient(GeminiProperties properties) {
		JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient(properties));
		requestFactory.setReadTimeout(properties.readTimeout());
		return RestClient.builder()
			.baseUrl(properties.baseUrl())
			.requestFactory(requestFactory)
			.build();
	}

	static HttpClient httpClient(GeminiProperties properties) {
		return HttpClient.newBuilder()
			.connectTimeout(properties.connectTimeout())
			.build();
	}

}
