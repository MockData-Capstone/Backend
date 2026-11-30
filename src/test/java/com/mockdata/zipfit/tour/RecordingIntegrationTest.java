package com.mockdata.zipfit.tour;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.mockdata.zipfit.chat.socket.WorkspaceSessionRegistry;
import com.mockdata.zipfit.common.exception.ErrorCode;
import com.mockdata.zipfit.support.ScenarioTestSupport;
import com.mockdata.zipfit.tour.entity.TourEnums.ConnectionState;
import com.mockdata.zipfit.tour.repository.TourRecordingRepository;
import com.mockdata.zipfit.tour.service.RecordingService;
import com.mockdata.zipfit.tour.service.TourEvent;
import com.mockdata.zipfit.tour.service.TourService;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.ResultActions;

/** TOUR-07~09 투어 녹화 */
@RecordApplicationEvents
class RecordingIntegrationTest extends ScenarioTestSupport {

	private static final Path RECORDING_DIR = Paths.get("build/test-recordings");

	@MockitoSpyBean
	WorkspaceSessionRegistry sessionRegistry;
	@Autowired
	RecordingService recordingService;
	@Autowired
	TourService tourService;
	@Autowired
	TourRecordingRepository recordingRepository;
	@Autowired
	ApplicationEvents events;

	String host;
	String guest;
	String third;
	Long workspaceId;
	Long tourId;

	/** 손님이 방문자로 투어를 시작한 Workspace (셋째는 아직 참여하지 않음) */
	@BeforeEach
	void setUp() throws Exception {
		doReturn(true).when(sessionRegistry).isConnected(anyLong(), anyLong());
		host = signupLocal("host@zipfit.com", "password1", "호스트").accessToken();
		workspaceId = createWorkspace(host, "녹화방");
		guest = joinMember(host, workspaceId, "guest@zipfit.com", "손님");
		third = joinMember(host, workspaceId, "third@zipfit.com", "셋째");
		Long guestId = userIdOf("guest@zipfit.com");
		String game = mockMvc.perform(json(bearer(post("/api/workspaces/%d/minigames".formatted(workspaceId)), host),
				"{\"type\":\"ROCK_PAPER_SCISSORS\",\"participantUserIds\":[%d,%d],\"visitorRule\":\"WINNER\"}"
					.formatted(userIdOf("host@zipfit.com"), guestId)))
			.andReturn().getResponse().getContentAsString();
		Long gameId = ((Number) JsonPath.read(game, "$.gameId")).longValue();
		choose(host, gameId, "ROCK");
		choose(guest, gameId, "PAPER");
		String tour = mockMvc.perform(bearer(post("/api/workspaces/%d/tours".formatted(workspaceId)), guest))
			.andExpect(status().isCreated())
			.andReturn().getResponse().getContentAsString();
		tourId = ((Number) JsonPath.read(tour, "$.tour.tourId")).longValue();
	}

	@Test
	@DisplayName("TOUR-07 방문자만 녹화를 요청하고, 참여자 모두가 동의해야 녹화가 시작된다")
	void consentFlow() throws Exception {
		join(host).andExpect(status().isCreated());
		join(third).andExpect(status().isCreated());

		requestRecording(host)
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value(ErrorCode.ONLY_VISITOR_ALLOWED.name()));
		Long recordingId = idOf(requestRecording(guest)
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.status").value("PENDING_CONSENT"))
			.andExpect(jsonPath("$.purpose").value(RecordingService.PURPOSE))
			.andExpect(jsonPath("$.retentionDays").value(30))
			.andExpect(jsonPath("$.consents.length()").value(3))
			.andExpect(jsonPath("$.consents[0].decision").value("AGREED"))
			.andExpect(jsonPath("$.consents[1].decision").value("PENDING")));
		requestRecording(guest)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value(ErrorCode.RECORDING_ALREADY_ACTIVE.name()));

		consent(host, recordingId, true).andExpect(jsonPath("$.status").value("PENDING_CONSENT"));
		consent(third, recordingId, true)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("RECORDING"))
			.andExpect(jsonPath("$.startedAt").exists());

		mockMvc.perform(bearer(get("/api/workspaces/%d/tours/current".formatted(workspaceId)), host))
			.andExpect(jsonPath("$.tour.recording.recordingId").value(recordingId))
			.andExpect(jsonPath("$.tour.recording.status").value("RECORDING"));
		assertThat(events.stream(TourEvent.class).map(TourEvent::type)).contains(TourEvent.RECORDING_UPDATED);
	}

	@Test
	@DisplayName("TOUR-07 한 명이라도 거절하거나 제한 시간 안에 답하지 않으면 녹화하지 않는다")
	void refuseAndTimeout() throws Exception {
		join(host);
		Long first = idOf(requestRecording(guest));
		consent(host, first, false)
			.andExpect(jsonPath("$.status").value("CANCELLED"))
			.andExpect(jsonPath("$.endReason").value("REFUSED"))
			.andExpect(jsonPath("$.consents[1].decision").value("REFUSED"));

		Long second = idOf(requestRecording(guest).andExpect(status().isCreated()));
		recordingService.cancelUnansweredRequests(Instant.now().plus(Duration.ofMinutes(2)));
		consent(host, second, true)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value(ErrorCode.RECORDING_NOT_ACTIVE.name()));
		assertThat(recordingRepository.findById(second).orElseThrow().getEndReason().name()).isEqualTo("CONSENT_TIMEOUT");
	}

	@Test
	@DisplayName("TOUR-07 동의를 기다리던 참여자가 나가면 남은 사람만으로 시작하고, 녹화 중에 들어오려면 동의해야 한다")
	void joinDuringRecording() throws Exception {
		join(host);
		Long recordingId = idOf(requestRecording(guest));
		mockMvc.perform(bearer(delete("/api/tours/%d/participants/me".formatted(tourId)), host))
			.andExpect(status().isNoContent());
		assertThat(recordingRepository.findById(recordingId).orElseThrow().getStatus().name()).isEqualTo("RECORDING");

		join(third)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value(ErrorCode.RECORDING_CONSENT_REQUIRED.name()));
		mockMvc.perform(bearer(post("/api/tours/%d/participants?recordingConsent=true".formatted(tourId)), third))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.tour.recording.consents[?(@.nickname == '셋째')].decision").value("AGREED"));
		// 이미 동의한 사람은 다시 묻지 않는다.
		join(third).andExpect(status().isCreated());
	}

	@Test
	@DisplayName("TOUR-07 연결이 끊긴 참여자는 기다리지 않고, 그 사람은 다시 참여할 때 동의한다")
	void disconnectedParticipant() throws Exception {
		join(host);
		Long hostId = userIdOf("host@zipfit.com");
		tourService.reportConnectionState(tourId, hostId, ConnectionState.DISCONNECTED);
		Long recordingId = idOf(requestRecording(guest)
			.andExpect(jsonPath("$.status").value("RECORDING"))
			.andExpect(jsonPath("$.consents.length()").value(1)));

		join(host)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value(ErrorCode.RECORDING_CONSENT_REQUIRED.name()));
		mockMvc.perform(bearer(post("/api/tours/%d/participants?recordingConsent=true".formatted(tourId)), host))
			.andExpect(status().isCreated());
		assertThat(recordingRepository.findById(recordingId).orElseThrow().getStatus().name()).isEqualTo("RECORDING");

		// 동의를 기다리던 참여자의 연결이 끊기면 남은 사람만으로 시작한다.
		mockMvc.perform(bearer(post("/api/recordings/%d/stop".formatted(recordingId)), host)).andExpect(status().isOk());
		tourService.reportConnectionState(tourId, hostId, ConnectionState.CONNECTED);
		Long second = idOf(requestRecording(guest).andExpect(jsonPath("$.status").value("PENDING_CONSENT")));
		tourService.reportConnectionState(tourId, hostId, ConnectionState.DISCONNECTED);
		assertThat(recordingRepository.findById(second).orElseThrow().getStatus().name()).isEqualTo("RECORDING");
	}

	@Test
	@DisplayName("TOUR-07·08 방문자가 올린 조각은 암호화해 저장하고, 그룹 멤버에게만 이어 붙여 복호화해 보여 준다")
	void uploadAndPlay() throws Exception {
		Long recordingId = idOf(requestRecording(guest).andExpect(jsonPath("$.status").value("RECORDING")));

		uploadChunk(guest, recordingId, 0, "hello").andExpect(jsonPath("$.chunkCount").value(1));
		uploadChunk(guest, recordingId, 0, "hello").andExpect(jsonPath("$.chunkCount").value(1));
		uploadChunk(guest, recordingId, 2, "later")
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value(ErrorCode.RECORDING_CHUNK_OUT_OF_ORDER.name()));
		uploadChunk(host, recordingId, 1, "world")
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value(ErrorCode.ONLY_RECORDER_ALLOWED.name()));
		uploadChunk(guest, recordingId, 1, "world").andExpect(jsonPath("$.sizeBytes").value(10));

		String storageKey = recordingRepository.findById(recordingId).orElseThrow().getStorageKey();
		byte[] stored = Files.readAllBytes(RECORDING_DIR.resolve(storageKey).resolve("000000.bin"));
		assertThat(new String(stored, StandardCharsets.ISO_8859_1)).doesNotContain("hello");

		// 녹화 중에는 목록에 없고 지울 수도 없다.
		mockMvc.perform(bearer(get("/api/workspaces/%d/recordings".formatted(workspaceId)), third))
			.andExpect(jsonPath("$.items.length()").value(0));
		mockMvc.perform(bearer(delete("/api/recordings/" + recordingId), guest))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value(ErrorCode.RECORDING_IN_PROGRESS.name()));

		mockMvc.perform(bearer(post("/api/recordings/%d/stop".formatted(recordingId)), guest))
			.andExpect(jsonPath("$.status").value("COMPLETED"))
			.andExpect(jsonPath("$.endReason").value("STOPPED"));
		// 멈춘 직후의 마지막 조각은 받는다.
		uploadChunk(guest, recordingId, 2, "!").andExpect(status().isOk());

		mockMvc.perform(bearer(get("/api/workspaces/%d/recordings".formatted(workspaceId)), third))
			.andExpect(jsonPath("$.items.length()").value(1))
			.andExpect(jsonPath("$.items[0].sizeBytes").value(11))
			.andExpect(jsonPath("$.items[0].recorder.nickname").value("손님"))
			.andExpect(jsonPath("$.items[0].expiresAt").exists());
		mockMvc.perform(bearer(get("/api/recordings/%d/video".formatted(recordingId)), third))
			.andExpect(status().isOk())
			.andExpect(header().string("Content-Type", "video/webm"))
			.andExpect(header().string("Cache-Control", "no-store"))
			.andExpect(content().string("helloworld!"));

		String outsider = signupLocal("out@zipfit.com", "password1", "외부인").accessToken();
		mockMvc.perform(bearer(get("/api/recordings/%d/video".formatted(recordingId)), outsider))
			.andExpect(status().isForbidden());
		mockMvc.perform(bearer(get("/api/workspaces/%d/recordings".formatted(workspaceId)), outsider))
			.andExpect(status().isForbidden());
	}

	@Test
	@DisplayName("TOUR-07 투어가 끝나거나 방문자가 화면을 새로 열면 녹화도 끝난다")
	void tourEndFinishesRecording() throws Exception {
		Long first = idOf(requestRecording(guest));
		mockMvc.perform(bearer(post("/api/tours/%d/rejoin".formatted(tourId)), guest)).andExpect(status().isOk());
		assertThat(recordingRepository.findById(first).orElseThrow().getEndReason().name()).isEqualTo("VISITOR_RECONNECTED");

		Long second = idOf(requestRecording(guest));
		mockMvc.perform(bearer(delete("/api/tours/" + tourId), guest)).andExpect(status().isNoContent());
		assertThat(recordingRepository.findById(second).orElseThrow().getEndReason().name()).isEqualTo("TOUR_ENDED");
	}

	@Test
	@DisplayName("TOUR-09 녹화한 방문자·동의한 참여자·호스트만 지우고, 보관 기간이 지나면 파일까지 자동으로 지운다")
	void deleteAndExpire() throws Exception {
		Long first = recordedClip();
		mockMvc.perform(bearer(delete("/api/recordings/" + first), third))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value(ErrorCode.RECORDING_DELETE_FORBIDDEN.name()));
		String firstKey = recordingRepository.findById(first).orElseThrow().getStorageKey();
		mockMvc.perform(bearer(delete("/api/recordings/" + first), host)).andExpect(status().isNoContent());
		assertThat(RECORDING_DIR.resolve(firstKey)).doesNotExist();

		Long second = recordedClip();
		String secondKey = recordingRepository.findById(second).orElseThrow().getStorageKey();
		assertThat(recordingService.deleteExpired(Instant.now().plus(Duration.ofDays(29)))).isZero();
		assertThat(recordingService.deleteExpired(Instant.now().plus(Duration.ofDays(31)))).isEqualTo(1);
		assertThat(recordingRepository.findById(second)).isEmpty();
		assertThat(RECORDING_DIR.resolve(secondKey)).doesNotExist();
	}

	/** 방문자 혼자 녹화해 조각 1개를 올리고 멈춘다. */
	private Long recordedClip() throws Exception {
		Long recordingId = idOf(requestRecording(guest));
		uploadChunk(guest, recordingId, 0, "clip");
		mockMvc.perform(bearer(post("/api/recordings/%d/stop".formatted(recordingId)), guest))
			.andExpect(status().isOk());
		return recordingId;
	}

	private ResultActions requestRecording(String token) throws Exception {
		return mockMvc.perform(json(bearer(post("/api/tours/%d/recordings".formatted(tourId)), token),
			"{\"mimeType\":\"video/webm;codecs=vp8,opus\"}"));
	}

	private ResultActions consent(String token, Long recordingId, boolean agreed) throws Exception {
		return mockMvc.perform(json(bearer(post("/api/recordings/%d/consents".formatted(recordingId)), token),
			"{\"agreed\":%s}".formatted(agreed)));
	}

	private ResultActions uploadChunk(String token, Long recordingId, int seq, String body) throws Exception {
		return mockMvc.perform(bearer(put("/api/recordings/%d/chunks/%d".formatted(recordingId, seq)), token)
			.contentType(MediaType.APPLICATION_OCTET_STREAM)
			.content(body.getBytes(StandardCharsets.UTF_8)));
	}

	private ResultActions join(String token) throws Exception {
		return mockMvc.perform(bearer(post("/api/tours/%d/participants".formatted(tourId)), token));
	}

	private ResultActions choose(String token, Long gameId, String hand) throws Exception {
		return mockMvc.perform(json(bearer(post("/api/minigames/%d/rounds/1/choices".formatted(gameId)), token),
			"{\"choice\":\"%s\"}".formatted(hand)));
	}

	private static Long idOf(ResultActions result) throws Exception {
		return ((Number) JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.recordingId")).longValue();
	}
}
