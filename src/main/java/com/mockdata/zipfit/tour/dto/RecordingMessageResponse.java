package com.mockdata.zipfit.tour.dto;

import com.mockdata.zipfit.workspace.dto.MemberProfile;
import java.time.Instant;

/**
 * TOUR-08 다시보기 대화. 녹화한 집보기에서 보낸 메시지 1개. 화면은 영상 옆에 시간순으로 띄운다.
 *
 * @param sender   작성자가 탈퇴했으면 null
 * @param content  작성자가 탈퇴했으면 null
 * @param deleted  true면 "탈퇴한 사용자의 메시지입니다"로 표시한다 (AUTH-06)
 * @param offsetMs 녹화 시작부터 보낸 시각까지(밀리초). 음수면 녹화가 시작되기 전에 보낸 메시지다.
 *                 구간이 여러 개여도 녹화 시작 기준으로 이어서 센다
 */
public record RecordingMessageResponse(
	Long messageId,
	MemberProfile sender,
	String content,
	boolean deleted,
	Instant createdAt,
	long offsetMs
) {
}
