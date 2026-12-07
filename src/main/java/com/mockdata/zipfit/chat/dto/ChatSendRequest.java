package com.mockdata.zipfit.chat.dto;

/**
 * CHAT_SEND의 data. clientMessageId는 클라이언트가 만든 고유 값(예: UUID)이다.
 *
 * @param tourId 집보기 화면에서 보내면 그 투어 ID. 그룹 화면에서 보내면 생략한다
 */
public record ChatSendRequest(String clientMessageId, String content, Long tourId) {
}
