package com.mockdata.zipfit.tour.dto;

import com.mockdata.zipfit.tour.entity.TourEnums.EndReason;
import java.time.Instant;

/** TOUR-06 종료된 투어. 녹화한 영상은 녹화 목록(TOUR-08)에서 따로 본다. */
public record TourHistoryResponse(
	Long tourId,
	TourResponse.Visitor visitor,
	TourResponse.TourCandidate candidate,
	Instant startedAt,
	Instant endedAt,
	EndReason endReason
) {
}
