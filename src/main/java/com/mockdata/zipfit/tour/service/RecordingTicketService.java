package com.mockdata.zipfit.tour.service;

import com.mockdata.zipfit.tour.dto.RecordingRequests.TicketResult;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * TOUR-08 녹화 재생 티켓. 브라우저 video 요소는 Authorization 헤더를 보낼 수 없어서, 그룹 멤버인지 확인한 뒤
 * 녹화 1건과 발급받은 회원에 묶인 티켓을 주고 화면이 영상 주소에 붙인다(?ticket=).
 * 재생·탐색할 때 Range 요청을 여러 번 보내므로 유효 시간(기본 30분) 안에는 여러 번 쓸 수 있다.
 * 요청마다 그룹 멤버인지 다시 확인하므로 그룹을 나가면 남은 시간과 관계없이 볼 수 없다.
 * 서버 메모리에만 두므로 서버를 재시작하면 사라지고, 화면이 새로 받는다(백엔드는 한 대).
 */
@Component
public class RecordingTicketService {

	private static final int TOKEN_BYTES = 32;

	private final Map<String, Ticket> tickets = new ConcurrentHashMap<>();
	private final SecureRandom random = new SecureRandom();
	private final Duration ttl;

	public RecordingTicketService(@Value("${recording.ticket-ttl:30m}") Duration ttl) {
		this.ttl = ttl;
	}

	/** 만료된 티켓은 새로 발급할 때 함께 지운다. */
	public TicketResult issue(Long recordingId, Long userId, Instant now) {
		tickets.values().removeIf(ticket -> !ticket.expiresAt().isAfter(now));
		byte[] bytes = new byte[TOKEN_BYTES];
		random.nextBytes(bytes);
		String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		Instant expiresAt = now.plus(ttl);
		tickets.put(token, new Ticket(recordingId, userId, expiresAt));
		return new TicketResult(token, expiresAt);
	}

	/** 이 녹화의 만료되지 않은 티켓이면 발급받은 회원 ID */
	public Optional<Long> userOf(String token, Long recordingId, Instant now) {
		if (token == null) {
			return Optional.empty();
		}
		Ticket ticket = tickets.get(token);
		if (ticket == null || !ticket.recordingId().equals(recordingId) || !ticket.expiresAt().isAfter(now)) {
			return Optional.empty();
		}
		return Optional.of(ticket.userId());
	}

	private record Ticket(Long recordingId, Long userId, Instant expiresAt) {
	}
}
