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
 * @param visitor          시작한 멤버. 호스트를 넘겨도 바뀌지 않는다
 * @param visitorConnected hostConnected와 같다. 호스트 넘기기(TOUR-11) 전에 만든 화면용으로 남긴다
 * @param host             지금 호스트(송출·녹화). 시작할 때는 visitor와 같고, 넘기면 넘겨받은 참여자다 (TOUR-11)
 * @param hostConnected    false면 "호스트 연결 끊김"을 표시한다
 * @param participants     지금 참여 중인 사람 (호스트 포함)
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
	Visitor host,
	boolean hostConnected,
	List<Participant> participants,
	int participantCount,
	int maxParticipants,
	Instant startedAt,
	Instant endedAt,
	EndReason endReason,
	RecordingResponse recording,
	boolean recordingSkipped
) {

	/** 회원 ID와 그때의 닉네임. 시작한 멤버, 지금 호스트, 녹화한 사람에 쓴다. */
	public record Visitor(Long userId, String nickname) {
	}

	public record TourCandidate(Long candidateId, String name) {
	}

	public record Participant(Long userId, String nickname, TourRole role, ConnectionState connectionState, Instant joinedAt) {
	}
}
