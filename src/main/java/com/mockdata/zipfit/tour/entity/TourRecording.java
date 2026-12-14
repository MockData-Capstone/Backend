package com.mockdata.zipfit.tour.entity;

import com.mockdata.zipfit.tour.entity.RecordingEnums.RecordingEndReason;
import com.mockdata.zipfit.tour.entity.RecordingEnums.RecordingStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 투어 녹화 (TOUR-07~09). 방문자 기기가 송출하는 영상·음성을 구간별 조각으로 올리면 암호화해 DB에 저장한다
 * (recording_segment, recording_chunk). chunkCount·sizeBytes는 모든 구간의 합이다.
 * 투어를 시작하면 만들고 투어가 끝나면 끝난다. 참여자는 참여할 때 동의하고, 보관 기간이 지나면 동의 기록과 함께 지운다.
 * 투어·Workspace가 지워져도 파일 정리를 먼저 할 수 있게 외래 키 없이 ID만 둔다.
 */
@Entity
@Table(name = "tour_recording", indexes = {
	@Index(columnList = "workspace_id, id"),
	@Index(columnList = "expires_at")
})
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class TourRecording {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	/** Workspace가 지워지면 비운다(그 녹화는 DELETING이 되어 곧 지워진다). */
	@Column(name = "workspace_id")
	private Long workspaceId;

	/** 투어가 지워지면 비운다(그 녹화는 DELETING이 되어 곧 지워진다). */
	private Long tourId;

	/** 녹화 중일 때만 tourId. 유일 제약으로 투어당 진행 중인 녹화를 1개로 막는다. */
	@Column(unique = true)
	private Long activeTourId;

	/** 녹화자가 탈퇴하면 비운다(그 녹화는 DELETING이 되어 곧 지워진다). */
	private Long recorderUserId;

	@Column(nullable = false, length = 20)
	private String recorderNickname;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private RecordingStatus status;

	@Enumerated(EnumType.STRING)
	@Column(length = 30)
	private RecordingEndReason endReason;

	/** 동의 팝업에 보여 준 보관 기간(일). 동의 당시 값을 남긴다. */
	@Column(nullable = false)
	private int retentionDays;

	/**
	 * 첫 구간의 녹화 형식 (video/webm 또는 video/mp4). 녹화는 투어 시작 때 만들고 형식은 화면이 첫 구간을 열 때 오므로
	 * 그 전에는 null이다. 구간마다 형식은 recording_segment에 있다.
	 */
	@Column(length = 100)
	private String mimeType;

	/** 암호화 AAD에 넣는 녹화 키(옛 디스크 녹화는 조각 폴더 이름). 서버가 만든 UUID만 쓴다. */
	@Column(nullable = false, unique = true, length = 36)
	private String storageKey;

	@Column(nullable = false)
	private int chunkCount;

	/** 복호화한 영상 크기(바이트) */
	@Column(nullable = false)
	private long sizeBytes;

	@Column(nullable = false)
	private Instant requestedAt;

	/** 녹화를 시작한 시각 (투어 시작 시각) */
	private Instant startedAt;

	private Instant endedAt;

	/** 이 시각이 지나면 영상과 동의 기록을 지운다. 녹화가 끝나면 끝난 시각부터 다시 잰다. */
	@Column(name = "expires_at", nullable = false)
	private Instant expiresAt;

	/** 투어를 시작할 때 바로 녹화 중으로 만든다. 녹화자는 시작한 사람이다. */
	public TourRecording(TourSession tour, Long recorderUserId, String recorderNickname, Duration retention, Instant now) {
		this.workspaceId = tour.getWorkspace().getId();
		this.tourId = tour.getId();
		this.activeTourId = tour.getId();
		this.recorderUserId = recorderUserId;
		this.recorderNickname = recorderNickname;
		this.status = RecordingStatus.RECORDING;
		this.retentionDays = (int) retention.toDays();
		this.storageKey = UUID.randomUUID().toString();
		this.requestedAt = now;
		this.startedAt = now;
		this.expiresAt = now.plus(retention);
	}

	public boolean isActive() {
		return status.isActive();
	}

	public boolean isRecorder(Long userId) {
		return userId != null && userId.equals(recorderUserId);
	}

	public boolean isPlayable() {
		return status == RecordingStatus.COMPLETED && chunkCount > 0;
	}

	/** 첫 구간의 형식만 남긴다. */
	public void recordFormat(String mimeType) {
		if (this.mimeType == null) {
			this.mimeType = mimeType;
		}
	}

	public void appendChunk(long bytes) {
		this.chunkCount++;
		this.sizeBytes += bytes;
	}

	/** 녹화 중이었으면 COMPLETED, 동의를 받는 중이었으면(2026-12-06 전에 만든 행) CANCELLED로 끝낸다. */
	public void finish(RecordingEndReason reason, Instant now) {
		this.status = status == RecordingStatus.RECORDING ? RecordingStatus.COMPLETED : RecordingStatus.CANCELLED;
		this.endReason = reason;
		this.activeTourId = null;
		this.endedAt = now;
		this.expiresAt = now.plus(Duration.ofDays(retentionDays));
	}
}
