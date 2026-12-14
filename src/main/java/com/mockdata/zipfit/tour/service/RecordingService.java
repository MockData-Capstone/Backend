package com.mockdata.zipfit.tour.service;

import com.mockdata.zipfit.chat.service.ChatService;
import com.mockdata.zipfit.common.event.UserWithdrawingEvent;
import com.mockdata.zipfit.common.event.WorkspaceDeletingEvent;
import com.mockdata.zipfit.common.exception.BusinessException;
import com.mockdata.zipfit.common.exception.ErrorCode;
import com.mockdata.zipfit.tour.dto.RecordingRequests.ChunkResult;
import com.mockdata.zipfit.tour.dto.RecordingRequests.SegmentResult;
import com.mockdata.zipfit.tour.dto.RecordingRequests.TicketResult;
import com.mockdata.zipfit.tour.dto.RecordingMessageResponse;
import com.mockdata.zipfit.tour.dto.RecordingResponse;
import com.mockdata.zipfit.tour.dto.TourResponse;
import com.mockdata.zipfit.tour.entity.RecordingChunk;
import com.mockdata.zipfit.tour.entity.RecordingConsent;
import com.mockdata.zipfit.tour.entity.RecordingSegment;
import com.mockdata.zipfit.tour.entity.RecordingEnums.RecordingEndReason;
import com.mockdata.zipfit.tour.entity.RecordingEnums.RecordingStatus;
import com.mockdata.zipfit.tour.entity.TourRecording;
import com.mockdata.zipfit.tour.entity.TourSession;
import com.mockdata.zipfit.tour.repository.RecordingChunkRepository;
import com.mockdata.zipfit.tour.repository.RecordingChunkRepository.ChunkSize;
import com.mockdata.zipfit.tour.repository.RecordingConsentRepository;
import com.mockdata.zipfit.tour.repository.RecordingSegmentRepository;
import com.mockdata.zipfit.tour.repository.TourRecordingRepository;
import com.mockdata.zipfit.tour.repository.TourSessionRepository;
import com.mockdata.zipfit.workspace.entity.WorkspaceMember;
import com.mockdata.zipfit.workspace.service.WorkspaceAccess;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.unit.DataSize;

/**
 * TOUR-07~09 투어 녹화.
 * <ol>
 *   <li>투어를 시작하면 녹화를 만든다(RECORDING). 시작한 사람은 시작 버튼의 안내로 동의한다.
 *       녹화는 투어가 끝날 때까지 이어지고 중간에 멈추거나 동의를 철회하지 않는다.</li>
 *   <li>녹화 중에 들어오거나 다시 들어오는 사람은 참여할 때 동의해야 한다(참여=동의).</li>
 *   <li>지금 호스트 화면이 녹화를 시작할 때 구간을 열고, 구간마다 조각을 0번부터 올린다. 화면을 새로 열거나
 *       호스트를 넘기면(TOUR-11) 다음 구간을 연다.</li>
 *   <li>조각은 암호화해 DB에 저장하고({@link RecordingVault}, recording_chunk) 그룹 멤버만 구간 단위로 본다.
 *       보관 기간(기본 30일)이 지나면 지운다.</li>
 * </ol>
 * 상태가 바뀔 때마다 시그널링 방에 RECORDING_UPDATED를 보낸다. 잠금 순서는 투어 → 녹화다.
 */
@Slf4j
@Service
public class RecordingService {

	public static final String PURPOSE = "그룹 멤버가 집보기를 다시 보며 후보지를 비교하기 위해";
	/** 동의 팝업 문구 버전. 목적·보관 기간 안내를 바꾸면 올린다. 2026-12-06: 자동 녹화, 중간 중지 없음 */
	public static final String NOTICE_VERSION = "2026-12-06";

	private final TourRecordingRepository recordingRepository;
	private final RecordingSegmentRepository segmentRepository;
	private final RecordingChunkRepository chunkRepository;
	private final RecordingConsentRepository consentRepository;
	private final TourSessionRepository tourRepository;
	private final WorkspaceAccess workspaceAccess;
	private final RecordingVault vault;
	private final RecordingTicketService ticketService;
	private final ChatService chatService;
	private final ApplicationEventPublisher eventPublisher;
	private final TransactionTemplate transactionTemplate;
	/** AUTH-06 탈퇴한 회원의 녹화를 응답 뒤에 하나씩 지운다. */
	private final ExecutorService purgePool = Executors.newSingleThreadExecutor(task -> {
		Thread thread = new Thread(task, "recording-purge");
		thread.setDaemon(true);
		return thread;
	});
	private final Duration retention;
	private final Duration uploadGrace;
	private final long maxBytes;
	private final long totalLimitBytes;
	private final int maxChunkBytes;

	public RecordingService(
		TourRecordingRepository recordingRepository,
		RecordingSegmentRepository segmentRepository,
		RecordingChunkRepository chunkRepository,
		RecordingConsentRepository consentRepository,
		TourSessionRepository tourRepository,
		WorkspaceAccess workspaceAccess,
		RecordingVault vault,
		RecordingTicketService ticketService,
		ChatService chatService,
		ApplicationEventPublisher eventPublisher,
		PlatformTransactionManager transactionManager,
		@Value("${recording.retention:30d}") Duration retention,
		@Value("${recording.upload-grace:2m}") Duration uploadGrace,
		@Value("${recording.max-size:4GB}") DataSize maxSize,
		@Value("${recording.total-limit:10GB}") DataSize totalLimit,
		@Value("${recording.max-chunk-size:10MB}") DataSize maxChunkSize
	) {
		this.recordingRepository = recordingRepository;
		this.segmentRepository = segmentRepository;
		this.chunkRepository = chunkRepository;
		this.consentRepository = consentRepository;
		this.tourRepository = tourRepository;
		this.workspaceAccess = workspaceAccess;
		this.vault = vault;
		this.ticketService = ticketService;
		this.chatService = chatService;
		this.eventPublisher = eventPublisher;
		this.transactionTemplate = new TransactionTemplate(transactionManager);
		this.retention = retention;
		this.uploadGrace = uploadGrace;
		this.maxBytes = maxSize.toBytes();
		this.totalLimitBytes = totalLimit.toBytes();
		this.maxChunkBytes = (int) maxChunkSize.toBytes();
	}

	/**
	 * TOUR-07 투어를 시작하면 녹화를 만들고 시작한 사람의 동의를 남긴다. 투어 행을 저장한 같은 transaction에서 부른다.
	 * 녹화 형식은 화면이 첫 구간을 열 때 받는다. 남아 있는 녹화의 합계가 상한 이상이면 녹화 없이 시작한다
	 * (화면은 {@link #isSkipped}로 "저장 공간이 부족해 녹화되지 않아요"를 보여 준다).
	 */
	@Transactional
	public void startForTour(TourSession tour, Long userId, String nickname) {
		long total = recordingRepository.sumSizeBytes();
		if (total >= totalLimitBytes) {
			log.warn("녹화 합계 {}바이트가 상한 {}바이트 이상이라 투어 {}를 녹화 없이 시작한다.", total, totalLimitBytes, tour.getId());
			return;
		}
		Instant now = Instant.now();
		TourRecording recording = recordingRepository.save(new TourRecording(tour, userId, nickname, retention, now));
		RecordingConsent consent = new RecordingConsent(recording.getId(), userId, nickname, NOTICE_VERSION, now);
		consent.respond(true, now);
		consentRepository.save(consent);
	}

	/**
	 * TOUR-07 지금 호스트 화면이 녹화를 시작할 때 구간을 연다. 열려 있던 구간은 닫는다(화면을 새로 연 경우).
	 * 닫힌 구간도 잠깐은 늦게 온 조각을 받는다. 첫 구간의 형식을 녹화에도 남긴다. 구간에는 녹화하는 호스트의 닉네임을 남긴다.
	 */
	@Transactional
	public SegmentResult openSegment(Long recordingId, Long userId, String mimeType) {
		Long tourId = recordingRepository.findTourIdById(recordingId)
			.orElseThrow(() -> new BusinessException(ErrorCode.RECORDING_NOT_FOUND));
		TourSession tour = lockInProgressTour(tourId, userId);
		if (!tour.isHost(userId)) {
			throw new BusinessException(ErrorCode.ONLY_VISITOR_ALLOWED);
		}
		TourRecording recording = recordingRepository.findForUpdate(recordingId)
			.filter(r -> r.getStatus() == RecordingStatus.RECORDING)
			.orElseThrow(() -> new BusinessException(ErrorCode.RECORDING_NOT_ACTIVE));
		Instant now = Instant.now();
		Optional<RecordingSegment> last = segmentRepository.findFirstByRecordingIdOrderBySegmentNoDesc(recordingId);
		last.ifPresent(segment -> segment.close(now));
		int segmentNo = last.map(segment -> segment.getSegmentNo() + 1).orElse(0);
		segmentRepository.save(new RecordingSegment(recordingId, segmentNo, userId, tour.currentHostNickname(), mimeType, now));
		recording.recordFormat(mimeType);
		return new SegmentResult(segmentNo);
	}

	/**
	 * TOUR-07 구간을 녹화하는 기기가 조각을 순서대로 올린다. 이미 받은 순번은 무시한다(응답을 못 받고 다시 보낸 경우).
	 * 구간이 닫힌 직후 잠깐은 마지막 조각을 받는다. 최대 크기를 넘으면 녹화를 끝내고(저장) 409를 보낸다.
	 * 다른 검사는 저장하기 전에 하므로 BusinessException이어도 rollback하지 않는다.
	 */
	@Transactional(noRollbackFor = BusinessException.class)
	public ChunkResult appendChunk(Long recordingId, int segmentNo, Long userId, int seq, InputStream body)
		throws IOException {
		TourRecording recording = recordingRepository.findForUpdate(recordingId)
			.orElseThrow(() -> new BusinessException(ErrorCode.RECORDING_NOT_FOUND));
		RecordingSegment segment = segmentRepository.findByRecordingIdAndSegmentNo(recordingId, segmentNo)
			.orElseThrow(() -> new BusinessException(ErrorCode.RECORDING_NOT_FOUND));
		if (!segment.isRecorder(userId)) {
			throw new BusinessException(ErrorCode.ONLY_RECORDER_ALLOWED);
		}
		Instant now = Instant.now();
		if (seq < segment.getChunkCount()) {
			return new ChunkResult(segment.getChunkCount(), segment.getSizeBytes());
		}
		if (!segment.acceptsChunks(now, uploadGrace)) {
			throw new BusinessException(ErrorCode.RECORDING_NOT_ACTIVE);
		}
		if (seq > segment.getChunkCount()) {
			throw new BusinessException(ErrorCode.RECORDING_CHUNK_OUT_OF_ORDER);
		}
		byte[] bytes = body.readNBytes(maxChunkBytes + 1);
		if (bytes.length == 0) {
			throw new BusinessException(ErrorCode.INVALID_INPUT);
		}
		if (bytes.length > maxChunkBytes) {
			throw new BusinessException(ErrorCode.RECORDING_CHUNK_TOO_LARGE);
		}
		if (recording.getSizeBytes() + bytes.length > maxBytes) {
			if (recording.isActive()) {
				finish(recording, RecordingEndReason.SIZE_LIMIT, now);
				publish(recording);
			}
			throw new BusinessException(ErrorCode.RECORDING_TOO_LARGE);
		}
		chunkRepository.save(new RecordingChunk(recordingId, segmentNo, seq, bytes.length,
			vault.encrypt(recording.getStorageKey(), segmentNo, seq, bytes)));
		segment.appendChunk(bytes.length, now);
		recording.appendChunk(bytes.length);
		return new ChunkResult(segment.getChunkCount(), segment.getSizeBytes());
	}

	/** TOUR-08 다시 볼 수 있는 녹화 (최신순). 그룹 멤버만 본다. */
	@Transactional(readOnly = true)
	public List<RecordingResponse> list(Long workspaceId, Long userId) {
		workspaceAccess.requireMember(workspaceId, userId);
		List<TourRecording> recordings = recordingRepository
			.findAllByWorkspaceIdAndStatusAndChunkCountGreaterThanOrderByIdDesc(workspaceId, RecordingStatus.COMPLETED, 0);
		List<Long> recordingIds = recordings.stream().map(TourRecording::getId).toList();
		Map<Long, List<RecordingConsent>> consents = consentRepository.findAllByRecordingIdInOrderByIdAsc(recordingIds).stream()
			.collect(Collectors.groupingBy(RecordingConsent::getRecordingId));
		Map<Long, List<RecordingSegment>> segments = segmentRepository.findAllByRecordingIdInOrderBySegmentNoAsc(recordingIds)
			.stream()
			.collect(Collectors.groupingBy(RecordingSegment::getRecordingId));
		Map<Long, TourSession> tours = tourRepository.findAllById(recordings.stream().map(TourRecording::getTourId).toList())
			.stream()
			.collect(Collectors.toMap(TourSession::getId, t -> t));
		return recordings.stream()
			.map(r -> toResponse(r, candidateOf(tours.get(r.getTourId())), consents.getOrDefault(r.getId(), List.of()),
				segments.getOrDefault(r.getId(), List.of())))
			.toList();
	}

	/**
	 * TOUR-08 다시보기 대화 (그룹 멤버, 다시 볼 수 있는 녹화). 그 집보기에서 보낸 메시지를 시간순으로,
	 * 녹화 시작부터 지난 시간과 함께 준다. 영상 파일에는 넣지 않는다.
	 */
	@Transactional(readOnly = true)
	public List<RecordingMessageResponse> getMessages(Long recordingId, Long userId) {
		TourRecording recording = requirePlayable(recordingId, userId);
		Instant start = recording.getStartedAt() == null ? recording.getRequestedAt() : recording.getStartedAt();
		return chatService.getTourMessages(recording.getTourId()).stream()
			.map(m -> new RecordingMessageResponse(m.messageId(), m.sender(), m.content(), m.deleted(), m.createdAt(),
				Duration.between(start, m.createdAt()).toMillis()))
			.toList();
	}

	/** TOUR-08 끝난 녹화를 볼 재생 티켓을 그룹 멤버에게 준다. 녹화 1건의 모든 구간에 쓴다. */
	@Transactional(readOnly = true)
	public TicketResult issueTicket(Long recordingId, Long userId) {
		requirePlayable(recordingId, userId);
		return ticketService.issue(recordingId, userId, Instant.now());
	}

	/**
	 * TOUR-08 구간 영상을 연다. 티켓을 받은 회원이 지금도 그룹 멤버인지 다시 확인한다. 조각 내용은 읽지 않고 크기만 모은다.
	 * 구간 행이 없는 녹화는 DB 저장 전에 디스크에 저장한 옛 녹화라 0번 구간 하나로 본다.
	 */
	@Transactional(readOnly = true)
	public SegmentVideo openSegmentVideo(Long recordingId, int segmentNo, String ticket) {
		Long userId = ticketService.userOf(ticket, recordingId, Instant.now())
			.orElseThrow(() -> new BusinessException(ErrorCode.RECORDING_TICKET_INVALID));
		TourRecording recording = requirePlayable(recordingId, userId);
		Optional<RecordingSegment> segment = segmentRepository.findByRecordingIdAndSegmentNo(recordingId, segmentNo);
		if (segment.isEmpty()) {
			if (segmentNo != 0 || segmentRepository.findFirstByRecordingIdOrderBySegmentNoDesc(recordingId).isPresent()) {
				throw new BusinessException(ErrorCode.RECORDING_NOT_FOUND);
			}
			return openLegacyVideo(recording);
		}
		if (segment.get().getChunkCount() == 0) {
			throw new BusinessException(ErrorCode.RECORDING_NOT_FOUND);
		}
		// 매일 백업 파일에는 조각 내용이 없어서, 백업으로 되살린 녹화는 목록에는 있어도 조각이 없다.
		int[] sizes = chunkRepository.findSizes(recordingId, segmentNo).stream().mapToInt(ChunkSize::getPlainSize).toArray();
		if (sizes.length == 0) {
			throw new BusinessException(ErrorCode.RECORDING_VIDEO_MISSING);
		}
		return new SegmentVideo(recordingId, recording.getStorageKey(), segmentNo, baseType(segment.get().getMimeType()),
			sizes, false);
	}

	private TourRecording requirePlayable(Long recordingId, Long userId) {
		TourRecording recording = recordingRepository.findById(recordingId)
			.filter(TourRecording::isPlayable)
			.orElseThrow(() -> new BusinessException(ErrorCode.RECORDING_NOT_FOUND));
		workspaceAccess.requireMember(recording.getWorkspaceId(), userId);
		return recording;
	}

	private SegmentVideo openLegacyVideo(TourRecording recording) {
		if (!vault.exists(recording.getStorageKey())) {
			throw new BusinessException(ErrorCode.RECORDING_VIDEO_MISSING);
		}
		int[] sizes = new int[recording.getChunkCount()];
		for (int seq = 0; seq < sizes.length; seq++) {
			sizes[seq] = vault.legacyPlainSize(recording.getStorageKey(), seq);
		}
		return new SegmentVideo(recording.getId(), recording.getStorageKey(), 0, baseType(recording.getMimeType()), sizes,
			true);
	}

	/**
	 * TOUR-08 구간 영상의 start~end(바이트, 끝 포함)를 복호화해 쓴다. 걸치는 조각만 하나씩 읽어 한 번에 조각 하나만 메모리에 둔다.
	 * 오래 걸릴 수 있어 transaction 없이 부르고, 조각마다 짧게 읽는다.
	 */
	public void writeRange(SegmentVideo video, long start, long end, OutputStream out) throws IOException {
		long offset = 0;
		for (int seq = 0; seq < video.sizes().length && offset <= end; seq++) {
			int size = video.sizes()[seq];
			if (offset + size > start) {
				byte[] plain = readChunk(video, seq);
				int from = (int) Math.max(0, start - offset);
				int to = (int) Math.min(size - 1, end - offset);
				out.write(plain, from, to - from + 1);
			}
			offset += size;
		}
		out.flush();
	}

	private byte[] readChunk(SegmentVideo video, int seq) {
		if (video.legacy()) {
			return vault.readLegacy(video.storageKey(), seq);
		}
		byte[] stored = chunkRepository.findData(video.recordingId(), video.segmentNo(), seq);
		if (stored == null) {
			throw new BusinessException(ErrorCode.RECORDING_VIDEO_MISSING);
		}
		return vault.decrypt(video.storageKey(), video.segmentNo(), seq, stored);
	}

	/** TOUR-09 녹화를 시작한 집보기 호스트, 녹화에 동의한 참여자, 그룹 호스트가 지운다. 끝나기 전에는 지울 수 없다(먼저 멈춘다). */
	@Transactional
	public void delete(Long recordingId, Long userId) {
		// 이미 지우는 중인 녹화(DELETING)는 없는 것으로 본다.
		TourRecording recording = recordingRepository.findForUpdate(recordingId)
			.filter(r -> r.getStatus() != RecordingStatus.DELETING)
			.orElseThrow(() -> new BusinessException(ErrorCode.RECORDING_NOT_FOUND));
		WorkspaceMember member = workspaceAccess.requireMember(recording.getWorkspaceId(), userId);
		if (recording.isActive()) {
			throw new BusinessException(ErrorCode.RECORDING_IN_PROGRESS);
		}
		boolean allowed = recording.isRecorder(userId) || member.isHost()
			|| consentRepository.findByRecordingIdAndUserId(recordingId, userId).map(RecordingConsent::isAgreed).orElse(false);
		if (!allowed) {
			throw new BusinessException(ErrorCode.RECORDING_DELETE_FORBIDDEN);
		}
		deleteAll(List.of(recording));
	}

	/** TOUR-09 보관 기간이 지난 녹화를 동의 기록과 함께 지운다. */
	@Transactional
	public int deleteExpired(Instant now) {
		List<TourRecording> expired = recordingRepository.findAllByExpiresAtLessThanEqual(now).stream()
			.filter(r -> !r.isActive() && r.getStatus() != RecordingStatus.DELETING)
			.toList();
		deleteAll(expired);
		return expired.size();
	}

	/**
	 * TOUR-11 호스트를 넘기면 넘긴 사람의 열린 구간을 닫는다. 투어 행을 잠근 상태에서 부른다.
	 * 다음 구간은 새 호스트 기기가 녹화를 시작하며 연다. 닫힌 구간도 잠깐은 넘긴 사람 기기의 늦은 조각을 받는다.
	 */
	@Transactional
	public void closeOpenSegment(Long tourId, Instant now) {
		recordingRepository.findActiveForUpdate(tourId).ifPresent(recording ->
			segmentRepository.findFirstByRecordingIdOrderBySegmentNoDesc(recording.getId())
				.ifPresent(segment -> segment.close(now)));
	}

	/** TOUR-03 저장 공간이 모자라 녹화 없이 시작한 투어인지 (이 투어의 녹화 행이 없음) */
	@Transactional(readOnly = true)
	public boolean isSkipped(Long tourId) {
		return !recordingRepository.existsByTourId(tourId);
	}

	/** TOUR-03 투어 상태에 붙이는 진행 중인 녹화 */
	@Transactional(readOnly = true)
	public Optional<RecordingResponse> findActive(Long tourId) {
		return recordingRepository.findByActiveTourId(tourId).map(this::toResponse);
	}

	/**
	 * TOUR-02 녹화 중인 투어에 들어오려면 동의해야 한다. 투어 행을 잠근 상태에서 부른다.
	 * 이미 동의한 사람(새로고침 등)은 다시 묻지 않는다.
	 */
	@Transactional
	public void requireJoinConsent(Long tourId, Long userId, String nickname, boolean consent) {
		Optional<TourRecording> active = recordingRepository.findActiveForUpdate(tourId);
		if (active.isEmpty()) {
			return;
		}
		TourRecording recording = active.get();
		Optional<RecordingConsent> existing = consentRepository.findByRecordingIdAndUserId(recording.getId(), userId);
		if (existing.map(RecordingConsent::isAgreed).orElse(false)) {
			return;
		}
		if (!consent) {
			throw new BusinessException(ErrorCode.RECORDING_CONSENT_REQUIRED);
		}
		Instant now = Instant.now();
		existing.orElseGet(() -> consentRepository.save(new RecordingConsent(recording.getId(), userId, nickname,
			NOTICE_VERSION, now))).respond(true, now);
		consentRepository.flush();
		publish(recording);
	}

	/** 투어가 끝나면 녹화도 끝낸다. */
	@EventListener
	@Transactional
	public void onTourEvent(TourEvent event) {
		if (TourEvent.TOUR_ENDED.equals(event.type())) {
			recordingRepository.findActiveForUpdate(event.tourId()).ifPresent(r -> {
				finish(r, RecordingEndReason.TOUR_ENDED, Instant.now());
				publish(r);
			});
		}
	}

	/** WS-04 Workspace의 녹화를 조각까지 지운다. 조각은 Workspace 삭제가 커밋된 뒤 백그라운드에서 지운다. */
	@EventListener
	@Transactional
	public void onWorkspaceDeleting(WorkspaceDeletingEvent event) {
		purgeLater(recordingRepository.findAllByWorkspaceId(event.workspaceId()).stream().map(TourRecording::getId).toList());
	}

	/** AUTH-06 탈퇴한 회원이 녹화한 영상을 지운다. 첫 구간 녹화자이거나 한 구간이라도 녹화했으면 녹화 전체를 지운다. */
	@EventListener
	@Transactional
	public void onUserWithdrawing(UserWithdrawingEvent event) {
		Set<Long> ids = new LinkedHashSet<>();
		recordingRepository.findAllByRecorderUserId(event.userId()).forEach(r -> ids.add(r.getId()));
		ids.addAll(segmentRepository.findRecordingIdsByRecorderUserId(event.userId()));
		purgeLater(ids);
	}

	/**
	 * 영상 조각(bytea)을 지우는 데 수십 초가 걸려서, 탈퇴·Workspace 삭제 transaction에서는 DELETING으로만 바꾸고
	 * (목록·재생에서 바로 빠진다) 커밋된 뒤 백그라운드에서 지운다. 그 사이 서버가 멈추면 {@link RecordingScheduler}가 남은 것을 지운다.
	 * 회원·투어·Workspace 행이 먼저 지워지면 녹화의 그 칸은 DB가 비운다(V5, SET NULL).
	 */
	private void purgeLater(Collection<Long> recordingIds) {
		if (recordingIds.isEmpty()) {
			return;
		}
		recordingRepository.markDeleting(recordingIds, RecordingStatus.DELETING);
		TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
			@Override
			public void afterCommit() {
				purgePool.execute(() -> {
					try {
						purgeDeleting();
					} catch (RuntimeException e) {
						log.warn("지울 녹화(DELETING) 삭제 실패. 정리 스케줄러가 다시 지운다.", e);
					}
				});
			}
		});
	}

	/**
	 * AUTH-06·WS-04 DELETING 녹화를 조각까지 지우고 지운 개수를 알려준다. 녹화마다 짧은 transaction으로 잠가 지워서,
	 * 백그라운드와 스케줄러가 겹쳐도 같은 녹화를 두 번 지우지 않는다.
	 */
	public int purgeDeleting() {
		int purged = 0;
		for (TourRecording pending : recordingRepository.findAllByStatus(RecordingStatus.DELETING)) {
			Boolean deleted = transactionTemplate.execute(status -> recordingRepository.findForUpdate(pending.getId())
				.filter(r -> r.getStatus() == RecordingStatus.DELETING)
				.map(r -> {
					deleteAll(List.of(r));
					return true;
				})
				.orElse(false));
			if (Boolean.TRUE.equals(deleted)) {
				purged++;
			}
		}
		return purged;
	}

	/** 녹화를 끝내고 열려 있는 구간을 닫는다. 닫힌 구간도 잠깐은 늦게 온 조각을 받는다. */
	private void finish(TourRecording recording, RecordingEndReason reason, Instant now) {
		recording.finish(reason, now);
		segmentRepository.findFirstByRecordingIdOrderBySegmentNoDesc(recording.getId())
			.ifPresent(segment -> segment.close(now));
	}

	/** 조각·구간·동의 기록·녹화 행을 지운다. 옛 디스크 녹화는 파일도 지운다. */
	private void deleteAll(List<TourRecording> recordings) {
		if (recordings.isEmpty()) {
			return;
		}
		List<String> storageKeys = recordings.stream().map(TourRecording::getStorageKey).toList();
		List<Long> recordingIds = recordings.stream().map(TourRecording::getId).toList();
		chunkRepository.deleteAllByRecordingIdIn(recordingIds);
		segmentRepository.deleteAllByRecordingIdIn(recordingIds);
		consentRepository.deleteAllByRecordingIdIn(recordingIds);
		recordingRepository.deleteAll(recordings);
		recordingRepository.flush();
		// 행 삭제가 커밋된 뒤에 옛 디스크 파일을 지운다(롤백되면 파일은 남는다).
		Runnable deleteFiles = () -> storageKeys.forEach(vault::deleteAll);
		if (TransactionSynchronizationManager.isSynchronizationActive()) {
			TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
				@Override
				public void afterCommit() {
					deleteFiles.run();
				}
			});
		} else {
			deleteFiles.run();
		}
	}

	private TourSession lockInProgressTour(Long tourId, Long userId) {
		TourSession tour = tourRepository.findForUpdate(tourId)
			.orElseThrow(() -> new BusinessException(ErrorCode.TOUR_NOT_FOUND));
		workspaceAccess.requireMember(tour.getWorkspace().getId(), userId);
		if (!tour.isInProgress()) {
			throw new BusinessException(ErrorCode.TOUR_NOT_IN_PROGRESS);
		}
		return tour;
	}

	private RecordingResponse publish(TourRecording recording) {
		RecordingResponse response = toResponse(recording);
		eventPublisher.publishEvent(new TourEvent(recording.getTourId(), TourEvent.RECORDING_UPDATED, response));
		return response;
	}

	private RecordingResponse toResponse(TourRecording recording) {
		return toResponse(recording, candidateOf(tourRepository.findById(recording.getTourId()).orElse(null)),
			consentRepository.findAllByRecordingIdOrderByIdAsc(recording.getId()),
			segmentRepository.findAllByRecordingIdOrderBySegmentNoAsc(recording.getId()));
	}

	/** A7 녹화 목록에 보여 줄 본 후보지. 투어를 시작할 때 저장한 ID와 이름이다 (후보지가 지워져도 남음). */
	private static TourResponse.TourCandidate candidateOf(TourSession tour) {
		return tour == null || tour.getCandidateId() == null ? null
			: new TourResponse.TourCandidate(tour.getCandidateId(), tour.getCandidateName());
	}

	private static RecordingResponse toResponse(TourRecording r, TourResponse.TourCandidate candidate,
		List<RecordingConsent> consents, List<RecordingSegment> segments) {
		return new RecordingResponse(
			r.getId(),
			r.getTourId(),
			r.getWorkspaceId(),
			candidate,
			r.getStatus(),
			new TourResponse.Visitor(r.getRecorderUserId(), r.getRecorderNickname()),
			PURPOSE,
			r.getRetentionDays(),
			r.getMimeType(),
			r.getChunkCount(),
			r.getSizeBytes(),
			r.getRequestedAt(),
			r.getStartedAt(),
			r.getEndedAt(),
			r.getEndReason(),
			r.getExpiresAt(),
			consents.stream()
				.map(c -> new RecordingResponse.Consent(c.getUserId(), c.getNickname(), c.getDecision(), c.getRespondedAt()))
				.toList(),
			segmentsOf(r, segments)
		);
	}

	/** 구간 행이 없고 조각이 있으면 DB 저장 전에 디스크에 저장한 옛 녹화라 녹화 값으로 0번 구간 하나를 만든다. */
	private static List<RecordingResponse.Segment> segmentsOf(TourRecording r, List<RecordingSegment> segments) {
		if (segments.isEmpty() && r.getChunkCount() > 0) {
			return List.of(new RecordingResponse.Segment(0, new TourResponse.Visitor(r.getRecorderUserId(),
				r.getRecorderNickname()), r.getMimeType(), r.getChunkCount(), r.getSizeBytes(), r.getStartedAt(),
				r.getEndedAt()));
		}
		return segments.stream()
			.map(s -> new RecordingResponse.Segment(s.getSegmentNo(),
				new TourResponse.Visitor(s.getRecorderUserId(), s.getRecorderNickname()), s.getMimeType(), s.getChunkCount(),
				s.getSizeBytes(), s.getStartedAt(), s.mediaEndedAt()))
			.toList();
	}

	/** 코덱 정보를 뺀 형식 (video/webm;codecs=vp8,opus → video/webm) */
	private static String baseType(String mimeType) {
		return mimeType.split(";")[0].trim();
	}

	/**
	 * 재생할 구간 영상
	 *
	 * @param mimeType 코덱 정보를 뺀 형식 (video/webm 등)
	 * @param sizes    조각 순번별 복호화한 크기
	 * @param legacy   DB 저장 전에 디스크에 저장한 옛 녹화
	 */
	public record SegmentVideo(Long recordingId, String storageKey, int segmentNo, String mimeType, int[] sizes,
		boolean legacy) {

		public long totalBytes() {
			long total = 0;
			for (int size : sizes) {
				total += size;
			}
			return total;
		}
	}
}
