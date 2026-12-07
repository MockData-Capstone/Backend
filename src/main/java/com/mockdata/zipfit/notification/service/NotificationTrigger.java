package com.mockdata.zipfit.notification.service;

import com.mockdata.zipfit.candidate.dto.CandidateResponse;
import com.mockdata.zipfit.candidate.service.CandidateService;
import com.mockdata.zipfit.chat.dto.ChatMessageResponse;
import com.mockdata.zipfit.chat.service.ChatService;
import com.mockdata.zipfit.chat.socket.WorkspaceSessionRegistry;
import com.mockdata.zipfit.chat.socket.WorkspaceSocketHandler.MemberOnlineChanged;
import com.mockdata.zipfit.common.event.WorkspaceEvent;
import com.mockdata.zipfit.notification.entity.Notification;
import com.mockdata.zipfit.notification.entity.NotificationType;
import com.mockdata.zipfit.recommendation.service.RecommendationService;
import com.mockdata.zipfit.tour.dto.TourResponse;
import com.mockdata.zipfit.tour.service.TourEvent;
import com.mockdata.zipfit.tour.service.TourService;
import com.mockdata.zipfit.workspace.dto.MemberResponse;
import com.mockdata.zipfit.workspace.repository.WorkspaceMemberRepository;
import com.mockdata.zipfit.workspace.service.WorkspaceEventTypes;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.IntFunction;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 커밋된 Workspace 변경으로 알림을 만든다 (NOTI-01).
 * 행위를 한 본인에게는 보내지 않고(제안), 지금 멤버에게만 보낸다.
 * 알림이 실패해도 원래 요청에는 영향을 주지 않는다.
 * 새 메시지 알림의 웹 푸시는 {@link ChatNotificationScheduler}가 묶어서 보낸다.
 * 집보기 대화는 집보기에 참여 중인 사람에게 알리지 않고, 웹 푸시는 집보기가 끝날 때 참여하지 않은 멤버에게 1번 보낸다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationTrigger {

	private final NotificationService notificationService;
	private final WorkspaceMemberRepository memberRepository;
	private final WorkspaceSessionRegistry workspaceSessions;
	private final ChatNotificationScheduler chatNotifications;
	private final TourService tourService;
	private final ChatService chatService;

	@TransactionalEventListener(fallbackExecution = true)
	public void onWorkspaceEvent(WorkspaceEvent event) {
		try {
			switch (event.type()) {
				case WorkspaceEventTypes.MEMBER_JOINED -> {
					MemberResponse member = (MemberResponse) event.data();
					notify(event, NotificationType.MEMBER_JOINED, member.userId(),
						count -> "%s님이 들어왔습니다.".formatted(member.nickname()), null, false);
				}
				case ChatService.CHAT_MESSAGE -> {
					ChatMessageResponse message = (ChatMessageResponse) event.data();
					// 집보기 대화는 지금 그 집보기를 보고 있는 참여자에게 알리지 않는다.
					Set<Long> watching = message.tour() == null ? Set.of()
						: tourService.participantUserIds(message.tour().tourId(), true);
					// 알림함과 앱 안 배지는 바로, 웹 푸시는 묶어서 보낸다.
					List<Notification> saved = record(event, NotificationType.NEW_MESSAGE,
						message.sender() == null ? null : message.sender().userId(),
						count -> "새 메시지가 %d개 있습니다.".formatted(count), null, true, watching);
					if (!saved.isEmpty()) {
						notificationService.deliverInApp(saved);
					}
					// 집보기 대화의 푸시는 집보기가 끝날 때 보낸다(TOUR_ENDED). 대화가 이어지는 중이라는 것만 남긴다.
					chatNotifications.onChatMessage(event.workspaceId(), message.tour() == null ? saved : List.of(),
						Instant.now());
				}
				case TourService.TOUR_ENDED -> notifyTourChat(event.workspaceId(), ((TourEvent.TourEnded) event.data()).tourId());
				case WorkspaceEventTypes.MEMBER_ONLINE -> {
					MemberOnlineChanged online = (MemberOnlineChanged) event.data();
					chatNotifications.onWorkspaceOpened(event.workspaceId(), online.userId());
				}
				case RecommendationService.RECOMMENDATION_COMPLETED -> notify(event, NotificationType.ANALYSIS_COMPLETED, null,
					count -> "AI 분석이 끝났습니다. 추천 위치를 확인해보세요.", null, false);
				case CandidateService.CANDIDATE_ADDED -> {
					CandidateResponse candidate = (CandidateResponse) event.data();
					notify(event, NotificationType.VOTE_NEEDED, candidate.addedBy() == null ? null : candidate.addedBy().userId(),
						count -> "후보지가 추가되었습니다: %s. 투표해주세요.".formatted(candidate.name()), candidate.candidateId(), false);
				}
				case TourService.TOUR_STARTED -> {
					TourResponse tour = (TourResponse) event.data();
					String nickname = tour.visitor().nickname();
					// 볼 후보지를 골라 시작했으면 어느 집을 보는지 함께 알린다 (TOUR-10).
					String startedMessage = tour.candidate() == null
						? "%s님이 실시간 투어를 시작했습니다.".formatted(nickname)
						: "%s님이 '%s' 실시간 투어를 시작했습니다.".formatted(nickname, tour.candidate().name());
					notify(event, NotificationType.TOUR_STARTED, tour.visitor().userId(), count -> startedMessage, tour.tourId(),
						false);
				}
				default -> {
				}
			}
		} catch (RuntimeException e) {
			log.warn("알림 처리 실패: workspaceId={}, type={}", event.workspaceId(), event.type(), e);
		}
	}

	/**
	 * @param skipViewers true면 그 Workspace 화면(소켓)을 보고 있는 멤버에게는 보내지 않는다 (새 메시지, 제안)
	 */
	private void notify(
		WorkspaceEvent event, NotificationType type, Long actorId, IntFunction<String> message, Long targetId, boolean skipViewers
	) {
		List<Notification> saved = record(event, type, actorId, message, targetId, skipViewers);
		if (!saved.isEmpty()) {
			notificationService.deliver(saved);
		}
	}

	private List<Notification> record(
		WorkspaceEvent event, NotificationType type, Long actorId, IntFunction<String> message, Long targetId, boolean skipViewers
	) {
		return record(event, type, actorId, message, targetId, skipViewers, Set.of());
	}

	/** @param excluded 받지 않을 회원 (집보기 대화를 보고 있는 참여자) */
	private List<Notification> record(
		WorkspaceEvent event, NotificationType type, Long actorId, IntFunction<String> message, Long targetId, boolean skipViewers,
		Set<Long> excluded
	) {
		List<Long> recipients = memberRepository.findUserIdsByWorkspaceId(event.workspaceId()).stream()
			.filter(userId -> !Objects.equals(userId, actorId))
			.filter(userId -> !excluded.contains(userId))
			.filter(userId -> !skipViewers || !workspaceSessions.isConnected(event.workspaceId(), userId))
			.toList();
		return notificationService.record(event.workspaceId(), type, recipients, message, targetId);
	}

	/**
	 * 집보기가 끝나면 집보기에 한 번도 참여하지 않은 멤버에게 "지민님의 집보기 대화가 n개 있습니다." 웹 푸시를 1번 보낸다.
	 * 알림함 기록은 메시지마다 이미 남았다. 지금 그룹 화면을 보고 있거나 새 메시지 알림을 이미 읽었으면 보내지 않는다.
	 */
	private void notifyTourChat(Long workspaceId, Long tourId) {
		long count = chatService.countTourMessages(tourId);
		if (count == 0) {
			return;
		}
		String text = "%s님의 집보기 대화가 %d개 있습니다.".formatted(
			tourService.findVisitorNickname(tourId).orElse("멤버"), count);
		Set<Long> joined = tourService.participantUserIds(tourId, false);
		Instant now = Instant.now();
		memberRepository.findUserIdsByWorkspaceId(workspaceId).stream()
			.filter(userId -> !joined.contains(userId))
			.filter(userId -> !workspaceSessions.isConnected(workspaceId, userId))
			.forEach(userId -> chatNotifications.pushTourSummary(workspaceId, userId, text, now));
	}
}
