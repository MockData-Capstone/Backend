package com.mockdata.zipfit.tour.service;

import com.mockdata.zipfit.candidate.entity.Candidate;
import com.mockdata.zipfit.candidate.service.CandidateService;
import com.mockdata.zipfit.common.event.WorkspaceDeletingEvent;
import com.mockdata.zipfit.common.event.WorkspaceEvent;
import com.mockdata.zipfit.common.exception.BusinessException;
import com.mockdata.zipfit.common.exception.ErrorCode;
import com.mockdata.zipfit.tour.dto.HostHandoffResponse;
import com.mockdata.zipfit.tour.dto.IceServersResponse;
import com.mockdata.zipfit.tour.dto.TourHistoryResponse;
import com.mockdata.zipfit.tour.dto.TourJoinResponse;
import com.mockdata.zipfit.tour.dto.TourResponse;
import com.mockdata.zipfit.tour.entity.TourEnums.ConnectionState;
import com.mockdata.zipfit.tour.entity.TourEnums.EndReason;
import com.mockdata.zipfit.tour.entity.TourEnums.TourRole;
import com.mockdata.zipfit.tour.entity.TourEnums.TourStatus;
import com.mockdata.zipfit.tour.entity.TourParticipant;
import com.mockdata.zipfit.tour.entity.TourSession;
import com.mockdata.zipfit.tour.repository.TourParticipantRepository;
import com.mockdata.zipfit.tour.repository.TourSessionRepository;
import com.mockdata.zipfit.workspace.entity.WorkspaceMember;
import com.mockdata.zipfit.workspace.service.MemberService;
import com.mockdata.zipfit.workspace.service.WorkspaceAccess;
import com.mockdata.zipfit.workspace.service.WorkspaceEventTypes;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * TOUR-01~06 실시간 투어 세션. 영상은 서버를 거치지 않고 참여자끼리 P2P(필요하면 TURN)로 주고받는다 (NFR-008).
 * 녹화(TOUR-07)는 {@link RecordingService}가 맡는다. 녹화 중인 투어에는 동의해야 들어온다.
 * 상태를 바꾸는 요청은 세션 행을 잠가 인원과 상태가 어긋나지 않게 한다.
 */
@Service
public class TourService {

	public static final String TOUR_STARTED = "TOUR_STARTED";
	public static final String TOUR_ENDED = "TOUR_ENDED";
	public static final String TOUR_HOST_CHANGED = "TOUR_HOST_CHANGED";
	/** TOUR-11 호스트 넘기기 요청은 대상이 이 시간 안에 수락하지 않으면 무효다. */
	static final Duration HOST_HANDOFF_TIMEOUT = Duration.ofSeconds(60);

	private final TourSessionRepository tourRepository;
	private final TourParticipantRepository participantRepository;
	private final WorkspaceAccess workspaceAccess;
	private final CandidateService candidateService;
	private final IceServerIssuer iceServerIssuer;
	private final RecordingService recordingService;
	private final ApplicationEventPublisher eventPublisher;
	private final int maxParticipants;
	private final Duration visitorRejoinTimeout;
	/** TOUR-11 투어별 대기 중인 호스트 넘기기 요청 1건. 60초짜리라 DB에 두지 않는다. 새로 요청하면 바뀐다. */
	private final Map<Long, HostHandoffResponse> handoffs = new ConcurrentHashMap<>();

	public TourService(
		TourSessionRepository tourRepository,
		TourParticipantRepository participantRepository,
		WorkspaceAccess workspaceAccess,
		CandidateService candidateService,
		IceServerIssuer iceServerIssuer,
		RecordingService recordingService,
		ApplicationEventPublisher eventPublisher,
		@Value("${tour.max-participants:6}") int maxParticipants,
		@Value("${tour.visitor-rejoin-timeout:3m}") Duration visitorRejoinTimeout
	) {
		this.tourRepository = tourRepository;
		this.participantRepository = participantRepository;
		this.workspaceAccess = workspaceAccess;
		this.candidateService = candidateService;
		this.iceServerIssuer = iceServerIssuer;
		this.recordingService = recordingService;
		this.eventPublisher = eventPublisher;
		this.maxParticipants = maxParticipants;
		this.visitorRejoinTimeout = visitorRejoinTimeout;
	}

	/**
	 * TOUR-01·10 그룹 멤버면 누구나 시작하고, 시작한 멤버가 방문자이자 처음 호스트다. 진행 중인 투어는 Workspace당 1개이고,
	 * 끝난 뒤에는 다시 시작할 수 있다. 시작하면 멤버에게 알린다.
	 *
	 * @param candidateId 볼 후보지 (없으면 null). 후보지가 지워져도 남도록 ID와 시작 시점 이름을 저장한다
	 */
	@Transactional
	public TourJoinResponse start(Long workspaceId, Long userId, Long candidateId) {
		WorkspaceMember member = workspaceAccess.requireMember(workspaceId, userId);
		Candidate candidate = candidateId == null ? null : candidateService.findInWorkspace(workspaceId, candidateId);
		if (tourRepository.findFirstByWorkspaceIdAndStatus(workspaceId, TourStatus.IN_PROGRESS).isPresent()) {
			throw new BusinessException(ErrorCode.TOUR_IN_PROGRESS);
		}
		TourSession tour;
		try {
			tour = tourRepository.saveAndFlush(
				new TourSession(member.getWorkspace(), userId, member.getUser().getNickname(),
					candidate == null ? null : candidate.getId(), candidate == null ? null : candidate.getName()));
		} catch (DataIntegrityViolationException e) {
			throw new BusinessException(ErrorCode.TOUR_IN_PROGRESS);
		}
		participantRepository.save(new TourParticipant(tour, userId, member.getUser().getNickname(), TourRole.VISITOR,
			Instant.now()));
		recordingService.startForTour(tour, userId, member.getUser().getNickname());
		TourResponse response = toResponse(tour);
		eventPublisher.publishEvent(new WorkspaceEvent(workspaceId, TOUR_STARTED, response));
		return joinResponse(response, userId);
	}

	/**
	 * TOUR-02 진행 중인 투어에 시청자로 참여한다. 호스트 포함 최대 인원을 넘으면 막는다 (NFR-002).
	 * 녹화 중이면 녹화에 동의해야 들어온다 (TOUR-07).
	 */
	@Transactional
	public TourJoinResponse join(Long tourId, Long userId, boolean recordingConsent) {
		TourSession tour = lockInProgress(tourId, userId);
		if (tour.isHost(userId)) {
			return rejoinHost(tour, userId);
		}
		Optional<TourParticipant> existing = participantRepository.findByTourIdAndUserId(tourId, userId);
		if (existing.map(TourParticipant::isActive).orElse(false)) {
			// 새로고침 등으로 다시 부른 경우. 녹화 중이면 동의했는지 다시 확인한다.
			recordingService.requireJoinConsent(tourId, userId, existing.get().getNickname(), recordingConsent);
			return joinResponse(toResponse(tour), userId);
		}
		if (participantRepository.countByTourIdAndLeftAtIsNull(tourId) >= maxParticipants) {
			throw new BusinessException(ErrorCode.TOUR_FULL);
		}
		Instant now = Instant.now();
		if (existing.isPresent()) {
			recordingService.requireJoinConsent(tourId, userId, existing.get().getNickname(), recordingConsent);
			existing.get().rejoin(now);
		} else {
			WorkspaceMember member = workspaceAccess.requireMember(tour.getWorkspace().getId(), userId);
			String nickname = member.getUser().getNickname();
			recordingService.requireJoinConsent(tourId, userId, nickname, recordingConsent);
			participantRepository.save(new TourParticipant(tour, userId, nickname, TourRole.VIEWER, now));
		}
		participantRepository.flush();
		return joinResponse(toResponse(tour), userId);
	}

	/** TOUR-05 연결이 끊긴 호스트가 진행 중인 세션에 다시 들어온다. */
	@Transactional
	public TourJoinResponse rejoin(Long tourId, Long userId) {
		TourSession tour = lockInProgress(tourId, userId);
		if (!tour.isHost(userId)) {
			throw new BusinessException(ErrorCode.ONLY_VISITOR_ALLOWED);
		}
		return rejoinHost(tour, userId);
	}

	/** TOUR-04 호스트가 아닌 참여자는 본인의 연결만 끝낸다. 세션은 유지된다. 호스트를 넘긴 사람도 나갈 수 있다. */
	@Transactional
	public void leave(Long tourId, Long userId) {
		TourSession tour = lockInProgress(tourId, userId);
		if (tour.isHost(userId)) {
			throw new BusinessException(ErrorCode.VISITOR_CANNOT_LEAVE);
		}
		TourParticipant participant = participantRepository.findByTourIdAndUserId(tourId, userId)
			.filter(TourParticipant::isActive)
			.orElseThrow(() -> new BusinessException(ErrorCode.NOT_TOUR_PARTICIPANT));
		participant.leave(Instant.now());
		eventPublisher.publishEvent(new TourEvent(tourId, TourEvent.PARTICIPANT_REMOVED, userId));
	}

	/** TOUR-04 지금 호스트가 종료하면 세션이 끝나고 모든 참여자의 연결을 정리한다 (SIG-05). */
	@Transactional
	public void end(Long tourId, Long userId) {
		TourSession tour = lockInProgress(tourId, userId);
		if (!tour.isHost(userId)) {
			throw new BusinessException(ErrorCode.ONLY_VISITOR_ALLOWED);
		}
		end(tour, EndReason.VISITOR_ENDED);
	}

	/**
	 * TOUR-11 지금 호스트가 연결된 다른 참여자에게 호스트를 넘기자고 요청한다. 대상에게만 알리고,
	 * 대상이 60초 안에 수락하면 넘어간다. 새로 요청하면 이전 요청은 무효가 된다.
	 */
	@Transactional
	public HostHandoffResponse requestHostHandoff(Long tourId, Long userId, Long targetUserId) {
		TourSession tour = lockInProgress(tourId, userId);
		if (!tour.isHost(userId)) {
			throw new BusinessException(ErrorCode.ONLY_VISITOR_ALLOWED);
		}
		TourParticipant target = participantRepository.findByTourIdAndUserId(tourId, targetUserId)
			.filter(TourParticipant::isActive)
			.filter(p -> p.getConnectionState() == ConnectionState.CONNECTED)
			.filter(p -> !tour.isHost(p.getUserId()))
			.orElseThrow(() -> new BusinessException(ErrorCode.HOST_HANDOFF_TARGET_UNAVAILABLE));
		HostHandoffResponse request = new HostHandoffResponse(tourId,
			new TourResponse.Visitor(userId, tour.currentHostNickname()),
			new TourResponse.Visitor(target.getUserId(), target.getNickname()),
			Instant.now().plus(HOST_HANDOFF_TIMEOUT));
		handoffs.put(tourId, request);
		eventPublisher.publishEvent(new TourEvent(tourId, TourEvent.HOST_HANDOFF_REQUESTED, request));
		return request;
	}

	/**
	 * TOUR-11 요청받은 참여자가 수락하면 호스트와 역할(VISITOR·VIEWER)을 서로 바꾼다.
	 * 넘긴 사람의 열린 녹화 구간은 닫고, 다음 구간은 새 호스트 기기가 녹화를 시작하며 연다.
	 * 참여자 모두(HOST_CHANGED)와 그룹 멤버(TOUR_HOST_CHANGED)에게 알린다.
	 *
	 * @param now 요청 만료를 판단하고 구간을 닫는 시각
	 */
	@Transactional
	public TourResponse acceptHostHandoff(Long tourId, Long userId, Instant now) {
		TourSession tour = lockInProgress(tourId, userId);
		HostHandoffResponse request = pendingHandoffFor(tour, userId, now);
		TourParticipant newHost = participantRepository.findByTourIdAndUserId(tourId, userId)
			.filter(TourParticipant::isActive)
			.orElseThrow(() -> new BusinessException(ErrorCode.NOT_TOUR_PARTICIPANT));
		handoffs.remove(tourId, request);
		Long previousHostUserId = tour.currentHostUserId();
		participantRepository.findByTourIdAndUserId(tourId, previousHostUserId)
			.ifPresent(p -> p.changeRole(TourRole.VIEWER));
		newHost.changeRole(TourRole.VISITOR);
		tour.changeHost(userId, newHost.getNickname());
		recordingService.closeOpenSegment(tourId, now);
		participantRepository.flush();
		TourResponse response = toResponse(tour);
		eventPublisher.publishEvent(new TourEvent(tourId, TourEvent.HOST_CHANGED,
			new TourEvent.HostChanged(tourId, previousHostUserId, userId, newHost.getNickname())));
		eventPublisher.publishEvent(new WorkspaceEvent(tour.getWorkspace().getId(), TOUR_HOST_CHANGED, response));
		return response;
	}

	/** TOUR-11 요청받은 참여자가 거절하면 요청한 호스트에게만 알린다. 호스트는 그대로다. */
	@Transactional
	public void rejectHostHandoff(Long tourId, Long userId) {
		TourSession tour = lockInProgress(tourId, userId);
		HostHandoffResponse request = pendingHandoffFor(tour, userId, Instant.now());
		handoffs.remove(tourId, request);
		eventPublisher.publishEvent(new TourEvent(tourId, TourEvent.HOST_HANDOFF_REJECTED, request));
	}

	/** TOUR-02 보조. 참여 중인 사람에게만 STUN·TURN 정보를 준다. */
	@Transactional(readOnly = true)
	public IceServersResponse issueIceServers(Long tourId, Long userId) {
		requireActiveParticipant(tourId, userId);
		return iceServerIssuer.issue(userId);
	}

	/** TOUR-03 진행 중인 투어 */
	@Transactional(readOnly = true)
	public Optional<TourResponse> getCurrent(Long workspaceId, Long userId) {
		workspaceAccess.requireMember(workspaceId, userId);
		return tourRepository.findFirstByWorkspaceIdAndStatus(workspaceId, TourStatus.IN_PROGRESS).map(this::toResponse);
	}

	/** TOUR-06 종료된 투어를 최신순으로 */
	@Transactional(readOnly = true)
	public List<TourHistoryResponse> getHistory(Long workspaceId, Long userId) {
		workspaceAccess.requireMember(workspaceId, userId);
		return tourRepository.findAllByWorkspaceIdAndStatusOrderByIdDesc(workspaceId, TourStatus.ENDED).stream()
			.map(t -> new TourHistoryResponse(t.getId(), visitorOf(t), candidateOf(t), t.getStartedAt(), t.getEndedAt(),
				t.getEndReason()))
			.toList();
	}

	/** SIG-01 시그널링 접속 확인: 진행 중인 투어에 참여 중인 사람인지 */
	@Transactional(readOnly = true)
	public TourParticipant requireActiveParticipant(Long tourId, Long userId) {
		TourSession tour = tourRepository.findById(tourId)
			.orElseThrow(() -> new BusinessException(ErrorCode.TOUR_NOT_FOUND));
		if (!tour.isInProgress()) {
			throw new BusinessException(ErrorCode.TOUR_NOT_IN_PROGRESS);
		}
		return participantRepository.findByTourIdAndUserId(tourId, userId)
			.filter(TourParticipant::isActive)
			.orElseThrow(() -> new BusinessException(ErrorCode.NOT_TOUR_PARTICIPANT));
	}

	/**
	 * 집보기 대화 알림(NOTI-01)에 쓸 참여자 회원 ID.
	 *
	 * @param activeOnly true면 지금 참여 중인 사람, false면 한 번이라도 참여한 사람
	 */
	@Transactional(readOnly = true)
	public Set<Long> participantUserIds(Long tourId, boolean activeOnly) {
		return participantRepository.findAllByTourIdOrderByIdAsc(tourId).stream()
			.filter(p -> !activeOnly || p.isActive())
			.map(TourParticipant::getUserId)
			.collect(Collectors.toSet());
	}

	/** 집보기를 시작한 사람의 닉네임 (집보기 대화 알림 문구). 투어가 없으면 비어 있다. */
	@Transactional(readOnly = true)
	public Optional<String> findVisitorNickname(Long tourId) {
		return tourRepository.findById(tourId).map(TourSession::getVisitorNickname);
	}

	/** SIG-01 입장할 때 받는 방 정보 */
	@Transactional(readOnly = true)
	public TourResponse getTour(Long tourId) {
		return tourRepository.findById(tourId).map(this::toResponse)
			.orElseThrow(() -> new BusinessException(ErrorCode.TOUR_NOT_FOUND));
	}

	/**
	 * SIG-04 연결 상태 반영. 지금 호스트가 끊기면 그 시각부터 재참여 대기 시간을 잰다.
	 * 진행 중이 아니거나 참여자가 아니면 무시한다.
	 * 커밋 뒤 소켓을 닫는 과정(시그널링 연결 종료)에서도 불리므로 항상 새 트랜잭션에서 처리한다.
	 */
	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public void reportConnectionState(Long tourId, Long userId, ConnectionState state) {
		tourRepository.findForUpdate(tourId).filter(TourSession::isInProgress).ifPresent(tour ->
			participantRepository.findByTourIdAndUserId(tourId, userId).filter(TourParticipant::isActive).ifPresent(p -> {
				p.changeState(state);
				if (tour.isHost(userId)) {
					if (state == ConnectionState.DISCONNECTED) {
						tour.hostDisconnected(Instant.now());
					} else {
						tour.hostReturned();
					}
				}
			}));
	}

	/** TOUR-05 지금 호스트가 대기 시간 안에 돌아오지 않으면 세션을 끝낸다 (대기 시간은 미결, 기본 3분). */
	@Transactional
	public void endIfVisitorGone(Long tourId, Instant now) {
		tourRepository.findForUpdate(tourId)
			.filter(TourSession::isInProgress)
			.filter(t -> t.getVisitorDisconnectedAt() != null)
			.filter(t -> !t.getVisitorDisconnectedAt().plus(visitorRejoinTimeout).isAfter(now))
			.ifPresent(t -> end(t, EndReason.VISITOR_TIMEOUT));
	}

	@Transactional(readOnly = true)
	public List<Long> findToursWaitingForVisitor() {
		return tourRepository.findAllByStatusAndVisitorDisconnectedAtIsNotNull(TourStatus.IN_PROGRESS).stream()
			.map(TourSession::getId)
			.toList();
	}

	/** MEM-05·06 나가거나 내보내진 멤버는 투어에서도 뺀다. 지금 호스트가 나가면 투어를 끝낸다. */
	@EventListener
	@Transactional
	public void onMemberRemoved(WorkspaceEvent event) {
		if (!WorkspaceEventTypes.MEMBER_LEFT.equals(event.type()) && !WorkspaceEventTypes.MEMBER_KICKED.equals(event.type())) {
			return;
		}
		Long userId = ((MemberService.MemberRemoved) event.data()).userId();
		tourRepository.findFirstByWorkspaceIdAndStatus(event.workspaceId(), TourStatus.IN_PROGRESS)
			.flatMap(t -> tourRepository.findForUpdate(t.getId()))
			.ifPresent(tour -> {
				if (tour.isHost(userId)) {
					end(tour, EndReason.VISITOR_LEFT_WORKSPACE);
					return;
				}
				participantRepository.findByTourIdAndUserId(tour.getId(), userId)
					.filter(TourParticipant::isActive)
					.ifPresent(p -> {
						p.leave(Instant.now());
						eventPublisher.publishEvent(new TourEvent(tour.getId(), TourEvent.PARTICIPANT_REMOVED, userId));
					});
			});
	}

	/** WS-04 진행 중인 투어는 종료를 알린 뒤 이력과 함께 지운다. */
	@EventListener
	@Transactional
	public void onWorkspaceDeleting(WorkspaceDeletingEvent event) {
		tourRepository.findFirstByWorkspaceIdAndStatus(event.workspaceId(), TourStatus.IN_PROGRESS)
			.ifPresent(tour -> {
				handoffs.remove(tour.getId());
				eventPublisher.publishEvent(new TourEvent(tour.getId(), TourEvent.TOUR_ENDED,
					new TourEvent.TourEnded(tour.getId(), EndReason.WORKSPACE_DELETED)));
			});
		participantRepository.deleteAllByWorkspaceId(event.workspaceId());
		tourRepository.deleteAllByWorkspaceId(event.workspaceId());
	}

	/** 화면을 새로 열어 다시 들어와도 녹화는 이어진다. 새 화면이 다음 녹화 구간을 연다 (TOUR-07). */
	private TourJoinResponse rejoinHost(TourSession tour, Long userId) {
		participantRepository.findByTourIdAndUserId(tour.getId(), userId).ifPresent(p -> p.rejoin(Instant.now()));
		tour.hostReturned();
		participantRepository.flush();
		return joinResponse(toResponse(tour), userId);
	}

	private void end(TourSession tour, EndReason reason) {
		Instant now = Instant.now();
		tour.end(reason, now);
		handoffs.remove(tour.getId());
		participantRepository.findAllByTourIdOrderByIdAsc(tour.getId()).stream()
			.filter(TourParticipant::isActive)
			.forEach(p -> p.leave(now));
		TourEvent.TourEnded ended = new TourEvent.TourEnded(tour.getId(), reason);
		eventPublisher.publishEvent(new TourEvent(tour.getId(), TourEvent.TOUR_ENDED, ended));
		eventPublisher.publishEvent(new WorkspaceEvent(tour.getWorkspace().getId(), TOUR_ENDED, ended));
	}

	/** TOUR-11 이 참여자가 받았고 시간이 지나지 않은 요청. 요청한 사람이 이제 호스트가 아니면 무효다. */
	private HostHandoffResponse pendingHandoffFor(TourSession tour, Long userId, Instant now) {
		return Optional.ofNullable(handoffs.get(tour.getId()))
			.filter(r -> r.target().userId().equals(userId))
			.filter(r -> r.expiresAt().isAfter(now))
			.filter(r -> tour.isHost(r.from().userId()))
			.orElseThrow(() -> new BusinessException(ErrorCode.NO_HOST_HANDOFF_REQUEST));
	}

	private TourSession lockInProgress(Long tourId, Long userId) {
		TourSession tour = tourRepository.findForUpdate(tourId)
			.orElseThrow(() -> new BusinessException(ErrorCode.TOUR_NOT_FOUND));
		workspaceAccess.requireMember(tour.getWorkspace().getId(), userId);
		if (!tour.isInProgress()) {
			throw new BusinessException(ErrorCode.TOUR_NOT_IN_PROGRESS);
		}
		return tour;
	}

	private TourJoinResponse joinResponse(TourResponse tour, Long userId) {
		return new TourJoinResponse(tour, "/ws/signaling?tourId=" + tour.tourId(), iceServerIssuer.issue(userId));
	}

	private TourResponse toResponse(TourSession tour) {
		List<TourParticipant> active = participantRepository.findAllByTourIdOrderByIdAsc(tour.getId()).stream()
			.filter(TourParticipant::isActive)
			.toList();
		boolean hostConnected = active.stream()
			.anyMatch(p -> tour.isHost(p.getUserId()) && p.getConnectionState() == ConnectionState.CONNECTED);
		return new TourResponse(
			tour.getId(),
			tour.getWorkspace().getId(),
			tour.getGameId(),
			candidateOf(tour),
			tour.getStatus(),
			visitorOf(tour),
			hostConnected,
			new TourResponse.Visitor(tour.currentHostUserId(), tour.currentHostNickname()),
			hostConnected,
			active.stream()
				.map(p -> new TourResponse.Participant(p.getUserId(), p.getNickname(), p.getRole(), p.getConnectionState(),
					p.getJoinedAt()))
				.toList(),
			active.size(),
			maxParticipants,
			tour.getStartedAt(),
			tour.getEndedAt(),
			tour.getEndReason(),
			recordingService.findActive(tour.getId()).orElse(null),
			tour.isInProgress() && recordingService.isSkipped(tour.getId())
		);
	}

	private static TourResponse.Visitor visitorOf(TourSession tour) {
		return new TourResponse.Visitor(tour.getVisitorUserId(), tour.getVisitorNickname());
	}

	private static TourResponse.TourCandidate candidateOf(TourSession tour) {
		return tour.getCandidateId() == null ? null
			: new TourResponse.TourCandidate(tour.getCandidateId(), tour.getCandidateName());
	}
}
