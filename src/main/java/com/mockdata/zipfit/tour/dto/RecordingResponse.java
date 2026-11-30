package com.mockdata.zipfit.tour.dto;

import com.mockdata.zipfit.tour.entity.RecordingEnums.ConsentDecision;
import com.mockdata.zipfit.tour.entity.RecordingEnums.RecordingEndReason;
import com.mockdata.zipfit.tour.entity.RecordingEnums.RecordingStatus;
import java.time.Instant;
import java.util.List;

/**
 * 투어 녹화 (TOUR-07~09). 동의 팝업은 purpose·retentionDays를 그대로 보여 준다.
 *
 * @param consents  녹화를 요청할 때 참여 중이던 사람과 녹화 중에 동의하고 들어온 사람의 동의 기록
 * @param expiresAt 이 시각이 지나면 영상과 동의 기록이 자동으로 지워진다
 * @param sizeBytes 영상 크기(바이트)
 */
public record RecordingResponse(
	Long recordingId,
	Long tourId,
	Long workspaceId,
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
	List<Consent> consents
) {

	public record Consent(Long userId, String nickname, ConsentDecision decision, Instant respondedAt) {
	}
}
