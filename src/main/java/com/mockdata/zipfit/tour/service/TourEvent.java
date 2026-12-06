package com.mockdata.zipfit.tour.service;

import com.mockdata.zipfit.tour.entity.TourEnums.EndReason;

/**
 * 시그널링 방(/ws/signaling?tourId=)에 전할 투어 변경. 트랜잭션이 커밋된 뒤에 전달된다.
 * <ul>
 *   <li>TOUR_ENDED: 모든 참여자에게 알리고 연결을 닫는다 (SIG-05). data: {@link TourEnded}</li>
 *   <li>PARTICIPANT_REMOVED: 그 참여자의 연결을 닫고 나머지에게 PEER_LEFT를 보낸다. data: 회원 ID(Long)</li>
 *   <li>RECORDING_UPDATED: 녹화 요청·동의·시작·종료를 모든 참여자에게 알린다 (TOUR-07). data: RecordingResponse</li>
 *   <li>HOST_HANDOFF_REQUESTED: 넘겨받을 참여자에게만 알린다 (TOUR-11). data: HostHandoffResponse</li>
 *   <li>HOST_HANDOFF_REJECTED: 요청한 호스트에게만 알린다 (TOUR-11). data: HostHandoffResponse</li>
 *   <li>HOST_CHANGED: 호스트가 바뀌었음을 모든 참여자에게 알린다 (TOUR-11). data: {@link HostChanged}</li>
 * </ul>
 */
public record TourEvent(Long tourId, String type, Object data) {

	public static final String TOUR_ENDED = "TOUR_ENDED";
	public static final String PARTICIPANT_REMOVED = "PARTICIPANT_REMOVED";
	public static final String RECORDING_UPDATED = "RECORDING_UPDATED";
	public static final String HOST_HANDOFF_REQUESTED = "HOST_HANDOFF_REQUESTED";
	public static final String HOST_HANDOFF_REJECTED = "HOST_HANDOFF_REJECTED";
	public static final String HOST_CHANGED = "HOST_CHANGED";

	public record TourEnded(Long tourId, EndReason reason) {
	}

	public record HostChanged(Long tourId, Long previousHostUserId, Long hostUserId, String hostNickname) {
	}
}
