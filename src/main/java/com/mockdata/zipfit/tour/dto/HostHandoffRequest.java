package com.mockdata.zipfit.tour.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/**
 * TOUR-11 호스트 넘기기 요청
 *
 * @param targetUserId 넘겨받을 참여자. 지금 연결된 다른 참여자여야 한다 (아니면 409 HOST_HANDOFF_TARGET_UNAVAILABLE)
 */
public record HostHandoffRequest(@NotNull @Positive Long targetUserId) {
}
