package com.mockdata.zipfit.tour.dto;

import jakarta.validation.constraints.Positive;

/**
 * TOUR-01·10 투어 시작. 본문 없이 보내면 볼 후보지 없이 시작한다.
 *
 * @param candidateId 볼 후보지. 같은 Workspace의 후보지여야 한다 (아니면 404 CANDIDATE_NOT_FOUND)
 */
public record StartTourRequest(@Positive Long candidateId) {
}
