package com.whatif.global.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.web.client.RestClient;

import com.whatif.global.client.gemini.GeminiCall;
import com.whatif.global.client.gemini.GeminiClientException;
import com.whatif.global.client.gemini.GeminiClientException.Reason;
import com.whatif.global.client.gemini.GeminiProperties;
import com.whatif.global.client.gemini.GeminiProperties.Mode;
import com.whatif.global.client.gemini.RestGeminiClient;

import tools.jackson.databind.json.JsonMapper;

/** MockRestServiceServer는 시간 제한을 거치지 않으므로, 실제 소켓으로 GeminiConfig의 설정을 확인한다. */
class GeminiConfigTest {

	private static GeminiProperties properties(String baseUrl, Duration readTimeout) {
		return new GeminiProperties(Mode.REAL, "test-key-not-real", baseUrl, "test-model", "test-model",
			Duration.ofSeconds(3), readTimeout);
	}

	@Test
	@DisplayName("연결 시간 제한을 HttpClient에 건다")
	void connectTimeout() {
		assertThat(GeminiConfig.httpClient(properties("http://localhost", Duration.ofSeconds(20))).connectTimeout())
			.contains(Duration.ofSeconds(3));
	}

	// 읽기 시간 제한이 빠지면 응답 없는 서버를 끝없이 기다리므로, 멈추지 않고 실패하도록 테스트 자체에 제한을 건다
	@Test
	@Timeout(5)
	@DisplayName("응답이 오지 않으면 읽기 시간 제한이 지나 TIMEOUT으로 끝난다")
	void readTimeout() throws Exception {
		// 연결은 받지만(백로그) 아무 응답도 하지 않는 서버
		try (ServerSocket silentServer = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
			String baseUrl = "http://127.0.0.1:" + silentServer.getLocalPort();
			GeminiProperties properties = properties(baseUrl, Duration.ofMillis(300));
			RestClient restClient = new GeminiConfig().geminiRestClient(properties);
			RestGeminiClient client = new RestGeminiClient(restClient, properties, JsonMapper.builder().build());
			GeminiCall call = new GeminiCall("interpret", "test-model", "system", "{}", null, null, null);

			long start = System.nanoTime();
			GeminiClientException e = catchThrowableOfType(GeminiClientException.class, () -> client.generate(call));
			Duration elapsed = Duration.ofNanos(System.nanoTime() - start);

			assertThat(e.getReason()).isEqualTo(Reason.TIMEOUT);
			assertThat(elapsed).isLessThan(Duration.ofSeconds(5));
		}
	}

}
