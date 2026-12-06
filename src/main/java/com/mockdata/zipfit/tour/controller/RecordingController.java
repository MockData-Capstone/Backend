package com.mockdata.zipfit.tour.controller;

import com.mockdata.zipfit.common.dto.ListResponse;
import com.mockdata.zipfit.common.security.CurrentUser;
import com.mockdata.zipfit.tour.dto.RecordingRequests;
import com.mockdata.zipfit.tour.dto.RecordingRequests.ChunkResult;
import com.mockdata.zipfit.tour.dto.RecordingRequests.SegmentResult;
import com.mockdata.zipfit.tour.dto.RecordingResponse;
import com.mockdata.zipfit.tour.service.RecordingService;
import com.mockdata.zipfit.tour.service.RecordingService.SegmentVideo;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.io.IOException;
import java.io.InputStream;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** TOUR-07~09 투어 녹화. 상태 변화는 시그널링 방에 RECORDING_UPDATED로도 알린다. */
@RestController
@RequiredArgsConstructor
public class RecordingController {

	private final RecordingService recordingService;

	/** TOUR-07 녹화 요청 (방문자). 참여자 모두에게 동의를 묻는다. */
	@PostMapping("/api/tours/{tourId}/recordings")
	@ResponseStatus(HttpStatus.CREATED)
	public RecordingResponse request(@CurrentUser Long userId, @PathVariable Long tourId,
		@Valid @RequestBody RecordingRequests.Start request) {
		return recordingService.request(tourId, userId, request.mimeType());
	}

	/** TOUR-07 녹화 동의·거절 (참여자). 녹화 중에 거절하면 녹화가 멈춘다. */
	@PostMapping("/api/recordings/{recordingId}/consents")
	public RecordingResponse respond(@CurrentUser Long userId, @PathVariable Long recordingId,
		@Valid @RequestBody RecordingRequests.Consent request) {
		return recordingService.respond(recordingId, userId, request.agreed());
	}

	/** TOUR-07 녹화 멈춤 (참여자 누구나) */
	@PostMapping("/api/recordings/{recordingId}/stop")
	public RecordingResponse stop(@CurrentUser Long userId, @PathVariable Long recordingId) {
		return recordingService.stop(recordingId, userId);
	}

	/** TOUR-07 녹화 구간 열기 (방문자 화면이 녹화를 시작할 때). 열려 있던 구간은 닫힌다. */
	@PostMapping("/api/recordings/{recordingId}/segments")
	@ResponseStatus(HttpStatus.CREATED)
	public SegmentResult openSegment(@CurrentUser Long userId, @PathVariable Long recordingId,
		@Valid @RequestBody RecordingRequests.OpenSegment request) {
		return recordingService.openSegment(recordingId, userId, request.mimeType());
	}

	/** TOUR-07 녹화 조각 올리기 (그 구간을 녹화하는 사람). 본문은 MediaRecorder 조각 그대로(application/octet-stream). */
	@PutMapping(value = "/api/recordings/{recordingId}/segments/{segmentNo}/chunks/{seq}",
		consumes = MediaType.APPLICATION_OCTET_STREAM_VALUE)
	public ChunkResult appendChunk(@CurrentUser Long userId, @PathVariable Long recordingId, @PathVariable int segmentNo,
		@PathVariable int seq, InputStream body) throws IOException {
		return recordingService.appendChunk(recordingId, segmentNo, userId, seq, body);
	}

	/** TOUR-08 다시 볼 수 있는 녹화 목록 (그룹 멤버) */
	@GetMapping("/api/workspaces/{workspaceId}/recordings")
	public ListResponse<RecordingResponse> list(@CurrentUser Long userId, @PathVariable Long workspaceId) {
		return new ListResponse<>(recordingService.list(workspaceId, userId));
	}

	/**
	 * TOUR-08 구간 영상 (그룹 멤버). 저장된 조각을 하나씩 복호화해 응답에 바로 이어 쓰고 캐시하지 않는다.
	 * 비동기 응답(StreamingResponseBody)은 보안 필터를 다시 거쳐 토큰 인증이 빠지므로 요청 스레드에서 쓴다.
	 */
	@GetMapping("/api/recordings/{recordingId}/segments/{segmentNo}/video")
	public void video(@CurrentUser Long userId, @PathVariable Long recordingId, @PathVariable int segmentNo,
		HttpServletResponse response) throws IOException {
		SegmentVideo video = recordingService.openSegmentVideo(recordingId, segmentNo, userId);
		response.setContentType(video.mimeType());
		response.setContentLengthLong(video.totalBytes());
		response.setHeader(HttpHeaders.CACHE_CONTROL, CacheControl.noStore().getHeaderValue());
		recordingService.writeRange(video, 0, video.totalBytes() - 1, response.getOutputStream());
	}

	/** TOUR-09 녹화 삭제 (녹화한 방문자, 동의한 참여자, 호스트) */
	@DeleteMapping("/api/recordings/{recordingId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void delete(@CurrentUser Long userId, @PathVariable Long recordingId) {
		recordingService.delete(recordingId, userId);
	}
}
