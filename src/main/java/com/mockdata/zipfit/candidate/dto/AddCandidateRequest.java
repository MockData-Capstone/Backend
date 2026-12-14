package com.mockdata.zipfit.candidate.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Size;

/**
 * CAND-01 후보지 추가. 추천 위치(recommendationId) 또는 검색한 집 주소(address) 중 하나만 준다.
 *
 * @param recommendationId 후보지로 추가할 추천 위치
 * @param address          LOC-03 주소 검색으로 확인한 주소(도로명·지번 또는 장소 이름, 1~100자)
 */
public record AddCandidateRequest(Long recommendationId, @Size(max = 100) String address) {

	@AssertTrue(message = "recommendationId와 address 중 하나만 입력해야 합니다.")
	public boolean isOneTarget() {
		boolean hasAddress = address != null && !address.isBlank();
		return (recommendationId != null) != hasAddress;
	}
}
