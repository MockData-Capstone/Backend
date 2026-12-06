package com.mockdata.zipfit.tour;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.mockdata.zipfit.common.exception.ErrorCode;
import com.mockdata.zipfit.support.ScenarioTestSupport;
import com.mockdata.zipfit.tour.entity.TourRecording;
import com.mockdata.zipfit.tour.repository.RecordingSegmentRepository;
import com.mockdata.zipfit.tour.repository.TourRecordingRepository;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;

/** TOUR-07 녹화 크기 상한. 운영 값(1건 4GiB, 합계 10GiB) 대신 바이트 단위로 작게 잡아 경계를 확인한다. */
@TestPropertySource(properties = {"recording.max-size=10B", "recording.total-limit=15B"})
class RecordingLimitIntegrationTest extends ScenarioTestSupport {

	@Autowired
	TourRecordingRepository recordingRepository;
	@Autowired
	RecordingSegmentRepository segmentRepository;

	String host;
	String guest;
	String third;
	Long workspaceId;
	Long tourId;
	Long recordingId;

	@BeforeEach
	void setUp() throws Exception {
		host = signupLocal("host@zipfit.com", "password1", "호스트").accessToken();
		workspaceId = createWorkspace(host, "녹화방");
		guest = joinMember(host, workspaceId, "guest@zipfit.com", "손님");
		third = joinMember(host, workspaceId, "third@zipfit.com", "셋째");
	}

	@Test
	@DisplayName("1건 최대 크기를 넘는 조각이 오면 녹화를 끝내 저장하고 409를 보낸다. 투어는 녹화 없이 이어진다")
	void sizeLimit() throws Exception {
		startTour().andExpect(jsonPath("$.tour.recordingSkipped").value(false));
		openSegment();
		upload(0, "12345").andExpect(status().isOk());
		upload(1, "67890").andExpect(status().isOk());
		upload(2, "x")
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value(ErrorCode.RECORDING_TOO_LARGE.name()));

		// 오류를 보내도 녹화 종료는 저장된다(rollback되지 않는다).
		TourRecording recording = recordingRepository.findById(recordingId).orElseThrow();
		assertThat(recording.getStatus().name()).isEqualTo("COMPLETED");
		assertThat(recording.getEndReason().name()).isEqualTo("SIZE_LIMIT");
		assertThat(recording.getSizeBytes()).isEqualTo(10);
		assertThat(segmentRepository.findByRecordingIdAndSegmentNo(recordingId, 0).orElseThrow().getEndedAt()).isNotNull();

		// 녹화가 끝났으므로 동의 없이 들어오고, 녹화 없이 시작한 투어는 아니다.
		mockMvc.perform(bearer(post("/api/tours/%d/participants".formatted(tourId)), third))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.tour.recording").doesNotExist())
			.andExpect(jsonPath("$.tour.recordingSkipped").value(false));
	}

	@Test
	@DisplayName("남아 있는 녹화 합계가 상한 이상이면 새 투어는 녹화 없이 시작하고, 녹화를 지우면 다시 녹화한다")
	void totalLimit() throws Exception {
		Long first = recordTour("0123456789");
		recordTour("abcd");
		// 합계 14 < 15: 녹화한다.
		recordTour("e");

		// 합계 15 ≥ 15: 녹화 없이 시작한다.
		startTour()
			.andExpect(jsonPath("$.tour.recording").doesNotExist())
			.andExpect(jsonPath("$.tour.recordingSkipped").value(true));
		mockMvc.perform(bearer(post("/api/tours/%d/participants".formatted(tourId)), third))
			.andExpect(status().isCreated());
		mockMvc.perform(bearer(get("/api/workspaces/%d/tours/current".formatted(workspaceId)), host))
			.andExpect(jsonPath("$.tour.recordingSkipped").value(true));
		endTour();

		mockMvc.perform(bearer(delete("/api/recordings/" + first), host)).andExpect(status().isNoContent());
		startTour()
			.andExpect(jsonPath("$.tour.recording.status").value("RECORDING"))
			.andExpect(jsonPath("$.tour.recordingSkipped").value(false));
	}

	/** 투어를 시작해 조각 1개를 녹화하고 끝낸다. */
	private Long recordTour(String chunk) throws Exception {
		startTour().andExpect(jsonPath("$.tour.recording.status").value("RECORDING"));
		openSegment();
		upload(0, chunk).andExpect(status().isOk());
		endTour();
		return recordingId;
	}

	private ResultActions startTour() throws Exception {
		ResultActions result = mockMvc.perform(bearer(post("/api/workspaces/%d/tours".formatted(workspaceId)), guest))
			.andExpect(status().isCreated());
		String body = result.andReturn().getResponse().getContentAsString();
		tourId = ((Number) JsonPath.read(body, "$.tour.tourId")).longValue();
		Object id = JsonPath.read(body, "$.tour.recording") == null ? null : JsonPath.read(body, "$.tour.recording.recordingId");
		recordingId = id == null ? null : ((Number) id).longValue();
		return result;
	}

	private void endTour() throws Exception {
		mockMvc.perform(bearer(delete("/api/tours/" + tourId), guest)).andExpect(status().isNoContent());
	}

	private void openSegment() throws Exception {
		mockMvc.perform(json(bearer(post("/api/recordings/%d/segments".formatted(recordingId)), guest),
			"{\"mimeType\":\"video/webm\"}")).andExpect(status().isCreated());
	}

	private ResultActions upload(int seq, String body) throws Exception {
		return mockMvc.perform(bearer(put("/api/recordings/%d/segments/0/chunks/%d".formatted(recordingId, seq)), guest)
			.contentType(MediaType.APPLICATION_OCTET_STREAM)
			.content(body.getBytes(StandardCharsets.UTF_8)));
	}
}
