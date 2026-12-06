package com.mockdata.zipfit.tour.controller;

import com.mockdata.zipfit.common.dto.ListResponse;
import com.mockdata.zipfit.common.exception.BusinessException;
import com.mockdata.zipfit.common.exception.ErrorCode;
import com.mockdata.zipfit.common.security.CurrentUser;
import com.mockdata.zipfit.tour.dto.RecordingRequests;
import com.mockdata.zipfit.tour.dto.RecordingRequests.ChunkResult;
import com.mockdata.zipfit.tour.dto.RecordingRequests.SegmentResult;
import com.mockdata.zipfit.tour.dto.RecordingRequests.TicketResult;
import com.mockdata.zipfit.tour.dto.RecordingMessageResponse;
import com.mockdata.zipfit.tour.dto.RecordingResponse;
import com.mockdata.zipfit.tour.service.RecordingService;
import com.mockdata.zipfit.tour.service.RecordingService.SegmentVideo;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRange;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * TOUR-07~09 투어 녹화. 녹화는 투어를 시작할 때 서버가 만들고 투어가 끝날 때 끝난다(요청·동의 응답·중지 API 없음).
 * 상태 변화는 시그널링 방에 RECORDING_UPDATED로도 알린다.
 */
@RestController
@RequiredArgsConstructor
public class RecordingController {

	private final RecordingService recordingService;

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

	/** TOUR-08 다시보기 대화 (그룹 멤버). 그 집보기에서 보낸 메시지를 녹화 시작부터 지난 시간과 함께 시간순으로. 끝난 녹화만 본다. */
	@GetMapping("/api/recordings/{recordingId}/messages")
	public ListResponse<RecordingMessageResponse> messages(@CurrentUser Long userId, @PathVariable Long recordingId) {
		return new ListResponse<>(recordingService.getMessages(recordingId, userId));
	}

	/** TOUR-08 재생 티켓 받기 (그룹 멤버). 끝난 녹화만 받는다. */
	@PostMapping("/api/recordings/{recordingId}/tickets")
	@ResponseStatus(HttpStatus.CREATED)
	public TicketResult issueTicket(@CurrentUser Long userId, @PathVariable Long recordingId) {
		return recordingService.issueTicket(recordingId, userId);
	}

	/**
	 * TOUR-08 구간 영상. video 요소가 부르므로 로그인 토큰 대신 재생 티켓(?ticket=)으로 확인한다(SecurityConfig에서 열어 둠).
	 * Range 요청(한 범위)에는 206으로 그 부분만 보내고, 걸치는 조각만 하나씩 복호화해 응답에 바로 이어 쓰며 캐시하지 않는다.
	 */
	@GetMapping("/api/recordings/{recordingId}/segments/{segmentNo}/video")
	public void video(@PathVariable Long recordingId, @PathVariable int segmentNo,
		@RequestParam(required = false) String ticket,
		@RequestHeader(value = HttpHeaders.RANGE, required = false) String range,
		HttpServletResponse response) throws IOException {
		SegmentVideo video = recordingService.openSegmentVideo(recordingId, segmentNo, ticket);
		long total = video.totalBytes();
		long start = 0;
		long end = total - 1;
		if (range != null) {
			long[] bounds = parseRange(range, total);
			start = bounds[0];
			end = bounds[1];
			response.setStatus(HttpStatus.PARTIAL_CONTENT.value());
			response.setHeader(HttpHeaders.CONTENT_RANGE, "bytes %d-%d/%d".formatted(start, end, total));
		}
		response.setContentType(video.mimeType());
		response.setContentLengthLong(end - start + 1);
		response.setHeader(HttpHeaders.ACCEPT_RANGES, "bytes");
		response.setHeader(HttpHeaders.CACHE_CONTROL, CacheControl.noStore().getHeaderValue());
		recordingService.writeRange(video, start, end, response.getOutputStream());
	}

	/** "bytes=시작-끝", "bytes=시작-", "bytes=-끝에서 몇 바이트" 중 한 범위만 받는다. 형식이 틀리거나 범위 밖이면 416. */
	private static long[] parseRange(String header, long total) {
		try {
			List<HttpRange> ranges = HttpRange.parseRanges(header);
			if (ranges.size() == 1) {
				long start = ranges.get(0).getRangeStart(total);
				long end = ranges.get(0).getRangeEnd(total);
				if (start <= end) {
					return new long[] {start, end};
				}
			}
		} catch (IllegalArgumentException e) {
			// 아래에서 416으로 보낸다.
		}
		throw new BusinessException(ErrorCode.RECORDING_RANGE_NOT_SATISFIABLE);
	}

	/** TOUR-09 녹화 삭제 (녹화한 방문자, 동의한 참여자, 호스트) */
	@DeleteMapping("/api/recordings/{recordingId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void delete(@CurrentUser Long userId, @PathVariable Long recordingId) {
		recordingService.delete(recordingId, userId);
	}
}
