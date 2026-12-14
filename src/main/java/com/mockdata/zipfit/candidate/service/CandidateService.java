package com.mockdata.zipfit.candidate.service;

import com.mockdata.zipfit.ai.dto.ExtractedConditions;
import com.mockdata.zipfit.candidate.dto.CandidateResponse;
import com.mockdata.zipfit.candidate.dto.LocationResponse;
import com.mockdata.zipfit.candidate.dto.VoteSummary;
import com.mockdata.zipfit.candidate.entity.Candidate;
import com.mockdata.zipfit.candidate.entity.LocationInfo;
import com.mockdata.zipfit.candidate.repository.CandidateRepository;
import com.mockdata.zipfit.common.event.CandidateRemovingEvent;
import com.mockdata.zipfit.common.event.UserWithdrawingEvent;
import com.mockdata.zipfit.common.event.WorkspaceDeletingEvent;
import com.mockdata.zipfit.common.event.WorkspaceEvent;
import com.mockdata.zipfit.common.exception.BusinessException;
import com.mockdata.zipfit.common.exception.ErrorCode;
import com.mockdata.zipfit.location.service.LocationAnalyzer;
import com.mockdata.zipfit.location.service.AddressLocationService;
import com.mockdata.zipfit.recommendation.entity.Recommendation;
import com.mockdata.zipfit.rentdeal.AddressLocator.FoundAddress;
import com.mockdata.zipfit.recommendation.service.CandidateLookup;
import com.mockdata.zipfit.recommendation.service.RecommendationService;
import com.mockdata.zipfit.workspace.entity.WorkspaceMember;
import com.mockdata.zipfit.workspace.service.WorkspaceAccess;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/** CAND-01~04 후보지, LOC-01~03 입지 정보 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CandidateService implements CandidateLookup {

	public static final String CANDIDATE_ADDED = "CANDIDATE_ADDED";
	public static final String CANDIDATE_UPDATED = "CANDIDATE_UPDATED";
	public static final String CANDIDATE_REMOVED = "CANDIDATE_REMOVED";

	/** 투표 등 후보지를 참조하는 데이터가 먼저 지워지도록 Workspace 삭제 처리 순서를 뒤로 둔다. */
	static final int DELETE_ORDER = 100;

	private final CandidateRepository candidateRepository;
	/** candidate.place_name 칸 길이 */
	private static final int PLACE_NAME_MAX_LENGTH = 100;

	private final RecommendationService recommendationService;
	private final AddressLocationService addressLocationService;
	private final WorkspaceAccess workspaceAccess;
	private final LocationAnalyzer locationAnalyzer;
	private final ObjectProvider<VoteSummaryProvider> voteSummaryProvider;
	private final ApplicationEventPublisher eventPublisher;
	private final TransactionTemplate transactionTemplate;
	/** 후보지를 저장한 뒤 입지 분석을 맡는 작업. 안에서 LocationAnalyzer의 풀을 기다리므로 같은 풀을 쓰지 않는다. */
	private final ExecutorService backgroundPool = Executors.newFixedThreadPool(4);
	/** 저장은 됐지만 입지를 아직 분석하는 중인 후보지. 서버가 다시 뜨면 비고, 빈 일조·소음은 LocationBackfillService가 채운다. */
	private final Set<Long> analyzing = ConcurrentHashMap.newKeySet();

	/** false면 입지 분석까지 끝낸 뒤 응답한다(테스트용). 운영은 true: 먼저 저장해 돌려주고 분석은 뒤에서 한다. */
	@Value("${candidate.location-analysis-async:true}")
	private boolean analyzeAsync = true;

	@jakarta.annotation.PreDestroy
	void shutdownLocationPool() {
		backgroundPool.shutdownNow();
	}

	/**
	 * CAND-01 추천 위치를 후보지로 추가한다. 입지 분석(경사도·진입성·일조·소음)은 외부 서버를 불러 10초 넘게 걸릴 수 있어
	 * 후보지를 먼저 저장해 바로 돌려주고(location.analyzing=true), 분석은 뒤에서 한 뒤 CANDIDATE_UPDATED로 알린다.
	 * 실패한 항목은 비워 둔다("정보 없음").
	 */
	public CandidateResponse add(Long workspaceId, Long userId, Long recommendationId) {
		workspaceAccess.requireMember(workspaceId, userId);
		Recommendation recommendation = recommendationService.findRecommendation(workspaceId, recommendationId)
			.orElseThrow(() -> new BusinessException(ErrorCode.RECOMMENDATION_NOT_FOUND));
		if (!recommendation.hasCoordinates()) {
			throw new BusinessException(ErrorCode.NO_COORDINATES);
		}
		return save(workspaceId, userId, recommendation.getId(), recommendation.getPlaceName(),
			recommendation.getLatitude(), recommendation.getLongitude(), recommendation.getKakaoPlaceId());
	}

	/**
	 * CAND-01 LOC-03 주소 검색으로 확인한 집 주소를 후보지로 추가한다. 이름은 건물·장소 이름, 없으면 도로명(없으면 지번) 주소다.
	 * 주소를 찾지 못하면 404 ADDRESS_NOT_FOUND, 카카오를 부르지 못하면 503 ADDRESS_SEARCH_UNAVAILABLE.
	 */
	public CandidateResponse addByAddress(Long workspaceId, Long userId, String address) {
		workspaceAccess.requireMember(workspaceId, userId);
		FoundAddress found = addressLocationService.find(address.strip());
		String name = Stream.of(found.placeName(), found.roadAddress(), found.address())
			.filter(value -> value != null && !value.isBlank())
			.findFirst()
			.orElse(address.strip());
		if (name.length() > PLACE_NAME_MAX_LENGTH) {
			name = name.substring(0, PLACE_NAME_MAX_LENGTH);
		}
		return save(workspaceId, userId, null, name, found.latitude(), found.longitude(), null);
	}

	private CandidateResponse save(Long workspaceId, Long userId, Long recommendationId, String placeName,
		double latitude, double longitude, String kakaoPlaceId) {
		if (candidateRepository.existsByWorkspaceIdAndLatitudeAndLongitude(workspaceId, latitude, longitude)) {
			throw new BusinessException(ErrorCode.DUPLICATE_CANDIDATE);
		}

		CandidateResponse added;
		try {
			added = transactionTemplate.execute(status -> {
				WorkspaceMember member = workspaceAccess.requireMember(workspaceId, userId);
				Candidate saved = candidateRepository.saveAndFlush(new Candidate(
					member.getWorkspace(), recommendationId, placeName, latitude, longitude, kakaoPlaceId,
					member.getUser(), null
				));
				analyzing.add(saved.getId());
				CandidateResponse response = CandidateResponse.of(saved, VoteSummary.EMPTY, true);
				eventPublisher.publishEvent(new WorkspaceEvent(workspaceId, CANDIDATE_ADDED, response));
				return response;
			});
		} catch (DataIntegrityViolationException e) {
			// 다른 멤버가 같은 위치를 먼저 추가했다.
			throw new BusinessException(ErrorCode.DUPLICATE_CANDIDATE);
		}
		Long candidateId = added.candidateId();
		if (!analyzeAsync) {
			analyzeInBackground(workspaceId, candidateId, latitude, longitude);
			return transactionTemplate.execute(status -> candidateRepository.findById(candidateId)
				.map(c -> CandidateResponse.of(c, VoteSummary.EMPTY))
				.orElse(added));
		}
		try {
			backgroundPool.execute(() -> analyzeInBackground(workspaceId, candidateId, latitude, longitude));
		} catch (RejectedExecutionException e) {
			// 서버가 내려가는 중이다. 빈 일조·소음은 다음 시작 때 LocationBackfillService가 채운다.
			analyzing.remove(candidateId);
			log.warn("후보지 {} 입지 분석을 시작하지 못했다.", candidateId, e);
		}
		return added;
	}

	/** 입지를 아직 분석하는 중인 후보지인지 (비교표 등에서 "분석 중" 표시용) */
	public boolean isLocationAnalyzing(Long candidateId) {
		return analyzing.contains(candidateId);
	}

	private void analyzeInBackground(Long workspaceId, Long candidateId, double latitude, double longitude) {
		try {
			LocationInfo location = analyzeLocation(workspaceId, latitude, longitude);
			transactionTemplate.executeWithoutResult(status -> candidateRepository.findById(candidateId)
				.ifPresent(candidate -> {  // 분석하는 동안 제외됐으면 아무것도 하지 않는다.
					candidate.analyzed(location);
					// 커밋 전에 빼면 다른 요청이 analyzing=false인데 결과는 아직 안 보이는 상태를 읽는다.
					// 커밋 직후, CANDIDATE_UPDATED를 보내기(AFTER_COMMIT) 전에 뺀다.
					TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
						@Override
						public void afterCommit() {
							analyzing.remove(candidateId);
						}
					});
					eventPublisher.publishEvent(new WorkspaceEvent(workspaceId, CANDIDATE_UPDATED,
						new CandidateAnalyzed(candidateId, candidate.getName(), LocationResponse.of(location))));
				}));
		} catch (RuntimeException e) {
			log.warn("후보지 {} 입지 분석 결과를 저장하지 못했다.", candidateId, e);
		} finally {
			analyzing.remove(candidateId);
		}
	}

	/** CAND-02 목록: 이름, 위치, 입지 정보 요약, 투표 집계 요약 */
	@Transactional(readOnly = true)
	public List<CandidateResponse> getCandidates(Long workspaceId, Long userId) {
		workspaceAccess.requireMember(workspaceId, userId);
		List<Candidate> candidates = candidateRepository.findAllByWorkspaceIdOrderByIdAsc(workspaceId);
		Map<Long, VoteSummary> votes = summarizeVotes(candidates.stream().map(Candidate::getId).toList(), userId);
		return candidates.stream()
			.map(c -> CandidateResponse.of(c, votes.getOrDefault(c.getId(), VoteSummary.EMPTY), isLocationAnalyzing(c.getId())))
			.toList();
	}

	/** CAND-02 상세 (입지 정보는 LOC-03) */
	@Transactional(readOnly = true)
	public CandidateResponse getCandidate(Long candidateId, Long userId) {
		Candidate candidate = findMemberCandidate(candidateId, userId);
		return CandidateResponse.of(candidate, summarizeVotes(List.of(candidateId), userId)
			.getOrDefault(candidateId, VoteSummary.EMPTY), isLocationAnalyzing(candidateId));
	}

	/** CAND-04 이름 수정 */
	@Transactional
	public CandidateResponse rename(Long candidateId, Long userId, String name) {
		Candidate candidate = findMemberCandidate(candidateId, userId);
		candidate.rename(name.trim());
		eventPublisher.publishEvent(new WorkspaceEvent(candidate.getWorkspace().getId(), CANDIDATE_UPDATED,
			new CandidateRenamed(candidateId, candidate.getName())));
		return CandidateResponse.of(candidate, summarizeVotes(List.of(candidateId), userId)
			.getOrDefault(candidateId, VoteSummary.EMPTY), isLocationAnalyzing(candidateId));
	}

	/** CAND-03 그룹 멤버면 누가 추가한 후보지든 제외할 수 있다(팀 결정 2026-11-24). 연관 투표도 함께 지운다. */
	@Transactional
	public void remove(Long candidateId, Long userId) {
		Candidate candidate = candidateRepository.findById(candidateId)
			.orElseThrow(() -> new BusinessException(ErrorCode.CANDIDATE_NOT_FOUND));
		Long workspaceId = candidate.getWorkspace().getId();
		workspaceAccess.requireMember(workspaceId, userId);
		eventPublisher.publishEvent(new CandidateRemovingEvent(candidateId));
		candidateRepository.delete(candidate);
		eventPublisher.publishEvent(new WorkspaceEvent(workspaceId, CANDIDATE_REMOVED, new CandidateRemoved(candidateId)));
	}

	/** 비교표(CMP-01) 등에서 쓰는 Workspace의 후보지 엔티티. 접근 확인은 호출한 쪽에서 한다. */
	@Transactional(readOnly = true)
	public List<Candidate> findAllInWorkspace(Long workspaceId) {
		return candidateRepository.findAllByWorkspaceIdOrderByIdAsc(workspaceId);
	}

	/** 투어(TOUR-10)에서 고른 볼 후보지. 다른 Workspace의 후보지거나 없으면 404다. 접근 확인은 호출한 쪽에서 한다. */
	@Transactional(readOnly = true)
	public Candidate findInWorkspace(Long workspaceId, Long candidateId) {
		return candidateRepository.findById(candidateId)
			.filter(candidate -> candidate.getWorkspace().getId().equals(workspaceId))
			.orElseThrow(() -> new BusinessException(ErrorCode.CANDIDATE_NOT_FOUND));
	}

	/** 투표(VOTE-01~03)에서 쓰는 후보지. 없으면 404, 멤버가 아니면 403이다. */
	@Transactional(readOnly = true)
	public Candidate findMemberCandidate(Long candidateId, Long userId) {
		Candidate candidate = candidateRepository.findWithAddedById(candidateId)
			.orElseThrow(() -> new BusinessException(ErrorCode.CANDIDATE_NOT_FOUND));
		workspaceAccess.requireMember(candidate.getWorkspace().getId(), userId);
		return candidate;
	}

	@Override
	@Transactional(readOnly = true)
	public Map<Long, Long> findCandidateIds(Long workspaceId, Collection<Long> recommendationIds) {
		if (recommendationIds.isEmpty()) {
			return Map.of();
		}
		return candidateRepository.findAllByWorkspaceIdAndRecommendationIdIn(workspaceId, recommendationIds).stream()
			.collect(Collectors.toMap(Candidate::getRecommendationId, Candidate::getId, (first, second) -> first));
	}

	/** WS-04 투표가 먼저 지워진 뒤 후보지를 지운다. */
	@EventListener
	@Order(DELETE_ORDER)
	@Transactional
	public void onWorkspaceDeleting(WorkspaceDeletingEvent event) {
		candidateRepository.deleteAllByWorkspaceId(event.workspaceId());
	}

	/** AUTH-06 탈퇴해도 후보지는 남기고 추가한 멤버만 비운다. */
	@EventListener
	@Transactional
	public void onUserWithdrawing(UserWithdrawingEvent event) {
		candidateRepository.clearAddedBy(event.userId());
	}

	public Map<Long, VoteSummary> summarizeVotes(Collection<Long> candidateIds, Long viewerUserId) {
		VoteSummaryProvider provider = voteSummaryProvider.getIfAvailable();
		return provider == null || candidateIds.isEmpty() ? Map.of() : provider.summarize(candidateIds, viewerUserId);
	}

	/** LOC-01·02 경사도의 목적지는 최근 분석에서 추출한 학교·직장이고, 없으면 AI 서버가 가장 가까운 지하철역을 쓴다. */
	private LocationInfo analyzeLocation(Long workspaceId, double latitude, double longitude) {
		List<String> destinations = recommendationService.getLatestConditions(workspaceId)
			.map(ExtractedConditions::destinations)
			.orElse(List.of());
		return locationAnalyzer.analyze(latitude, longitude, destinations);
	}

	public record CandidateRenamed(Long candidateId, String name) {
	}

	/** 뒤에서 끝난 입지 분석 결과. 이름 수정 통지와 같은 CANDIDATE_UPDATED로 보내고 name도 함께 담는다. */
	public record CandidateAnalyzed(Long candidateId, String name, LocationResponse location) {
	}

	public record CandidateRemoved(Long candidateId) {
	}
}
