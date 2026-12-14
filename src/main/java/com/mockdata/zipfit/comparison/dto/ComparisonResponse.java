package com.mockdata.zipfit.comparison.dto;

import com.mockdata.zipfit.candidate.dto.LocationResponse;
import com.mockdata.zipfit.candidate.dto.VoteSummary;
import java.time.Instant;
import java.util.List;

/**
 * 비교표 (CMP-01). 저장하지 않고 요청할 때 최신 후보지·입지 정보·투표로 만든다.
 * 값이 없는 항목(null)은 "정보 없음", estimated가 true인 값은 "추정치"로 표시한다.
 * 일조·소음(LOC-04)은 입지 정보와 같은 값이다. 표에는 등급 위주로 보여 주고 자세한 내용은 입지 정보에서 본다.
 * recommendationId가 null인 줄은 검색한 집 주소로 추가한 후보지다(동 단위 추천 위치와 구분해 표시한다).
 */
public record ComparisonResponse(Instant generatedAt, List<Row> items) {

	public record Row(
		Long candidateId,
		String name,
		Long recommendationId,
		Double latitude,
		Double longitude,
		LocationResponse.Slope slope,
		LocationResponse.Vehicle vehicleAccess,
		LocationResponse.Sunlight sunlight,
		LocationResponse.Noise noise,
		VoteSummary votes,
		boolean locationAnalyzing
	) {
	}
}
