package com.mockdata.zipfit.recommendation.dto;

import com.mockdata.zipfit.ai.dto.ExtractedConditions;
import com.mockdata.zipfit.recommendation.entity.AnalysisFailure;
import com.mockdata.zipfit.recommendation.entity.AnalysisStatus;
import java.time.Instant;

/**
 * 분석 상태 (REC-01·02)
 *
 * @param failure        실패했을 때만 있다
 * @param failureMessage 화면에 보여줄 실패 안내
 * @param conditions     대화에서 추출한 조건. 분석 중이면 null
 * @param previousConditions 이 분석 바로 전에 완료된 분석의 추출 조건. 없으면 null.
 *                       분석은 매번 대화 전체를 다시 읽으므로, 두 결과를 비교해야 그 사이 대화에서 바뀐 항목을 알 수 있다.
 */
public record AnalysisResponse(
	Long analysisId,
	AnalysisStatus status,
	AnalysisFailure failure,
	String failureMessage,
	ExtractedConditions conditions,
	ExtractedConditions previousConditions,
	Instant requestedAt,
	Instant completedAt
) {
}
