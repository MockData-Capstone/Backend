package com.mockdata.zipfit.tour.dto;

import com.mockdata.zipfit.tour.entity.RecordingEnums.ConsentDecision;
import com.mockdata.zipfit.tour.entity.RecordingEnums.RecordingEndReason;
import com.mockdata.zipfit.tour.entity.RecordingEnums.RecordingStatus;
import java.time.Instant;
import java.util.List;

/**
 * 투어 녹화 (TOUR-07~09). 동의 팝업은 purpose·retentionDays를 그대로 보여 준다.
 *
 * @param candidate 녹화한 집보기에서 본 후보지 (후보지 없이 시작했으면 null). 녹화 목록에 이름을 보여 준다
 * @param recorder  투어를 시작한 사람 (첫 구간 녹화자)
 * @param mimeType  첫 구간의 녹화 형식 (첫 구간을 열기 전에는 null)
 * @param chunkCount 모든 구간의 조각 수
 * @param sizeBytes 모든 구간의 영상 크기(바이트)
 * @param expiresAt 이 시각이 지나면 영상과 동의 기록이 자동으로 지워진다
 * @param consents  투어를 시작한 사람과 녹화 중에 동의하고 들어온 사람의 동의 기록
 * @param segments  구간 목록 (번호 순). 화면은 구간마다 영상 주소를 바꿔 이어 재생한다.
 *                  DB 저장 전에 디스크에 저장한 옛 녹화는 녹화 값으로 만든 0번 구간 하나다
 */
public record RecordingResponse(
	Long recordingId,
	Long tourId,
	Long workspaceId,
	TourResponse.TourCandidate candidate,
	RecordingStatus status,
	TourResponse.Visitor recorder,
	String purpose,
	int retentionDays,
	String mimeType,
	int chunkCount,
	long sizeBytes,
	Instant requestedAt,
	Instant startedAt,
	Instant endedAt,
	RecordingEndReason endReason,
	Instant expiresAt,
	List<Consent> consents,
	List<Segment> segments
) {

	public record Consent(Long userId, String nickname, ConsentDecision decision, Instant respondedAt) {
	}

	/**
	 * 녹화 구간. 한 기기가 이어서 녹화한 부분이고 영상 파일 하나다(TOUR-07).
	 *
	 * @param endedAt 구간 영상이 끝난 시각. 구간이 닫힌 시각과 마지막 조각을 받은 시각 중 이른 쪽 (열려 있으면 null)
	 */
	public record Segment(int segmentNo, TourResponse.Visitor recorder, String mimeType, int chunkCount, long sizeBytes,
		Instant startedAt, Instant endedAt) {
	}
}
