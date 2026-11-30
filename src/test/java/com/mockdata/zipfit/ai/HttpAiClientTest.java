package com.mockdata.zipfit.ai;

import static org.assertj.core.api.Assertions.assertThat;

import com.mockdata.zipfit.ai.dto.Confidence;
import com.mockdata.zipfit.ai.dto.VehicleAccess;
import com.mockdata.zipfit.ai.dto.VehicleAccessRequest;
import com.mockdata.zipfit.ai.dto.VehicleAccessResponse;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** AI 서버 응답 읽기 (LOC-02 골목 폭) */
class HttpAiClientTest {

	private HttpServer server;

	@AfterEach
	void stop() {
		if (server != null) {
			server.stop(0);
		}
	}

	@Test
	@DisplayName("차량 진입 응답의 골목 폭을 읽고, 모르는 필드(gapMeters)는 무시한다")
	void vehicleAccessWithAlleyWidth() throws IOException {
		HttpAiClient client = clientReturning("""
			{"access": "IMPOSSIBLE", "reason": "가장 좁은 곳이 약 2.4m", "source": "건물 외곽선",
			 "confidence": "LOW", "widthMeters": 2.4, "gapMeters": 3.4}""");

		VehicleAccessResponse res = client.estimateVehicleAccess(new VehicleAccessRequest(35.85, 128.49));

		assertThat(res.access()).isEqualTo(VehicleAccess.IMPOSSIBLE);
		assertThat(res.confidence()).isEqualTo(Confidence.LOW);
		assertThat(res.widthMeters()).isEqualTo(2.4);
	}

	@Test
	@DisplayName("골목 폭이 없는 응답(팀 사진 판정·자료 밖)이면 widthMeters는 null이다")
	void vehicleAccessWithoutAlleyWidth() throws IOException {
		HttpAiClient client = clientReturning("""
			{"access": "UNKNOWN", "reason": "판단할 자료가 없어요", "source": "팀 촬영 이미지 VLM", "confidence": "LOW"}""");

		VehicleAccessResponse res = client.estimateVehicleAccess(new VehicleAccessRequest(35.85, 128.49));

		assertThat(res.access()).isEqualTo(VehicleAccess.UNKNOWN);
		assertThat(res.widthMeters()).isNull();
	}

	private HttpAiClient clientReturning(String json) throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/api/ai/vehicle-access", exchange -> {
			byte[] body = json.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(200, body.length);
			try (OutputStream out = exchange.getResponseBody()) {
				out.write(body);
			}
		});
		server.start();
		String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
		return new HttpAiClient(baseUrl, Duration.ofSeconds(2), Duration.ofSeconds(2));
	}
}
