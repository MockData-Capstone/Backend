package com.mockdata.zipfit.tour.dto;

import java.time.Instant;

/**
 * TOUR-11 대기 중인 호스트 넘기기 요청. 요청 API 응답이자, 대상에게 보내는 HOST_HANDOFF_REQUESTED와
 * 요청한 호스트에게 보내는 HOST_HANDOFF_REJECTED의 내용이다.
 *
 * @param from      요청한 지금 호스트
 * @param target    넘겨받을 참여자
 * @param expiresAt 이 시각까지 수락하지 않으면 무효다 (요청 뒤 60초)
 */
public record HostHandoffResponse(Long tourId, TourResponse.Visitor from, TourResponse.Visitor target, Instant expiresAt) {
}
