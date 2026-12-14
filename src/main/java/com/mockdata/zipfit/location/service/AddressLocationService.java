package com.mockdata.zipfit.location.service;

import com.mockdata.zipfit.ai.dto.ExtractedConditions;
import com.mockdata.zipfit.candidate.dto.LocationResponse;
import com.mockdata.zipfit.common.exception.BusinessException;
import com.mockdata.zipfit.common.exception.ErrorCode;
import com.mockdata.zipfit.location.dto.AddressLocationResponse;
import com.mockdata.zipfit.recommendation.service.RecommendationService;
import com.mockdata.zipfit.rentdeal.AddressLocator;
import com.mockdata.zipfit.rentdeal.AddressLocator.FoundAddress;
import com.mockdata.zipfit.rentdeal.RentDealException;
import com.mockdata.zipfit.workspace.service.WorkspaceAccess;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * LOC-03 검색창에 넣은 주소의 입지 정보.
 * 추천 위치는 법정동 단위라 그 좌표(동 가운데)로는 진입성·경사도가 의미가 없어서, 실제 집 주소로 다시 계산한다.
 * 결과는 저장하지 않는다. 외부 호출(카카오, AI 서버)이 길어질 수 있어 트랜잭션을 잡지 않는다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AddressLocationService {

	private final AddressLocator addressLocator;
	private final LocationAnalyzer locationAnalyzer;
	private final RecommendationService recommendationService;
	private final WorkspaceAccess workspaceAccess;

	/**
	 * @param workspaceId 있으면 그 그룹의 최근 분석에서 나온 목적지(학교·직장)까지 경사를 잰다. 멤버만 쓸 수 있다
	 */
	public AddressLocationResponse analyze(Long userId, String query, Long workspaceId) {
		List<String> destinations = List.of();
		if (workspaceId != null) {
			workspaceAccess.requireMember(workspaceId, userId);
			destinations = recommendationService.getLatestConditions(workspaceId)
				.map(ExtractedConditions::destinations)
				.orElse(List.of())
				.stream().limit(LocationAnalyzer.MAX_DESTINATIONS).toList();
		}
		String trimmed = query.strip();
		FoundAddress found = find(trimmed);
		LocationResponse location = LocationResponse.of(
			locationAnalyzer.analyze(found.latitude(), found.longitude(), destinations));
		return AddressLocationResponse.of(trimmed, found, destinations, location);
	}

	/** 주소(또는 장소 이름)의 좌표와 정식 주소. CAND-01 주소로 후보지 추가에도 쓴다. */
	public FoundAddress find(String query) {
		if (!addressLocator.available()) {
			throw new BusinessException(ErrorCode.ADDRESS_SEARCH_UNAVAILABLE);
		}
		try {
			return addressLocator.search(query)
				.orElseThrow(() -> new BusinessException(ErrorCode.ADDRESS_NOT_FOUND));
		} catch (RentDealException e) {
			log.warn("주소 검색 실패", e);
			throw new BusinessException(ErrorCode.ADDRESS_SEARCH_UNAVAILABLE);
		}
	}
}
