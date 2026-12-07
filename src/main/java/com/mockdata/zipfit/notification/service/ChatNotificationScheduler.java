package com.mockdata.zipfit.notification.service;

import com.mockdata.zipfit.chat.socket.WorkspaceSessionRegistry;
import com.mockdata.zipfit.notification.entity.Notification;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 채팅 알림의 웹 푸시를 묶어 보낸다 (NOTI-01). 알림함 기록과 앱 안 배지는 메시지마다 바로 남기고, 푸시만 여기서 미룬다.
 * <ul>
 *   <li>푸시는 (그룹, 받는 사람)마다 대기 목록에 1건만 둔다.</li>
 *   <li>그룹의 마지막 메시지 뒤 {@code quiet-period} 동안 새 메시지가 없거나, 대화가 이어져도 첫 대기 뒤 {@code max-wait}가 지나면 보낸다.</li>
 *   <li>같은 사람에게 같은 그룹의 푸시는 {@code min-interval}에 최대 1번이다.</li>
 *   <li>그 사이 그룹 화면을 열었거나 알림을 읽은 사람은 뺀다.</li>
 * </ul>
 * 대기 목록은 서버 메모리에 있어 서버를 다시 시작하면 대기 중인 푸시는 사라진다. 알림함 기록은 남는다.
 */
@Slf4j
@Component
public class ChatNotificationScheduler {

	private final NotificationService notificationService;
	private final WorkspaceSessionRegistry workspaceSessions;
	private final Duration quietPeriod;
	private final Duration maxWait;
	private final Duration minInterval;
	/** 그룹 ID → 그 그룹의 마지막 채팅 메시지 시각 */
	private final Map<Long, Instant> lastMessageAt = new ConcurrentHashMap<>();
	private final Map<Key, Pending> pending = new ConcurrentHashMap<>();
	/** 마지막으로 푸시한 시각. min-interval이 지나면 지운다. */
	private final Map<Key, Instant> lastPushedAt = new ConcurrentHashMap<>();

	public ChatNotificationScheduler(
		NotificationService notificationService,
		WorkspaceSessionRegistry workspaceSessions,
		@Value("${notification.chat.quiet-period:2m}") Duration quietPeriod,
		@Value("${notification.chat.max-wait:10m}") Duration maxWait,
		@Value("${notification.chat.min-interval:5m}") Duration minInterval
	) {
		this.notificationService = notificationService;
		this.workspaceSessions = workspaceSessions;
		this.quietPeriod = quietPeriod;
		this.maxWait = maxWait;
		this.minInterval = minInterval;
	}

	/**
	 * 채팅 메시지 1개가 커밋되면 부른다. 받는 사람이 없어도(모두 그룹 화면을 보고 있어도) 그룹의 마지막 메시지 시각은 갱신한다.
	 *
	 * @param saved 이번 메시지로 기록·갱신된 새 메시지 알림 (받는 사람마다 1건)
	 */
	public void onChatMessage(Long workspaceId, List<Notification> saved, Instant at) {
		lastMessageAt.merge(workspaceId, at, (before, now) -> now.isAfter(before) ? now : before);
		for (Notification notification : saved) {
			// 알림을 읽은 뒤 새 알림이 생겼으면 대기를 새로 시작한다.
			pending.compute(new Key(workspaceId, notification.getUserId()), (key, before) ->
				before != null && before.notificationId().equals(notification.getId())
					? before : new Pending(notification.getId(), at));
		}
	}

	/** 그룹 화면을 열었으면(그룹 소켓 첫 연결) 그 그룹의 대기 푸시를 뺀다. 열었다가 닫아도 다시 넣지 않는다. */
	public void onWorkspaceOpened(Long workspaceId, Long userId) {
		pending.remove(new Key(workspaceId, userId));
	}

	/**
	 * 집보기가 끝날 때 집보기 대화를 묶은 푸시 1번 (집보기 대화, 설계 9장 6번). 그 그룹의 읽지 않은 새 메시지 알림이 있을 때만 보낸다.
	 * 보냈으면 그 사람의 대기 푸시를 지우고 같은 그룹 푸시 간격({@code min-interval})을 이때부터 센다.
	 */
	public void pushTourSummary(Long workspaceId, Long userId, String text, Instant now) {
		Key key = new Key(workspaceId, userId);
		try {
			if (notificationService.pushUnreadMessage(workspaceId, userId, text)) {
				pending.remove(key);
				lastPushedAt.put(key, now);
			}
		} catch (RuntimeException e) {
			log.warn("집보기 대화 푸시 실패: workspaceId={}, userId={}", workspaceId, userId, e);
		}
	}

	@Scheduled(fixedDelayString = "${notification.chat.check-interval:30s}")
	public void tick() {
		check(Instant.now());
	}

	/** 보낼 때가 된 대기 푸시를 보낸다. */
	public void check(Instant now) {
		pending.forEach((key, entry) -> {
			if (!isDue(key, entry, now) || !pending.remove(key, entry)) {
				return;
			}
			try {
				// 보내기 직전에 다시 확인한다: 지금 그룹 화면을 보고 있으면 보내지 않는다. 읽음·멤버 여부는 서비스가 본다.
				if (!workspaceSessions.isConnected(key.workspaceId(), key.userId())
					&& notificationService.pushPending(entry.notificationId())) {
					lastPushedAt.put(key, now);
				}
			} catch (RuntimeException e) {
				log.warn("채팅 알림 푸시 실패: workspaceId={}, userId={}", key.workspaceId(), key.userId(), e);
			}
		});
		lastPushedAt.values().removeIf(at -> !at.plus(minInterval).isAfter(now));
		lastMessageAt.entrySet().removeIf(e -> !e.getValue().plus(maxWait).isAfter(now)
			&& pending.keySet().stream().noneMatch(key -> key.workspaceId().equals(e.getKey())));
	}

	private boolean isDue(Key key, Pending entry, Instant now) {
		Instant pushedAt = lastPushedAt.get(key);
		if (pushedAt != null && pushedAt.plus(minInterval).isAfter(now)) {
			return false;
		}
		Instant last = lastMessageAt.get(key.workspaceId());
		boolean quiet = last == null || !last.plus(quietPeriod).isAfter(now);
		boolean waitedLongEnough = !entry.since().plus(maxWait).isAfter(now);
		return quiet || waitedLongEnough;
	}

	private record Key(Long workspaceId, Long userId) {
	}

	/** @param since 이 알림으로 대기를 시작한 시각 */
	private record Pending(Long notificationId, Instant since) {
	}
}
