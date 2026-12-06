package com.mockdata.zipfit.tour.service;

import com.mockdata.zipfit.common.event.UserWithdrawingEvent;
import com.mockdata.zipfit.common.event.WorkspaceDeletingEvent;
import com.mockdata.zipfit.common.exception.BusinessException;
import com.mockdata.zipfit.common.exception.ErrorCode;
import com.mockdata.zipfit.tour.dto.RecordingRequests.ChunkResult;
import com.mockdata.zipfit.tour.dto.RecordingRequests.SegmentResult;
import com.mockdata.zipfit.tour.dto.RecordingResponse;
import com.mockdata.zipfit.tour.dto.TourResponse;
import com.mockdata.zipfit.tour.entity.RecordingChunk;
import com.mockdata.zipfit.tour.entity.RecordingConsent;
import com.mockdata.zipfit.tour.entity.RecordingSegment;
import com.mockdata.zipfit.tour.entity.TourEnums.ConnectionState;
import com.mockdata.zipfit.tour.entity.RecordingEnums.RecordingEndReason;
import com.mockdata.zipfit.tour.entity.RecordingEnums.RecordingStatus;
import com.mockdata.zipfit.tour.entity.TourParticipant;
import com.mockdata.zipfit.tour.entity.TourRecording;
import com.mockdata.zipfit.tour.entity.TourSession;
import com.mockdata.zipfit.tour.repository.RecordingChunkRepository;
import com.mockdata.zipfit.tour.repository.RecordingChunkRepository.ChunkSize;
import com.mockdata.zipfit.tour.repository.RecordingConsentRepository;
import com.mockdata.zipfit.tour.repository.RecordingSegmentRepository;
import com.mockdata.zipfit.tour.repository.TourParticipantRepository;
import com.mockdata.zipfit.tour.repository.TourRecordingRepository;
import com.mockdata.zipfit.tour.repository.TourSessionRepository;
import com.mockdata.zipfit.workspace.entity.WorkspaceMember;
import com.mockdata.zipfit.workspace.service.WorkspaceAccess;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.unit.DataSize;

/**
 * TOUR-07~09 투어 녹화.
 * <ol>
 *   <li>방문자가 녹화를 요청하면 지금 연결된 참여자 모두에게 동의를 묻는다(방문자는 요청으로 동의).</li>
 *   <li>모두 동의하면 RECORDING이 되고, 방문자 기기가 자기 카메라·마이크를 녹화해 조각으로 올린다.
 *       한 명이라도 거절하거나 제한 시간 안에 모두 답하지 않으면 녹화하지 않는다.</li>
 *   <li>녹화 중에 들어오거나 다시 들어오는 사람은 참여할 때 동의해야 한다. 참여자는 언제든 녹화를 멈출 수 있다.</li>
 *   <li>방문자 화면이 녹화를 시작할 때 구간을 열고, 구간마다 조각을 0번부터 올린다. 화면을 새로 열면 다음 구간을 연다.</li>
 *   <li>조각은 암호화해 DB에 저장하고({@link RecordingVault}, recording_chunk) 그룹 멤버만 구간 단위로 본다.
 *       보관 기간(기본 30일)이 지나면 지운다.</li>
 * </ol>
 * 상태가 바뀔 때마다 시그널링 방에 RECORDING_UPDATED를 보낸다. 잠금 순서는 투어 → 녹화다.
 */
@Slf4j
@Service
public class RecordingService {

	public static final String PURPOSE = "그룹 멤버가 집보기를 다시 보며 후보지를 비교하기 위해";
	/** 동의 팝업 문구 버전. 목적·보관 기간 안내를 바꾸면 올린다. */
	public static final String NOTICE_VERSION = "2026-11-30";

	private final TourRecordingRepository recordingRepository;
	private final RecordingSegmentRepository segmentRepository;
	private final RecordingChunkRepository chunkRepository;
	private final RecordingConsentRepository consentRepository;
	private final TourSessionRepository tourRepository;
	private final TourParticipantRepository participantRepository;
	private final WorkspaceAccess workspaceAccess;
	private final RecordingVault vault;
	private final ApplicationEventPublisher eventPublisher;
	private final Duration retention;
	private final Duration consentTimeout;
	private final Duration uploadGrace;
	private final long maxBytes;
	private final int maxChunkBytes;

	public RecordingService(
		TourRecordingRepository recordingRepository,
		RecordingSegmentRepository segmentRepository,
		RecordingChunkRepository chunkRepository,
		RecordingConsentRepository consentRepository,
		TourSessionRepository tourRepository,
		TourParticipantRepository participantRepository,
		WorkspaceAccess workspaceAccess,
		RecordingVault vault,
		ApplicationEventPublisher eventPublisher,
		@Value("${recording.retention:30d}") Duration retention,
		@Value("${recording.consent-timeout:60s}") Duration consentTimeout,
		@Value("${recording.upload-grace:2m}") Duration uploadGrace,
		@Value("${recording.max-size:500MB}") DataSize maxSize,
		@Value("${recording.max-chunk-size:10MB}") DataSize maxChunkSize
	) {
		this.recordingRepository = recordingRepository;
		this.segmentRepository = segmentRepository;
		this.chunkRepository = chunkRepository;
		this.consentRepository = consentRepository;
		this.tourRepository = tourRepository;
		this.participantRepository = participantRepository;
		this.workspaceAccess = workspaceAccess;
		this.vault = vault;
		this.eventPublisher = eventPublisher;
		this.retention = retention;
		this.consentTimeout = consentTimeout;
		this.uploadGrace = uploadGrace;
		this.maxBytes = maxSize.toBytes();
		this.maxChunkBytes = (int) maxChunkSize.toBytes();
	}

	/** TOUR-07 방문자가 녹화를 요청한다. 혼자 있으면 바로 녹화를 시작한다. */
	@Transactional
	public RecordingResponse request(Long tourId, Long userId, String mimeType) {
		TourSession tour = lockInProgressTour(tourId, userId);
		if (!tour.isVisitor(userId)) {
			throw new BusinessException(ErrorCode.ONLY_VISITOR_ALLOWED);
		}
		if (recordingRepository.findByActiveTourId(tourId).isPresent()) {
			throw new BusinessException(ErrorCode.RECORDING_ALREADY_ACTIVE);
		}
		Instant now = Instant.now();
		TourRecording recording;
		try {
			recording = recordingRepository.saveAndFlush(
				new TourRecording(tour, userId, tour.getVisitorNickname(), mimeType, retention, now));
		} catch (DataIntegrityViolationException e) {
			throw new BusinessException(ErrorCode.RECORDING_ALREADY_ACTIVE);
		}
		for (TourParticipant participant : connectedParticipants(tourId)) {
			RecordingConsent consent = new RecordingConsent(recording.getId(), participant.getUserId(),
				participant.getNickname(), NOTICE_VERSION, now);
			if (tour.isVisitor(participant.getUserId())) {
				consent.respond(true, now);
			}
			consentRepository.save(consent);
		}
		consentRepository.flush();
		startIfEveryoneAgreed(recording, now);
		return publish(recording);
	}

	/** TOUR-07 참여자가 동의하거나 거절한다. 녹화 중에 거절하면 동의 철회로 보고 녹화를 멈춘다. */
	@Transactional
	public RecordingResponse respond(Long recordingId, Long userId, boolean agreed) {
		Long tourId = recordingRepository.findTourIdById(recordingId)
			.orElseThrow(() -> new BusinessException(ErrorCode.RECORDING_NOT_FOUND));
		lockInProgressTour(tourId, userId);
		TourParticipant participant = requireActiveParticipant(tourId, userId);
		TourRecording recording = lockActive(recordingId);
		Instant now = Instant.now();
		RecordingConsent consent = consentRepository.findByRecordingIdAndUserId(recordingId, userId)
			.orElseGet(() -> consentRepository.save(new RecordingConsent(recordingId, userId, participant.getNickname(),
				NOTICE_VERSION, now)));
		if (agreed && consent.isAgreed()) {
			return toResponse(recording);
		}
		consent.respond(agreed, now);
		consentRepository.flush();
		if (!agreed) {
			finish(recording, recording.getStatus() == RecordingStatus.RECORDING
				? RecordingEndReason.CONSENT_WITHDRAWN : RecordingEndReason.REFUSED, now);
		} else {
			startIfEveryoneAgreed(recording, now);
		}
		return publish(recording);
	}

	/** TOUR-07 참여자 누구나 녹화를 멈춘다(동의를 받는 중이면 취소). */
	@Transactional
	public RecordingResponse stop(Long recordingId, Long userId) {
		Long tourId = recordingRepository.findTourIdById(recordingId)
			.orElseThrow(() -> new BusinessException(ErrorCode.RECORDING_NOT_FOUND));
		lockInProgressTour(tourId, userId);
		requireActiveParticipant(tourId, userId);
		TourRecording recording = lockActive(recordingId);
		finish(recording, RecordingEndReason.STOPPED, Instant.now());
		return publish(recording);
	}

	/**
	 * TOUR-07 방문자 화면이 녹화를 시작할 때 구간을 연다. 열려 있던 구간은 닫는다(화면을 새로 연 경우).
	 * 닫힌 구간도 잠깐은 늦게 온 조각을 받는다. 첫 구간의 형식을 녹화에도 남긴다.
	 */
	@Transactional
	public SegmentResult openSegment(Long recordingId, Long userId, String mimeType) {
		Long tourId = recordingRepository.findTourIdById(recordingId)
			.orElseThrow(() -> new BusinessException(ErrorCode.RECORDING_NOT_FOUND));
		TourSession tour = lockInProgressTour(tourId, userId);
		if (!tour.isVisitor(userId)) {
			throw new BusinessException(ErrorCode.ONLY_VISITOR_ALLOWED);
		}
		TourRecording recording = recordingRepository.findForUpdate(recordingId)
			.filter(r -> r.getStatus() == RecordingStatus.RECORDING)
			.orElseThrow(() -> new BusinessException(ErrorCode.RECORDING_NOT_ACTIVE));
		Instant now = Instant.now();
		Optional<RecordingSegment> last = segmentRepository.findFirstByRecordingIdOrderBySegmentNoDesc(recordingId);
		last.ifPresent(segment -> segment.close(now));
		int segmentNo = last.map(segment -> segment.getSegmentNo() + 1).orElse(0);
		segmentRepository.save(new RecordingSegment(recordingId, segmentNo, userId, tour.getVisitorNickname(), mimeType, now));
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
		segment.appendChunk(bytes.length);
		recording.appendChunk(bytes.length);
		return new ChunkResult(segment.getChunkCount(), segment.getSizeBytes());
	}

	/** TOUR-08 다시 볼 수 있는 녹화 (최신순). 그룹 멤버만 본다. */
	@Transactional(readOnly = true)
	public List<RecordingResponse> list(Long workspaceId, Long userId) {
		workspaceAccess.requireMember(workspaceId, userId);
		List<TourRecording> recordings = recordingRepository
			.findAllByWorkspaceIdAndStatusAndChunkCountGreaterThanOrderByIdDesc(workspaceId, RecordingStatus.COMPLETED, 0);
		Map<Long, List<RecordingConsent>> consents = consentRepository
			.findAllByRecordingIdInOrderByIdAsc(recordings.stream().map(TourRecording::getId).toList()).stream()
			.collect(Collectors.groupingBy(RecordingConsent::getRecordingId));
		return recordings.stream()
			.map(r -> toResponse(r, consents.getOrDefault(r.getId(), List.of())))
			.toList();
	}

	/**
	 * TOUR-08 구간 영상을 연다. 끝난 녹화를 그룹 멤버에게만 보여 준다. 조각 내용은 읽지 않고 크기만 모은다.
	 * 구간 행이 없는 녹화는 DB 저장 전에 디스크에 저장한 옛 녹화라 0번 구간 하나로 본다.
	 */
	@Transactional(readOnly = true)
	public SegmentVideo openSegmentVideo(Long recordingId, int segmentNo, Long userId) {
		TourRecording recording = recordingRepository.findById(recordingId)
			.filter(TourRecording::isPlayable)
			.orElseThrow(() -> new BusinessException(ErrorCode.RECORDING_NOT_FOUND));
		workspaceAccess.requireMember(recording.getWorkspaceId(), userId);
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
		byte[] stored = chunkRepository.findData(video.recordingId(), video.segmentNo(), seq)
			.orElseThrow(() -> new BusinessException(ErrorCode.RECORDING_VIDEO_MISSING));
		return vault.decrypt(video.storageKey(), video.segmentNo(), seq, stored);
	}

	/** TOUR-09 녹화한 방문자, 녹화에 동의한 참여자, 호스트가 지운다. 끝나기 전에는 지울 수 없다(먼저 멈춘다). */
	@Transactional
	public void delete(Long recordingId, Long userId) {
		TourRecording recording = recordingRepository.findForUpdate(recordingId)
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
			.filter(r -> !r.isActive())
			.toList();
		deleteAll(expired);
		return expired.size();
	}

	/** TOUR-07 제한 시간 안에 모두 동의하지 않은 요청을 취소한다. */
	@Transactional
	public void cancelUnansweredRequests(Instant now) {
		for (TourRecording pending : recordingRepository.findAllByStatus(RecordingStatus.PENDING_CONSENT)) {
			if (pending.getRequestedAt().plus(consentTimeout).isAfter(now)) {
				continue;
			}
			recordingRepository.findForUpdate(pending.getId())
				.filter(r -> r.getStatus() == RecordingStatus.PENDING_CONSENT)
				.ifPresent(r -> {
					finish(r, RecordingEndReason.CONSENT_TIMEOUT, now);
					publish(r);
				});
		}
	}

	/** TOUR-03 투어 상태에 붙이는 진행 중인 녹화 */
	@Transactional(readOnly = true)
	public Optional<RecordingResponse> findActive(Long tourId) {
		return recordingRepository.findByActiveTourId(tourId).map(this::toResponse);
	}

	/**
	 * TOUR-02 녹화 중(동의를 받는 중 포함)인 투어에 들어오려면 동의해야 한다. 투어 행을 잠근 상태에서 부른다.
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

	/**
	 * TOUR-05 방문자가 화면을 새로 열어 다시 들어오면 이전 녹화는 이어 붙일 수 없어 끝낸다.
	 * (끊겼다가 같은 화면에서 다시 연결된 경우에는 이 API를 부르지 않아 녹화가 이어진다.)
	 */
	@Transactional
	public void finishOnVisitorRejoin(Long tourId) {
		recordingRepository.findActiveForUpdate(tourId).ifPresent(r -> {
			finish(r, RecordingEndReason.VISITOR_RECONNECTED, Instant.now());
			publish(r);
		});
	}

	/** 투어가 끝나면 녹화도 끝내고, 동의를 받는 중에 누가 나가면 남은 사람만으로 다시 확인한다. */
	@EventListener
	@Transactional
	public void onTourEvent(TourEvent event) {
		switch (event.type()) {
			case TourEvent.TOUR_ENDED -> recordingRepository.findActiveForUpdate(event.tourId()).ifPresent(r -> {
				finish(r, RecordingEndReason.TOUR_ENDED, Instant.now());
				publish(r);
			});
			case TourEvent.PARTICIPANT_REMOVED -> recheckPending(event.tourId());
			default -> {
			}
		}
	}

	/** 동의를 기다리던 사람이 나가거나 연결이 끊기면 남은 사람만으로 다시 확인한다. 투어 행을 잠근 상태에서 부른다. */
	@Transactional
	public void recheckPending(Long tourId) {
		recordingRepository.findActiveForUpdate(tourId)
			.filter(r -> r.getStatus() == RecordingStatus.PENDING_CONSENT)
			.ifPresent(r -> {
				if (startIfEveryoneAgreed(r, Instant.now())) {
					publish(r);
				}
			});
	}

	/** WS-04 Workspace의 녹화를 조각까지 지운다. */
	@EventListener
	@Transactional
	public void onWorkspaceDeleting(WorkspaceDeletingEvent event) {
		deleteAll(recordingRepository.findAllByWorkspaceId(event.workspaceId()));
	}

	/** AUTH-06 탈퇴한 회원이 녹화한 영상을 지운다(영상에는 방문자의 카메라·음성만 담긴다). */
	@EventListener
	@Transactional
	public void onUserWithdrawing(UserWithdrawingEvent event) {
		deleteAll(recordingRepository.findAllByRecorderUserId(event.userId()));
	}

	/** 지금 참여 중인 사람이 모두 동의했으면 녹화를 시작한다. 시작했으면 true. */
	private boolean startIfEveryoneAgreed(TourRecording recording, Instant now) {
		if (recording.getStatus() != RecordingStatus.PENDING_CONSENT) {
			return false;
		}
		Set<Long> agreed = consentRepository.findAllByRecordingIdOrderByIdAsc(recording.getId()).stream()
			.filter(RecordingConsent::isAgreed)
			.map(RecordingConsent::getUserId)
			.collect(Collectors.toSet());
		boolean everyone = connectedParticipants(recording.getTourId()).stream()
			.allMatch(p -> agreed.contains(p.getUserId()));
		if (everyone) {
			recording.start(now);
		}
		return everyone;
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

	private TourParticipant requireActiveParticipant(Long tourId, Long userId) {
		return participantRepository.findByTourIdAndUserId(tourId, userId)
			.filter(TourParticipant::isActive)
			.orElseThrow(() -> new BusinessException(ErrorCode.NOT_TOUR_PARTICIPANT));
	}

	private TourRecording lockActive(Long recordingId) {
		return recordingRepository.findForUpdate(recordingId)
			.filter(TourRecording::isActive)
			.orElseThrow(() -> new BusinessException(ErrorCode.RECORDING_NOT_ACTIVE));
	}

	/**
	 * 동의를 받아야 하는 사람: 참여 중이고 연결이 끊기지 않은 사람.
	 * 연결이 끊긴 채 남아 있는 참여자 때문에 녹화가 막히지 않게 하고, 그 사람은 돌아올 때(TOUR-02 참여) 동의한다.
	 */
	private List<TourParticipant> connectedParticipants(Long tourId) {
		return participantRepository.findAllByTourIdOrderByIdAsc(tourId).stream()
			.filter(TourParticipant::isActive)
			.filter(p -> p.getConnectionState() != ConnectionState.DISCONNECTED)
			.toList();
	}

	private RecordingResponse publish(TourRecording recording) {
		RecordingResponse response = toResponse(recording);
		eventPublisher.publishEvent(new TourEvent(recording.getTourId(), TourEvent.RECORDING_UPDATED, response));
		return response;
	}

	private RecordingResponse toResponse(TourRecording recording) {
		return toResponse(recording, consentRepository.findAllByRecordingIdOrderByIdAsc(recording.getId()));
	}

	private static RecordingResponse toResponse(TourRecording r, List<RecordingConsent> consents) {
		return new RecordingResponse(
			r.getId(),
			r.getTourId(),
			r.getWorkspaceId(),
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
				.toList()
		);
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
