package com.mockdata.zipfit.chat.service;

import com.mockdata.zipfit.chat.dto.ChatMessageResponse;
import com.mockdata.zipfit.chat.dto.ChatMessageResponse.TourTag;
import com.mockdata.zipfit.chat.dto.SharedPlaceDto;
import com.mockdata.zipfit.chat.entity.ChatMessage;
import com.mockdata.zipfit.chat.repository.ChatMessageRepository;
import com.mockdata.zipfit.common.dto.CursorPage;
import com.mockdata.zipfit.common.event.UserWithdrawingEvent;
import com.mockdata.zipfit.common.event.WorkspaceDeletingEvent;
import com.mockdata.zipfit.common.event.WorkspaceEvent;
import com.mockdata.zipfit.common.exception.BusinessException;
import com.mockdata.zipfit.common.exception.ErrorCode;
import com.mockdata.zipfit.tour.dto.TourResponse;
import com.mockdata.zipfit.tour.entity.TourParticipant;
import com.mockdata.zipfit.tour.entity.TourSession;
import com.mockdata.zipfit.tour.repository.TourParticipantRepository;
import com.mockdata.zipfit.tour.repository.TourSessionRepository;
import com.mockdata.zipfit.workspace.entity.WorkspaceMember;
import com.mockdata.zipfit.workspace.service.WorkspaceAccess;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** CHAT-01 메시지 전송, CHAT-02 대화 기록 조회 */
@Service
@RequiredArgsConstructor
public class ChatService {

	public static final String CHAT_MESSAGE = "CHAT_MESSAGE";
	public static final int DEFAULT_PAGE_SIZE = 50;
	public static final int MAX_PAGE_SIZE = 100;

	private final ChatMessageRepository messageRepository;
	private final WorkspaceAccess workspaceAccess;
	private final ApplicationEventPublisher eventPublisher;
	private final TourSessionRepository tourRepository;
	private final TourParticipantRepository participantRepository;

	/** 그룹 화면에서 보낸 메시지. {@link #send(Long, Long, String, String, Long)}에서 tourId가 null인 경우다. */
	@Transactional
	public SendResult send(Long workspaceId, Long userId, String clientMessageId, String content) {
		return send(workspaceId, userId, clientMessageId, content, null);
	}

	/**
	 * 저장한 뒤 커밋되면 CHAT_MESSAGE로 멤버 전원에게 보낸다.
	 * 같은 clientMessageId로 다시 보내면 새로 저장하지 않고 기존 메시지를 돌려준다(created = false).
	 *
	 * @param tourId 집보기 화면에서 보냈으면 그 투어 ID(집보기 대화). 같은 그룹의 진행 중인 투어에 지금 참여 중이어야 한다
	 */
	@Transactional
	public SendResult send(Long workspaceId, Long userId, String clientMessageId, String content, Long tourId) {
		return send(workspaceId, userId, clientMessageId, content, tourId, null);
	}

	/**
	 * 집 주소 카드(place)를 함께 보낸다. 카드 값이 비었거나 범위를 벗어나면 INVALID_SOCKET_MESSAGE.
	 */
	@Transactional
	public SendResult send(Long workspaceId, Long userId, String clientMessageId, String content, Long tourId,
		SharedPlaceDto place) {
		// 메시지 저장·응답에 Workspace와 작성자가 필요하므로 멤버와 함께 한 번에 가져온다.
		WorkspaceMember member = workspaceAccess.requireMemberWithWorkspaceAndUser(workspaceId, userId);
		if (clientMessageId == null || clientMessageId.isBlank()
			|| clientMessageId.length() > ChatMessage.CLIENT_MESSAGE_ID_MAX_LENGTH) {
			throw new BusinessException(ErrorCode.INVALID_SOCKET_MESSAGE);
		}
		Optional<ChatMessage> existing = messageRepository.findByWorkspaceIdAndSenderIdAndClientMessageId(
			workspaceId, userId, clientMessageId
		);
		if (existing.isPresent()) {
			return new SendResult(toResponses(List.of(existing.get())).getFirst(), false);
		}
		if (content == null || content.isBlank()) {
			throw new BusinessException(ErrorCode.EMPTY_MESSAGE);
		}
		if (content.length() > ChatMessage.CONTENT_MAX_LENGTH) {
			throw new BusinessException(ErrorCode.MESSAGE_TOO_LONG);
		}
		if (place != null && !place.valid()) {
			throw new BusinessException(ErrorCode.INVALID_SOCKET_MESSAGE);
		}
		TourTag tour = tourId == null ? null : tagOf(requireTourParticipant(workspaceId, tourId, userId));

		ChatMessage message = messageRepository.saveAndFlush(
			new ChatMessage(member.getWorkspace(), member.getUser(), clientMessageId, content, tourId,
				place == null ? null : place.toEntity())
		);
		member.getWorkspace().touch(Instant.now());
		ChatMessageResponse response = ChatMessageResponse.of(message, tour);
		eventPublisher.publishEvent(new WorkspaceEvent(workspaceId, CHAT_MESSAGE, response));
		return new SendResult(response, true);
	}

	/**
	 * CHAT-02 시간순(오래된 것 → 최신) 커서 페이지.
	 * <ul>
	 *   <li>커서 없음: 최신 size개. nextCursor는 더 이전 기록을 받을 before 값이다.</li>
	 *   <li>before: 그 메시지보다 이전 size개. nextCursor는 다음 before 값이다.</li>
	 *   <li>after: 재연결 뒤 놓친 메시지 size개. nextCursor는 다음 after 값이다.</li>
	 * </ul>
	 */
	@Transactional(readOnly = true)
	public CursorPage<ChatMessageResponse> getMessages(Long workspaceId, Long userId, Long before, Long after, int size) {
		workspaceAccess.requireMember(workspaceId, userId);
		if (before != null && after != null) {
			throw new BusinessException(ErrorCode.INVALID_INPUT, "before와 after는 함께 보낼 수 없습니다.");
		}
		PageRequest limit = PageRequest.ofSize(size + 1);

		if (after != null) {
			List<ChatMessage> rows = messageRepository.findByWorkspaceIdAndIdGreaterThanOrderByIdAsc(workspaceId, after, limit);
			boolean hasNext = rows.size() > size;
			List<ChatMessage> page = hasNext ? rows.subList(0, size) : rows;
			return toPage(page, hasNext, hasNext ? page.getLast().getId() : null);
		}

		List<ChatMessage> rows = before == null
			? messageRepository.findByWorkspaceIdOrderByIdDesc(workspaceId, limit)
			: messageRepository.findByWorkspaceIdAndIdLessThanOrderByIdDesc(workspaceId, before, limit);
		boolean hasNext = rows.size() > size;
		List<ChatMessage> page = new ArrayList<>(hasNext ? rows.subList(0, size) : rows);
		Collections.reverse(page);
		return toPage(page, hasNext, hasNext ? page.getFirst().getId() : null);
	}

	/** 다시보기 대화(TOUR-08): 그 집보기에서 보낸 메시지를 오래된 것부터. 탈퇴한 회원의 메시지는 내용 없이 deleted로 담는다. */
	@Transactional(readOnly = true)
	public List<ChatMessageResponse> getTourMessages(Long tourId) {
		return toResponses(messageRepository.findByTourIdOrderByIdAsc(tourId));
	}

	/** 집보기가 끝날 때 알림(NOTI-01)에 쓸 집보기 대화 수. 탈퇴한 회원의 메시지는 세지 않는다. */
	@Transactional(readOnly = true)
	public long countTourMessages(Long tourId) {
		return messageRepository.countByTourIdAndDeletedFalse(tourId);
	}

	/** AI 분석(REC-01)에서 대화 기록이 있는지 확인할 때 쓴다. */
	@Transactional(readOnly = true)
	public boolean hasMessages(Long workspaceId) {
		return messageRepository.existsByWorkspaceId(workspaceId);
	}

	/**
	 * AI 분석(REC-01)의 입력. 최근 limit개를 오래된 것부터 돌려준다. 탈퇴한 회원의 메시지는 뺀다.
	 * 집보기 대화도 포함하고 어느 집보기에서 보냈는지 붙인다 (집보기 중에 바뀐 마음도 조건이 된다).
	 */
	@Transactional(readOnly = true)
	public List<ConversationLine> getConversation(Long workspaceId, int limit) {
		List<ChatMessage> rows =
			messageRepository.findByWorkspaceIdAndDeletedFalseOrderByIdDesc(workspaceId, PageRequest.ofSize(limit));
		Map<Long, TourTag> tags = tourTags(rows);
		List<ConversationLine> lines = new ArrayList<>(rows.stream()
			.map(m -> new ConversationLine(m.getSender().getId(), m.getContent(), m.getCreatedAt(),
				m.getTourId() == null ? null : tags.get(m.getTourId())))
			.toList());
		Collections.reverse(lines);
		return lines;
	}

	/** WS-04 Workspace 삭제 시 대화 원본을 파기한다 (NFR-016). */
	@EventListener
	@Transactional
	public void onWorkspaceDeleting(WorkspaceDeletingEvent event) {
		messageRepository.deleteAllByWorkspaceId(event.workspaceId());
	}

	/** AUTH-06 탈퇴한 회원이 쓴 메시지의 내용을 지운다 (NFR-016). */
	@EventListener
	@Transactional
	public void onUserWithdrawing(UserWithdrawingEvent event) {
		messageRepository.anonymizeBySenderId(event.userId());
	}

	/**
	 * 집보기 대화: 같은 그룹의 진행 중인 투어에 지금 참여 중인 사람만 보낸다. 다른 그룹의 투어는 없는 것으로 본다.
	 * 투어가 끝나는 것과 동시에 보내면 끝난 직후에 저장될 수 있다 (잠그지 않음).
	 */
	private TourSession requireTourParticipant(Long workspaceId, Long tourId, Long userId) {
		TourSession tour = tourRepository.findById(tourId)
			.filter(t -> t.getWorkspace().getId().equals(workspaceId))
			.orElseThrow(() -> new BusinessException(ErrorCode.TOUR_NOT_FOUND));
		if (!tour.isInProgress()) {
			throw new BusinessException(ErrorCode.TOUR_NOT_IN_PROGRESS);
		}
		participantRepository.findByTourIdAndUserId(tourId, userId)
			.filter(TourParticipant::isActive)
			.orElseThrow(() -> new BusinessException(ErrorCode.NOT_TOUR_PARTICIPANT));
		return tour;
	}

	/** 집보기 메시지의 투어 정보를 한 번에 읽어 붙인다. */
	private List<ChatMessageResponse> toResponses(List<ChatMessage> messages) {
		Map<Long, TourTag> tags = tourTags(messages);
		return messages.stream()
			.map(m -> ChatMessageResponse.of(m, m.getTourId() == null ? null : tags.get(m.getTourId())))
			.toList();
	}

	/** 메시지들의 투어 ID → 투어 정보. 투어 이력이 없으면 ID만 담는다. */
	Map<Long, TourTag> tourTags(Collection<ChatMessage> messages) {
		List<Long> tourIds = messages.stream().map(ChatMessage::getTourId).filter(Objects::nonNull).distinct().toList();
		if (tourIds.isEmpty()) {
			return Map.of();
		}
		Map<Long, TourTag> tags = tourRepository.findAllById(tourIds).stream()
			.collect(Collectors.toMap(TourSession::getId, ChatService::tagOf));
		return tourIds.stream().collect(Collectors.toMap(Function.identity(),
			id -> tags.getOrDefault(id, new TourTag(id, null, null))));
	}

	private static TourTag tagOf(TourSession tour) {
		return new TourTag(tour.getId(),
			new TourResponse.Visitor(tour.getVisitorUserId(), tour.getVisitorNickname()),
			tour.getCandidateId() == null ? null : new TourResponse.TourCandidate(tour.getCandidateId(), tour.getCandidateName()));
	}

	private CursorPage<ChatMessageResponse> toPage(List<ChatMessage> page, boolean hasNext, Long nextCursor) {
		return new CursorPage<>(
			toResponses(page),
			nextCursor == null ? null : nextCursor.toString(),
			hasNext
		);
	}

	public record SendResult(ChatMessageResponse message, boolean created) {
	}

	/** @param tour 집보기 화면에서 보낸 메시지면 그 집보기, 아니면 null */
	public record ConversationLine(Long senderId, String content, Instant sentAt, TourTag tour) {
	}
}
