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
import com.mockdata.zipfit.tour.repository.RecordingSegmentRepository;
import com.mockdata.zipfit.tour.repository.TourRecordingRepository;
import com.mockdata.zipfit.tour.service.RecordingService;
import com.mockdata.zipfit.tour.service.RecordingTicketService;
import com.mockdata.zipfit.tour.service.RecordingVault;
import com.mockdata.zipfit.tour.service.TourService;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.util.ReflectionTestUtils;

/** TOUR-07~09 투어 녹화 */
class RecordingIntegrationTest extends ScenarioTestSupport {

	private static final Path RECORDING_DIR = Paths.get("build/test-recordings");

	@MockitoSpyBean
	WorkspaceSessionRegistry sessionRegistry;
	@Autowired
	RecordingService recordingService;
	@Autowired
	TourRecordingRepository recordingRepository;
	@Autowired
	RecordingSegmentRepository segmentRepository;
	@Autowired
	RecordingVault vault;
	@Autowired
	RecordingTicketService ticketService;
	@Autowired
	JdbcTemplate jdbcTemplate;
	@Autowired
	TourService tourService;

	String host;
	String guest;
	String third;
	Long workspaceId;
	Long tourId;
	/** 투어를 시작할 때 서버가 만든 녹화 */
	Long recordingId;

	/** 손님이 방문자로 투어를 시작한 Workspace (호스트·셋째는 아직 참여하지 않음) */
	@BeforeEach
	void setUp() throws Exception {
		doReturn(true).when(sessionRegistry).isConnected(anyLong(), anyLong());
		host = signupLocal("host@zipfit.com", "password1", "호스트").accessToken();
		workspaceId = createWorkspace(host, "녹화방");
		guest = joinMember(host, workspaceId, "guest@zipfit.com", "손님");
		third = joinMember(host, workspaceId, "third@zipfit.com", "셋째");
		startTour(guest);
	}

	@Test
	@DisplayName("TOUR-07 투어를 시작하면 녹화가 바로 시작되고, 시작한 사람의 동의가 남으며, 요청·동의 응답·중지 API는 없다")
	void startsWithTour() throws Exception {
		mockMvc.perform(bearer(get("/api/workspaces/%d/tours/current".formatted(workspaceId)), host))
			.andExpect(jsonPath("$.tour.recording.recordingId").value(recordingId))
			.andExpect(jsonPath("$.tour.recording.status").value("RECORDING"))
			.andExpect(jsonPath("$.tour.recording.startedAt").exists())
			.andExpect(jsonPath("$.tour.recording.mimeType").doesNotExist())
			.andExpect(jsonPath("$.tour.recording.recorder.nickname").value("손님"))
			.andExpect(jsonPath("$.tour.recording.purpose").value(RecordingService.PURPOSE))
			.andExpect(jsonPath("$.tour.recording.retentionDays").value(30))
			.andExpect(jsonPath("$.tour.recording.consents.length()").value(1))
			.andExpect(jsonPath("$.tour.recording.consents[0].nickname").value("손님"))
			.andExpect(jsonPath("$.tour.recording.consents[0].decision").value("AGREED"));
		assertThat(jdbcTemplate.queryForObject("select notice_version from recording_consent where recording_id = ?",
			String.class, recordingId)).isEqualTo(RecordingService.NOTICE_VERSION);

		// 첫 구간을 열면 그 형식이 녹화에도 남는다.
		openSegment(guest, recordingId);
		assertThat(recordingRepository.findById(recordingId).orElseThrow().getMimeType())
			.isEqualTo("video/webm;codecs=vp8,opus");

		mockMvc.perform(json(bearer(post("/api/tours/%d/recordings".formatted(tourId)), guest),
			"{\"mimeType\":\"video/webm\"}")).andExpect(status().is4xxClientError());
		mockMvc.perform(json(bearer(post("/api/recordings/%d/consents".formatted(recordingId)), host),
			"{\"agreed\":false}")).andExpect(status().is4xxClientError());
		mockMvc.perform(bearer(post("/api/recordings/%d/stop".formatted(recordingId)), guest))
			.andExpect(status().is4xxClientError());
		assertThat(recordingRepository.findById(recordingId).orElseThrow().getStatus().name()).isEqualTo("RECORDING");
	}

	@Test
	@DisplayName("TOUR-07 녹화 중인 투어에 들어오려면 동의해야 하고, 이미 동의한 사람은 다시 묻지 않는다")
	void joinDuringRecording() throws Exception {
		join(third)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value(ErrorCode.RECORDING_CONSENT_REQUIRED.name()));
		mockMvc.perform(bearer(post("/api/tours/%d/participants?recordingConsent=true".formatted(tourId)), third))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.tour.recording.consents[?(@.nickname == '셋째')].decision").value("AGREED"));
		join(third).andExpect(status().isCreated());

		// 나갔다가 다시 들어와도 이미 동의했으므로 그대로 들어온다.
		mockMvc.perform(bearer(delete("/api/tours/%d/participants/me".formatted(tourId)), third))
			.andExpect(status().isNoContent());
		join(third).andExpect(status().isCreated());
	}

	@Test
	@DisplayName("TOUR-07·08 방문자가 구간을 열고 올린 조각은 암호화해 DB에 저장하고, 그룹 멤버에게만 이어 붙여 복호화해 보여 준다")
	void uploadAndPlay() throws Exception {
		joinWithConsent(host);
		openSegment(host, recordingId)
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value(ErrorCode.ONLY_VISITOR_ALLOWED.name()));
		mockMvc.perform(json(bearer(post("/api/recordings/%d/segments".formatted(recordingId)), guest),
				"{\"mimeType\":\"text/html\"}"))
			.andExpect(status().isBadRequest());
		openSegment(guest, recordingId)
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.segmentNo").value(0));

		uploadChunk(guest, recordingId, 0, 0, "hello").andExpect(jsonPath("$.chunkCount").value(1));
		uploadChunk(guest, recordingId, 0, 0, "hello").andExpect(jsonPath("$.chunkCount").value(1));
		uploadChunk(guest, recordingId, 0, 2, "later")
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value(ErrorCode.RECORDING_CHUNK_OUT_OF_ORDER.name()));
		uploadChunk(host, recordingId, 0, 1, "world")
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value(ErrorCode.ONLY_RECORDER_ALLOWED.name()));
		uploadChunk(guest, recordingId, 1, 0, "world").andExpect(status().isNotFound());
		uploadChunk(guest, recordingId, 0, 1, "world").andExpect(jsonPath("$.sizeBytes").value(10));

		byte[] stored = jdbcTemplate.queryForObject(
			"select data from recording_chunk where recording_id = ? and segment_no = 0 and seq = 0", byte[].class, recordingId);
		assertThat(new String(stored, StandardCharsets.ISO_8859_1)).doesNotContain("hello");

		// 녹화 중에는 목록에 없고 지울 수도 없다.
		mockMvc.perform(bearer(get("/api/workspaces/%d/recordings".formatted(workspaceId)), third))
			.andExpect(jsonPath("$.items.length()").value(0));
		mockMvc.perform(bearer(delete("/api/recordings/" + recordingId), guest))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value(ErrorCode.RECORDING_IN_PROGRESS.name()));

		endTour();
		assertThat(recordingRepository.findById(recordingId).orElseThrow().getEndReason().name()).isEqualTo("TOUR_ENDED");
		// 투어가 끝난 직후의 마지막 조각은 받는다.
		uploadChunk(guest, recordingId, 0, 2, "!").andExpect(status().isOk());

		mockMvc.perform(bearer(get("/api/workspaces/%d/recordings".formatted(workspaceId)), third))
			.andExpect(jsonPath("$.items.length()").value(1))
			.andExpect(jsonPath("$.items[0].status").value("COMPLETED"))
			.andExpect(jsonPath("$.items[0].segments.length()").value(1))
			.andExpect(jsonPath("$.items[0].sizeBytes").value(11))
			.andExpect(jsonPath("$.items[0].recorder.nickname").value("손님"))
			.andExpect(jsonPath("$.items[0].expiresAt").exists());
		video(third, recordingId, 0)
			.andExpect(status().isOk())
			.andExpect(header().string("Content-Type", "video/webm"))
			.andExpect(header().string("Accept-Ranges", "bytes"))
			.andExpect(header().string("Cache-Control", "no-store"))
			.andExpect(content().string("helloworld!"));

		String outsider = signupLocal("out@zipfit.com", "password1", "외부인").accessToken();
		mockMvc.perform(bearer(post(ticketPath(recordingId)), outsider))
			.andExpect(status().isForbidden());
		mockMvc.perform(bearer(get("/api/workspaces/%d/recordings".formatted(workspaceId)), outsider))
			.andExpect(status().isForbidden());
	}

	@Test
	@DisplayName("TOUR-07·08 새 구간을 열면 이전 구간이 닫히고, 닫힌 구간은 2분 동안만 늦은 조각을 받으며, 구간마다 따로 재생한다")
	void segments() throws Exception {
		openSegment(guest, recordingId).andExpect(jsonPath("$.segmentNo").value(0));
		uploadChunk(guest, recordingId, 0, 0, "ab");
		uploadChunk(guest, recordingId, 0, 1, "cd");

		openSegment(guest, recordingId).andExpect(jsonPath("$.segmentNo").value(1));
		assertThat(segmentRepository.findByRecordingIdAndSegmentNo(recordingId, 0).orElseThrow().getEndedAt()).isNotNull();
		assertThat(segmentRepository.findByRecordingIdAndSegmentNo(recordingId, 1).orElseThrow().isOpen()).isTrue();
		uploadChunk(guest, recordingId, 1, 0, "XY").andExpect(jsonPath("$.chunkCount").value(1));

		// 닫힌 구간: 1분 59초 전에 닫혔으면 받고, 2분 1초 전에 닫혔으면 거절한다.
		closeSegmentAgo(recordingId, 0, Duration.ofSeconds(119));
		uploadChunk(guest, recordingId, 0, 2, "ef").andExpect(status().isOk());
		closeSegmentAgo(recordingId, 0, Duration.ofSeconds(121));
		uploadChunk(guest, recordingId, 0, 3, "gh")
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value(ErrorCode.RECORDING_NOT_ACTIVE.name()));

		endTour();
		assertThat(segmentRepository.findByRecordingIdAndSegmentNo(recordingId, 1).orElseThrow().getEndedAt()).isNotNull();
		assertThat(recordingRepository.findById(recordingId).orElseThrow().getSizeBytes()).isEqualTo(8);
		mockMvc.perform(bearer(get("/api/workspaces/%d/recordings".formatted(workspaceId)), third))
			.andExpect(jsonPath("$.items[0].chunkCount").value(4))
			.andExpect(jsonPath("$.items[0].segments.length()").value(2))
			.andExpect(jsonPath("$.items[0].segments[0].segmentNo").value(0))
			.andExpect(jsonPath("$.items[0].segments[0].recorder.nickname").value("손님"))
			.andExpect(jsonPath("$.items[0].segments[0].mimeType").value("video/webm;codecs=vp8,opus"))
			.andExpect(jsonPath("$.items[0].segments[0].chunkCount").value(3))
			.andExpect(jsonPath("$.items[0].segments[0].sizeBytes").value(6))
			.andExpect(jsonPath("$.items[0].segments[0].endedAt").exists())
			.andExpect(jsonPath("$.items[0].segments[1].segmentNo").value(1))
			.andExpect(jsonPath("$.items[0].segments[1].sizeBytes").value(2));

		video(third, recordingId, 0).andExpect(content().string("abcdef"));
		video(third, recordingId, 1).andExpect(content().string("XY"));
	}

	@Test
	@DisplayName("TOUR-08 녹화 목록의 구간 끝 시각은 마지막 조각을 받은 시각이 더 이르면 그 시각이고, 서버의 닫힌 시각은 그대로다")
	void segmentEndsAtLastChunk() throws Exception {
		openSegment(guest, recordingId);
		uploadChunk(guest, recordingId, 0, 0, "ab");
		// 20초 전에 마지막 조각을 받고 그 뒤로는 녹화가 멈춘 경우 (조각을 놓쳤거나 화면을 떠남)
		Instant lastChunk = Instant.parse("2026-12-06T14:00:20.123456Z");
		jdbcTemplate.update("update recording_segment set started_at = ?, last_chunk_at = ? where recording_id = ? and segment_no = 0",
			Timestamp.from(lastChunk.minusSeconds(20)), Timestamp.from(lastChunk), recordingId);
		openSegment(guest, recordingId);
		uploadChunk(guest, recordingId, 1, 0, "cd");
		endTour();

		String body = mockMvc.perform(bearer(get("/api/workspaces/%d/recordings".formatted(workspaceId)), third))
			.andReturn().getResponse().getContentAsString();
		Instant firstEnded = Instant.parse(JsonPath.read(body, "$.items[0].segments[0].endedAt"));
		Instant secondStarted = Instant.parse(JsonPath.read(body, "$.items[0].segments[1].startedAt"));
		Instant secondEnded = Instant.parse(JsonPath.read(body, "$.items[0].segments[1].endedAt"));
		assertThat(firstEnded).isEqualTo(lastChunk);
		assertThat(segmentRepository.findByRecordingIdAndSegmentNo(recordingId, 0).orElseThrow().getEndedAt())
			.isEqualTo(secondStarted);
		assertThat(secondEnded).isAfterOrEqualTo(secondStarted);
		video(third, recordingId, 2)
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value(ErrorCode.RECORDING_NOT_FOUND.name()));
	}

	@Test
	@DisplayName("TOUR-07 방문자가 화면을 새로 열어 다시 들어와도 녹화는 이어지고 새 화면이 다음 구간을 연다. 투어가 끝나면 녹화도 끝난다")
	void rejoinKeepsRecording() throws Exception {
		openSegment(guest, recordingId);
		uploadChunk(guest, recordingId, 0, 0, "first");

		mockMvc.perform(bearer(post("/api/tours/%d/rejoin".formatted(tourId)), guest)).andExpect(status().isOk());
		assertThat(recordingRepository.findById(recordingId).orElseThrow().getStatus().name()).isEqualTo("RECORDING");
		openSegment(guest, recordingId).andExpect(jsonPath("$.segmentNo").value(1));
		uploadChunk(guest, recordingId, 1, 0, "second").andExpect(status().isOk());

		endTour();
		assertThat(recordingRepository.findById(recordingId).orElseThrow().getEndReason().name()).isEqualTo("TOUR_ENDED");
		assertThat(segmentRepository.findByRecordingIdAndSegmentNo(recordingId, 1).orElseThrow().getEndedAt()).isNotNull();
		openSegment(guest, recordingId).andExpect(status().isConflict());
	}

	@Test
	@DisplayName("TOUR-11 호스트를 넘기면 넘긴 사람의 구간이 닫히고(늦은 조각은 받음) 새 호스트 기기가 다음 구간을 녹화해 이어 본다")
	void handoffContinuesRecording() throws Exception {
		joinWithConsent(host);
		Long hostId = userIdOf("host@zipfit.com");
		openSegment(guest, recordingId);
		uploadChunk(guest, recordingId, 0, 0, "ab");

		handOff(guest, hostId, host);
		assertThat(segmentRepository.findByRecordingIdAndSegmentNo(recordingId, 0).orElseThrow().getEndedAt()).isNotNull();
		// 넘긴 사람 기기에 남아 있던 조각은 받고, 넘긴 사람은 새 구간을 열 수 없다.
		uploadChunk(guest, recordingId, 0, 1, "cd").andExpect(status().isOk());
		openSegment(guest, recordingId)
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value(ErrorCode.ONLY_VISITOR_ALLOWED.name()));

		openSegment(host, recordingId).andExpect(jsonPath("$.segmentNo").value(1));
		uploadChunk(host, recordingId, 1, 0, "XY").andExpect(status().isOk());
		uploadChunk(guest, recordingId, 1, 1, "zz")
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value(ErrorCode.ONLY_RECORDER_ALLOWED.name()));

		mockMvc.perform(bearer(delete("/api/tours/" + tourId), host)).andExpect(status().isNoContent());
		mockMvc.perform(bearer(get("/api/workspaces/%d/recordings".formatted(workspaceId)), third))
			.andExpect(jsonPath("$.items[0].recorder.nickname").value("손님"))
			.andExpect(jsonPath("$.items[0].segments[0].recorder.nickname").value("손님"))
			.andExpect(jsonPath("$.items[0].segments[0].sizeBytes").value(4))
			.andExpect(jsonPath("$.items[0].segments[1].recorder.nickname").value("호스트"))
			.andExpect(jsonPath("$.items[0].segments[1].sizeBytes").value(2));
		video(third, recordingId, 0).andExpect(content().string("abcd"));
		video(third, recordingId, 1).andExpect(content().string("XY"));
	}

	@Test
	@DisplayName("TOUR-08 백업 파일로 되살려 조각 내용이 없는 녹화는 '영상이 없음' 오류를 보낸다")
	void missingChunks() throws Exception {
		Long clip = recordedClip();
		jdbcTemplate.update("delete from recording_chunk where recording_id = ?", clip);

		video(third, clip, 0)
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value(ErrorCode.RECORDING_VIDEO_MISSING.name()));
	}

	@Test
	@DisplayName("TOUR-08 DB 저장 전에 디스크에 저장한 옛 녹화(구간 없음)는 0번 구간으로 디스크에서 읽고, 지우면 파일도 지운다")
	void legacyDiskRecording() throws Exception {
		endTour();
		String storageKey = recordingRepository.findById(recordingId).orElseThrow().getStorageKey();
		// 옛 형식: {recording.dir}/{storageKey}/{순번 6자리}.bin = [IV 12바이트][암호문+태그], AAD = storageKey:순번
		writeLegacyChunk(storageKey, 0, "old");
		writeLegacyChunk(storageKey, 1, "video");
		jdbcTemplate.update("update tour_recording set mime_type = 'video/webm;codecs=vp8', chunk_count = 2, size_bytes = 8"
			+ " where id = ?", recordingId);

		mockMvc.perform(bearer(get("/api/workspaces/%d/recordings".formatted(workspaceId)), third))
			.andExpect(jsonPath("$.items[0].segments.length()").value(1))
			.andExpect(jsonPath("$.items[0].segments[0].segmentNo").value(0))
			.andExpect(jsonPath("$.items[0].segments[0].chunkCount").value(2))
			.andExpect(jsonPath("$.items[0].segments[0].sizeBytes").value(8));
		video(third, recordingId, 0)
			.andExpect(status().isOk())
			.andExpect(header().string("Content-Type", "video/webm"))
			.andExpect(content().string("oldvideo"));
		video(third, recordingId, 1).andExpect(status().isNotFound());

		mockMvc.perform(bearer(delete("/api/recordings/" + recordingId), host)).andExpect(status().isNoContent());
		assertThat(RECORDING_DIR.resolve(storageKey)).doesNotExist();
	}

	@Test
	@DisplayName("TOUR-08 Range 요청에는 206으로 조각 경계를 넘는 부분만 보내고, 형식이 틀리거나 범위 밖이면 416이다")
	void rangeRequests() throws Exception {
		openSegment(guest, recordingId);
		uploadChunk(guest, recordingId, 0, 0, "hello");
		uploadChunk(guest, recordingId, 0, 1, "world!");
		endTour();
		String ticket = ticket(third, recordingId);

		// 같은 티켓을 여러 번 쓴다(video 요소는 재생·탐색 때 Range 요청을 여러 번 보낸다).
		rangeOf(recordingId, ticket, "bytes=3-7")
			.andExpect(status().isPartialContent())
			.andExpect(header().string("Content-Range", "bytes 3-7/11"))
			.andExpect(header().string("Content-Length", "5"))
			.andExpect(content().string("lowor"));
		rangeOf(recordingId, ticket, "bytes=6-")
			.andExpect(header().string("Content-Range", "bytes 6-10/11"))
			.andExpect(content().string("orld!"));
		rangeOf(recordingId, ticket, "bytes=-4")
			.andExpect(header().string("Content-Range", "bytes 7-10/11"))
			.andExpect(content().string("rld!"));
		rangeOf(recordingId, ticket, "bytes=0-100")
			.andExpect(header().string("Content-Range", "bytes 0-10/11"))
			.andExpect(content().string("helloworld!"));
		rangeOf(recordingId, ticket, "bytes=4-4").andExpect(content().string("o"));

		for (String invalid : new String[] {"bytes=11-", "bytes=0-1,3-4", "bytes=abc", "items=0-1", "bytes=5-2"}) {
			rangeOf(recordingId, ticket, invalid)
				.andExpect(status().isRequestedRangeNotSatisfiable())
				.andExpect(jsonPath("$.code").value(ErrorCode.RECORDING_RANGE_NOT_SATISFIABLE.name()));
		}
	}

	@Test
	@DisplayName("TOUR-08 재생 티켓은 그 녹화에만 30분 동안 쓰고, 끝나지 않은 녹화에는 주지 않으며, 그룹을 나가면 막힌다")
	void tickets() throws Exception {
		mockMvc.perform(bearer(post(ticketPath(recordingId)), guest))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value(ErrorCode.RECORDING_NOT_FOUND.name()));
		Long first = recordedClip();
		startTour(guest);
		Long second = recordedClip();
		String ticket = ticket(third, first);

		mockMvc.perform(get(videoPath(first, 0)).param("ticket", ticket)).andExpect(content().string("clip"));
		for (RequestBuilder request : new RequestBuilder[] {
			get(videoPath(second, 0)).param("ticket", ticket),
			get(videoPath(first, 0)),
			get(videoPath(first, 0)).param("ticket", "wrong"),
			bearer(get(videoPath(first, 0)), third)}) {
			mockMvc.perform(request)
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value(ErrorCode.RECORDING_TICKET_INVALID.name()));
		}

		Long thirdId = userIdOf("third@zipfit.com");
		String expired = ticketService.issue(first, thirdId, Instant.now().minus(Duration.ofMinutes(30))).ticket();
		String almost = ticketService.issue(first, thirdId, Instant.now().minus(Duration.ofMinutes(29))).ticket();
		mockMvc.perform(get(videoPath(first, 0)).param("ticket", expired)).andExpect(status().isUnauthorized());
		mockMvc.perform(get(videoPath(first, 0)).param("ticket", almost)).andExpect(status().isOk());

		mockMvc.perform(bearer(delete("/api/workspaces/%d/members/me".formatted(workspaceId)), third))
			.andExpect(status().isNoContent());
		mockMvc.perform(get(videoPath(first, 0)).param("ticket", ticket)).andExpect(status().isForbidden());
	}

	@Test
	@DisplayName("TOUR-09 녹화한 방문자·동의한 참여자·호스트만 지우고, 보관 기간이 지나면 조각까지 자동으로 지운다")
	void deleteAndExpire() throws Exception {
		Long first = recordedClip();
		mockMvc.perform(bearer(delete("/api/recordings/" + first), third))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value(ErrorCode.RECORDING_DELETE_FORBIDDEN.name()));
		assertThat(rowsOf(first)).isEqualTo(3);
		mockMvc.perform(bearer(delete("/api/recordings/" + first), host)).andExpect(status().isNoContent());
		assertThat(rowsOf(first)).isZero();

		startTour(guest);
		Long second = recordedClip();
		assertThat(recordingService.deleteExpired(Instant.now().plus(Duration.ofDays(29)))).isZero();
		assertThat(recordingService.deleteExpired(Instant.now().plus(Duration.ofDays(31)))).isEqualTo(1);
		assertThat(recordingRepository.findById(second)).isEmpty();
		assertThat(rowsOf(second)).isZero();
	}

	@Test
	@DisplayName("AUTH-06 탈퇴하면 그 회원이 첫 구간을 녹화했거나 한 구간이라도 녹화한 녹화를 지운다")
	void withdrawalDeletesRecordings() throws Exception {
		Long first = recordedClip();
		startTour(guest);
		Long second = recordingId;
		// 호스트를 넘겨받은 셋째가 녹화한 구간이 있는 경우 (TOUR-11)
		joinWithConsent(third);
		openSegment(guest, second);
		uploadChunk(guest, second, 0, 0, "clip");
		handOff(guest, userIdOf("third@zipfit.com"), third);
		openSegment(third, second);
		uploadChunk(third, second, 1, 0, "clip");
		mockMvc.perform(bearer(delete("/api/tours/" + tourId), third)).andExpect(status().isNoContent());

		// 조각은 탈퇴 응답 뒤 백그라운드에서 지운다.
		mockMvc.perform(bearer(delete("/api/users/me"), third)).andExpect(status().isNoContent());
		awaitPurged(second);
		assertThat(recordingRepository.findById(second)).isEmpty();
		assertThat(rowsOf(second)).isZero();
		assertThat(recordingRepository.findById(first)).isPresent();

		mockMvc.perform(bearer(delete("/api/users/me"), guest)).andExpect(status().isNoContent());
		awaitPurged(first);
		assertThat(recordingRepository.findById(first)).isEmpty();
		assertThat(rowsOf(first)).isZero();
	}

	@Test
	@DisplayName("AUTH-06 지울 녹화(DELETING)는 목록·재생에서 바로 빠지고, 정리하면 조각까지 지운다. 녹화자가 지워져도 남아 있을 수 있다")
	void deletingRecordingHiddenThenPurged() throws Exception {
		Long clip = recordedClip();
		jdbcTemplate.update("update tour_recording set status = 'DELETING', recorder_user_id = null where id = ?", clip);
		jdbcTemplate.update("update recording_segment set recorder_user_id = null where recording_id = ?", clip);

		mockMvc.perform(bearer(get("/api/workspaces/%d/recordings".formatted(workspaceId)), third))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items.length()").value(0));
		video(third, clip, 0).andExpect(status().isNotFound());
		mockMvc.perform(bearer(delete("/api/recordings/" + clip), host))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value(ErrorCode.RECORDING_NOT_FOUND.name()));

		assertThat(recordingService.purgeDeleting()).isEqualTo(1);
		assertThat(recordingRepository.findById(clip)).isEmpty();
		assertThat(rowsOf(clip)).isZero();
		assertThat(recordingService.purgeDeleting()).isZero();
	}

	@Test
	@DisplayName("TOUR-08 다시보기 대화: 그 집보기에서 보낸 메시지만 녹화 시작부터 지난 시간과 함께 시간순으로, 끝난 녹화를 그룹 멤버만 본다")
	void recordingMessages() throws Exception {
		Long guestId = userIdOf("guest@zipfit.com");
		Long thirdId = userIdOf("third@zipfit.com");
		joinWithConsent(third);
		chatService.send(workspaceId, guestId, "t-1", "현관 보여줄게", tourId);
		chatService.send(workspaceId, userIdOf("host@zipfit.com"), "g-1", "잘 다녀와");
		chatService.send(workspaceId, thirdId, "t-2", "창문 열어 봐", tourId);
		String messagesPath = "/api/recordings/%d/messages".formatted(recordingId);
		// 끝나지 않은 녹화의 대화는 볼 수 없다.
		mockMvc.perform(bearer(get(messagesPath), host)).andExpect(status().isNotFound());

		// 보낸 시각을 녹화 시작 기준 90초 뒤, 5초 전으로 정해 지난 시간을 확인한다.
		Instant startedAt = recordingRepository.findById(recordingId).orElseThrow().getStartedAt();
		setSentAt("t-1", startedAt.plusSeconds(90));
		setSentAt("t-2", startedAt.minusSeconds(5));
		recordedClip();

		mockMvc.perform(bearer(get(messagesPath), host))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items.length()").value(2))
			.andExpect(jsonPath("$.items[0].content").value("현관 보여줄게"))
			.andExpect(jsonPath("$.items[0].sender.nickname").value("손님"))
			.andExpect(jsonPath("$.items[0].offsetMs").value(90_000))
			.andExpect(jsonPath("$.items[1].content").value("창문 열어 봐"))
			.andExpect(jsonPath("$.items[1].offsetMs").value(-5_000))
			.andExpect(jsonPath("$.items[1].deleted").value(false));
		String outsider = signupLocal("out@zipfit.com", "password1", "외부인").accessToken();
		mockMvc.perform(bearer(get(messagesPath), outsider)).andExpect(status().isForbidden());
		mockMvc.perform(bearer(get("/api/recordings/999999/messages"), host)).andExpect(status().isNotFound());

		// 탈퇴한 회원의 메시지는 내용 없이 deleted로 남는다.
		mockMvc.perform(bearer(delete("/api/users/me"), third)).andExpect(status().isNoContent());
		mockMvc.perform(bearer(get(messagesPath), host))
			.andExpect(jsonPath("$.items[1].deleted").value(true))
			.andExpect(jsonPath("$.items[1].content").doesNotExist())
			.andExpect(jsonPath("$.items[1].sender").doesNotExist());
	}

	@Test
	@DisplayName("TOUR-08 녹화 목록과 진행 중 녹화에 본 후보지(투어를 시작할 때 저장한 이름)를 담고, 후보지 없이 시작했으면 비운다")
	void recordingCandidate() throws Exception {
		Long withoutCandidate = recordedClip();
		startTour(guest);
		// 투어 시작 때 저장하는 후보지 ID·이름 칸을 직접 채운다(후보지 선택 시작은 TourChatIntegrationTest에서 확인).
		jdbcTemplate.update("update tour_session set candidate_id = 77, candidate_name = '계명대역 북쪽' where id = ?", tourId);
		mockMvc.perform(bearer(get("/api/workspaces/%d/tours/current".formatted(workspaceId)), host))
			.andExpect(jsonPath("$.tour.recording.candidate.candidateId").value(77))
			.andExpect(jsonPath("$.tour.recording.candidate.name").value("계명대역 북쪽"));
		Long withCandidate = recordedClip();

		mockMvc.perform(bearer(get("/api/workspaces/%d/recordings".formatted(workspaceId)), third))
			.andExpect(jsonPath("$.items.length()").value(2))
			.andExpect(jsonPath("$.items[0].recordingId").value(withCandidate))
			.andExpect(jsonPath("$.items[0].candidate.name").value("계명대역 북쪽"))
			.andExpect(jsonPath("$.items[1].recordingId").value(withoutCandidate))
			.andExpect(jsonPath("$.items[1].candidate").doesNotExist());
	}

	private void setSentAt(String clientMessageId, Instant at) {
		jdbcTemplate.update("update chat_message set created_at = ? where client_message_id = ?", Timestamp.from(at),
			clientMessageId);
	}

	/** 투어를 시작하고 서버가 만든 녹화 ID를 기억한다. */
	private void startTour(String token) throws Exception {
		String tour = mockMvc.perform(bearer(post("/api/workspaces/%d/tours".formatted(workspaceId)), token))
			.andExpect(status().isCreated())
			.andReturn().getResponse().getContentAsString();
		tourId = ((Number) JsonPath.read(tour, "$.tour.tourId")).longValue();
		recordingId = ((Number) JsonPath.read(tour, "$.tour.recording.recordingId")).longValue();
	}

	private void endTour() throws Exception {
		mockMvc.perform(bearer(delete("/api/tours/" + tourId), guest)).andExpect(status().isNoContent());
	}

	/** 지금 투어의 녹화에 조각 1개를 올리고 투어를 끝낸다. */
	private Long recordedClip() throws Exception {
		openSegment(guest, recordingId);
		uploadChunk(guest, recordingId, 0, 0, "clip");
		endTour();
		return recordingId;
	}

	/** 탈퇴 뒤 백그라운드 삭제가 끝날 때까지 기다린다(최대 10초). */
	private void awaitPurged(Long id) throws InterruptedException {
		for (int i = 0; i < 100 && (recordingRepository.findById(id).isPresent() || rowsOf(id) > 0); i++) {
			Thread.sleep(100);
		}
	}

	/** 녹화 1건의 조각·구간·동의 기록 행 수 */
	private int rowsOf(Long id) {
		return jdbcTemplate.queryForObject("""
			select (select count(*) from recording_chunk where recording_id = ?)
			     + (select count(*) from recording_segment where recording_id = ?)
			     + (select count(*) from recording_consent where recording_id = ?)""",
			Integer.class, id, id, id);
	}

	private ResultActions openSegment(String token, Long id) throws Exception {
		return mockMvc.perform(json(bearer(post("/api/recordings/%d/segments".formatted(id)), token),
			"{\"mimeType\":\"video/webm;codecs=vp8,opus\"}"));
	}

	private ResultActions uploadChunk(String token, Long id, int segmentNo, int seq, String body) throws Exception {
		return mockMvc.perform(bearer(put("/api/recordings/%d/segments/%d/chunks/%d".formatted(id, segmentNo, seq)), token)
			.contentType(MediaType.APPLICATION_OCTET_STREAM)
			.content(body.getBytes(StandardCharsets.UTF_8)));
	}

	private static String videoPath(Long id, int segmentNo) {
		return "/api/recordings/%d/segments/%d/video".formatted(id, segmentNo);
	}

	private static String ticketPath(Long id) {
		return "/api/recordings/%d/tickets".formatted(id);
	}

	private String ticket(String token, Long id) throws Exception {
		String body = mockMvc.perform(bearer(post(ticketPath(id)), token))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.expiresAt").exists())
			.andReturn().getResponse().getContentAsString();
		return JsonPath.read(body, "$.ticket");
	}

	/** 재생 티켓을 받아 로그인 토큰 없이 구간 영상을 요청한다(video 요소처럼). 티켓을 못 받으면 그 응답을 돌려준다. */
	private ResultActions video(String token, Long id, int segmentNo) throws Exception {
		ResultActions issued = mockMvc.perform(bearer(post(ticketPath(id)), token));
		if (issued.andReturn().getResponse().getStatus() != 201) {
			return issued;
		}
		String ticket = JsonPath.read(issued.andReturn().getResponse().getContentAsString(), "$.ticket");
		return mockMvc.perform(get(videoPath(id, segmentNo)).param("ticket", ticket));
	}

	private ResultActions rangeOf(Long id, String ticket, String range) throws Exception {
		return mockMvc.perform(get(videoPath(id, 0)).param("ticket", ticket).header("Range", range));
	}

	private ResultActions join(String token) throws Exception {
		return mockMvc.perform(bearer(post("/api/tours/%d/participants".formatted(tourId)), token));
	}

	private void joinWithConsent(String token) throws Exception {
		mockMvc.perform(bearer(post("/api/tours/%d/participants?recordingConsent=true".formatted(tourId)), token))
			.andExpect(status().isCreated());
	}

	/** 지금 호스트(from)가 참여자(target)에게 호스트를 넘기고 target이 수락한다 (TOUR-11). 대상은 연결된 상태여야 한다. */
	private void handOff(String from, Long targetUserId, String target) throws Exception {
		tourService.reportConnectionState(tourId, targetUserId, ConnectionState.CONNECTED);
		mockMvc.perform(json(bearer(post("/api/tours/%d/host-handoff".formatted(tourId)), from),
			"{\"targetUserId\":%d}".formatted(targetUserId))).andExpect(status().isCreated());
		mockMvc.perform(bearer(post("/api/tours/%d/host-handoff/accept".formatted(tourId)), target))
			.andExpect(status().isOk());
	}

	private void closeSegmentAgo(Long id, int segmentNo, Duration ago) {
		jdbcTemplate.update("update recording_segment set ended_at = ? where recording_id = ? and segment_no = ?",
			Timestamp.from(Instant.now().minus(ago)), id, segmentNo);
	}

	/** RecordingVault 코드를 쓰지 않고 옛 디스크 형식대로 직접 암호화해 쓴다(형식이 맞는지 따로 확인하려고). */
	private void writeLegacyChunk(String storageKey, int seq, String plain) throws Exception {
		SecretKey key = (SecretKey) ReflectionTestUtils.getField(vault, "key");
		byte[] iv = new byte[12];
		new SecureRandom().nextBytes(iv);
		Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
		cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));
		cipher.updateAAD((storageKey + ":" + seq).getBytes(StandardCharsets.UTF_8));
		byte[] encrypted = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
		Path file = RECORDING_DIR.resolve(storageKey).resolve("%06d.bin".formatted(seq));
		Files.createDirectories(file.getParent());
		Files.write(file, ByteBuffer.allocate(iv.length + encrypted.length).put(iv).put(encrypted).array());
	}
}
