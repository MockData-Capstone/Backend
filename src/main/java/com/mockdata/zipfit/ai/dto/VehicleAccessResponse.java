package com.mockdata.zipfit.ai.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * POST /api/ai/vehicle-access 응답 (LOC-02)
 *
 * @param reason 판정 근거 (예: "도로 폭 약 3m, 양쪽 주차로 통행 폭 좁음")
 * @param source 데이터 출처 (예: "도로명주소 도로구간", "팀 촬영 이미지")
 * @param widthMeters 큰길에서 후보지까지 가는 길의 가장 좁은 폭(m). 건물 외곽선으로 계산했을 때만 있고, 팀 사진 판정·자료 밖이면 null
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record VehicleAccessResponse(
	VehicleAccess access, String reason, String source, Confidence confidence, Double widthMeters
) {
}
