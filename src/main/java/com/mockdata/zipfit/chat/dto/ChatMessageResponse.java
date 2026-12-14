package com.mockdata.zipfit.chat.dto;

import com.mockdata.zipfit.chat.entity.ChatMessage;
import com.mockdata.zipfit.tour.dto.TourResponse;
import com.mockdata.zipfit.workspace.dto.MemberProfile;
import java.time.Instant;

/**
 * 채팅 메시지. 기록 조회의 항목이자 CHAT_MESSAGE의 data다.
 *
 * @param sender  작성자가 탈퇴했으면 null
 * @param content 작성자가 탈퇴했으면 null
 * @param deleted true면 "탈퇴한 사용자의 메시지입니다"로 표시한다 (AUTH-06)
 * @param tour    집보기 화면에서 보낸 메시지면 그 집보기, 아니면 null. 그룹 대화에서 집보기 메시지를 묶어 접을 때 쓴다
 * @param place   대화에 공유한 집 주소 카드면 그 카드, 아니면 null (작성자가 탈퇴했으면 null)
 */
public record ChatMessageResponse(
	Long messageId,
	Long workspaceId,
	String clientMessageId,
	MemberProfile sender,
	String content,
	boolean deleted,
	Instant createdAt,
	TourTag tour,
	SharedPlaceDto place
) {

	public static ChatMessageResponse of(ChatMessage message, TourTag tour) {
		return new ChatMessageResponse(
			message.getId(),
			message.getWorkspace().getId(),
			message.getClientMessageId(),
			message.getSender() == null ? null : MemberProfile.of(message.getSender()),
			message.getContent(),
			message.isDeleted(),
			message.getCreatedAt(),
			tour,
			message.isDeleted() ? null : SharedPlaceDto.of(message.getPlace())
		);
	}

	/**
	 * 메시지를 보낸 집보기. 묶음 이름("지민 님의 집보기 · 계명대역 북쪽")에 쓴다.
	 *
	 * @param visitor   집보기를 시작한 사람. 호스트를 넘겨도 바뀌지 않는다 (투어 이력이 없으면 null)
	 * @param candidate 볼 후보지 (후보지 없이 시작했거나 투어 이력이 없으면 null)
	 */
	public record TourTag(Long tourId, TourResponse.Visitor visitor, TourResponse.TourCandidate candidate) {
	}
}
