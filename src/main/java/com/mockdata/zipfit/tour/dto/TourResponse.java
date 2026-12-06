package com.mockdata.zipfit.tour.dto;

import com.mockdata.zipfit.tour.entity.TourEnums.ConnectionState;
import com.mockdata.zipfit.tour.entity.TourEnums.EndReason;
import com.mockdata.zipfit.tour.entity.TourEnums.TourRole;
import com.mockdata.zipfit.tour.entity.TourEnums.TourStatus;
import java.time.Instant;
import java.util.List;

/**
 * 투어 상태·참여자 (TOUR-03)
 *
 * @param candidate        볼 후보지 (후보지 없이 시작했으면 null, TOUR-10). 이름은 시작 시점 값이다
 * @param visitorConnected false면 "방문자 연결 끊김"을 표시한다
 * @param participants     지금 참여 중인 사람 (방문자 포함)
 * @param recording        녹화 중인 녹화 (없으면 null, TOUR-07)
 * @param recordingSkipped 저장 공간이 모자라 녹화 없이 진행 중인 투어 (TOUR-07). 화면은 "녹화되지 않아요"를 보여 준다
 */
public record TourResponse(
	Long tourId,
	Long workspaceId,
	Long gameId,
	TourCandidate candidate,
	TourStatus status,
	Visitor visitor,
	boolean visitorConnected,
	List<Participant> participants,
	int participantCount,
	int maxParticipants,
	Instant startedAt,
	Instant endedAt,
	EndReason endReason,
	RecordingResponse recording,
	boolean recordingSkipped
) {

	public record Visitor(Long userId, String nickname) {
	}

	public record TourCandidate(Long candidateId, String name) {
	}

	public record Participant(Long userId, String nickname, TourRole role, ConnectionState connectionState, Instant joinedAt) {
	}
}
