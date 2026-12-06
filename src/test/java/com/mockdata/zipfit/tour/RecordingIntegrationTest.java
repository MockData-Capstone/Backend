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
import com.mockdata.zipfit.tour.repository.RecordingSegmentRepository;
import com.mockdata.zipfit.tour.repository.TourRecordingRepository;
import com.mockdata.zipfit.tour.service.RecordingService;
import com.mockdata.zipfit.tour.service.RecordingVault;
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
	JdbcTemplate jdbcTemplate;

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
			.andExpect(jsonPath("$.items[0].sizeBytes").value(11))
			.andExpect(jsonPath("$.items[0].recorder.nickname").value("손님"))
			.andExpect(jsonPath("$.items[0].expiresAt").exists());
		mockMvc.perform(bearer(get(videoPath(recordingId, 0)), third))
			.andExpect(status().isOk())
			.andExpect(header().string("Content-Type", "video/webm"))
			.andExpect(header().string("Cache-Control", "no-store"))
			.andExpect(content().string("helloworld!"));

		String outsider = signupLocal("out@zipfit.com", "password1", "외부인").accessToken();
		mockMvc.perform(bearer(get(videoPath(recordingId, 0)), outsider))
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

		mockMvc.perform(bearer(get(videoPath(recordingId, 0)), third)).andExpect(content().string("abcdef"));
		mockMvc.perform(bearer(get(videoPath(recordingId, 1)), third)).andExpect(content().string("XY"));
		mockMvc.perform(bearer(get(videoPath(recordingId, 2)), third))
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
	@DisplayName("TOUR-08 백업 파일로 되살려 조각 내용이 없는 녹화는 '영상이 없음' 오류를 보낸다")
	void missingChunks() throws Exception {
		Long clip = recordedClip();
		jdbcTemplate.update("delete from recording_chunk where recording_id = ?", clip);

		mockMvc.perform(bearer(get(videoPath(clip, 0)), third))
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

		mockMvc.perform(bearer(get(videoPath(recordingId, 0)), third))
			.andExpect(status().isOk())
			.andExpect(header().string("Content-Type", "video/webm"))
			.andExpect(content().string("oldvideo"));
		mockMvc.perform(bearer(get(videoPath(recordingId, 1)), third)).andExpect(status().isNotFound());

		mockMvc.perform(bearer(delete("/api/recordings/" + recordingId), host)).andExpect(status().isNoContent());
		assertThat(RECORDING_DIR.resolve(storageKey)).doesNotExist();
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

	private ResultActions join(String token) throws Exception {
		return mockMvc.perform(bearer(post("/api/tours/%d/participants".formatted(tourId)), token));
	}

	private void joinWithConsent(String token) throws Exception {
		mockMvc.perform(bearer(post("/api/tours/%d/participants?recordingConsent=true".formatted(tourId)), token))
			.andExpect(status().isCreated());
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
