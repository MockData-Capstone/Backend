package com.mockdata.zipfit.tour.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Duration;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 녹화 구간 (TOUR-07). 한 기기가 이어서 녹화한 부분이다.
 * MediaRecorder는 녹화를 새로 시작할 때마다 영상 머리(header)를 새로 만들어 앞 조각에 이어 붙일 수 없으므로,
 * 화면을 새로 열거나 호스트가 바뀌면 다음 구간을 연다. 구간마다 조각 순번은 0부터다.
 */
@Entity
@Table(name = "recording_segment", uniqueConstraints = @UniqueConstraint(columnNames = {"recording_id", "segment_no"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RecordingSegment {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "recording_id", nullable = false)
	private Long recordingId;

	@Column(name = "segment_no", nullable = false)
	private int segmentNo;

	/** 녹화자가 탈퇴하면 비운다(그 녹화는 DELETING이 되어 곧 지워진다). */
	private Long recorderUserId;

	@Column(nullable = false, length = 20)
	private String recorderNickname;

	/** 이 구간을 녹화한 브라우저의 형식 (video/webm 또는 video/mp4) */
	@Column(nullable = false, length = 100)
	private String mimeType;

	@Column(nullable = false)
	private int chunkCount;

	/** 복호화한 크기(바이트) */
	@Column(nullable = false)
	private long sizeBytes;

	@Column(nullable = false)
	private Instant startedAt;

	/** 다음 구간이 열리거나 녹화가 끝난 시각. 열려 있으면 null. 늦게 온 조각을 받는 기준이다. */
	private Instant endedAt;

	/** 마지막으로 조각을 받은 시각. 기기가 조각을 만들자마자 올리므로 구간 영상이 끝난 시각에 가깝다. */
	private Instant lastChunkAt;

	public RecordingSegment(Long recordingId, int segmentNo, Long recorderUserId, String recorderNickname,
		String mimeType, Instant now) {
		this.recordingId = recordingId;
		this.segmentNo = segmentNo;
		this.recorderUserId = recorderUserId;
		this.recorderNickname = recorderNickname;
		this.mimeType = mimeType;
		this.startedAt = now;
	}

	public boolean isOpen() {
		return endedAt == null;
	}

	public boolean isRecorder(Long userId) {
		return userId != null && userId.equals(recorderUserId);
	}

	/** 닫힌 직후 잠깐은 늦게 온 조각을 받는다(이전 기기가 녹화를 멈추며 남은 조각을 올린다). */
	public boolean acceptsChunks(Instant now, Duration grace) {
		return endedAt == null || endedAt.plus(grace).isAfter(now);
	}

	public void appendChunk(long bytes, Instant now) {
		this.chunkCount++;
		this.sizeBytes += bytes;
		this.lastChunkAt = now;
	}

	/**
	 * 재생 막대에 쓰는 구간 영상의 끝 시각 (TOUR-08). 열려 있으면 null.
	 * 닫힌 시각을 그대로 쓰면 조각을 놓쳤거나 송출 화면을 떠나 녹화가 먼저 멈춘 뒤의 시간까지 길이에 들어가므로,
	 * 마지막 조각을 받은 시각이 더 이르면 그 시각을 쓴다. 조각 시각이 없으면(이 열을 넣기 전 녹화) 닫힌 시각을 쓴다.
	 */
	public Instant mediaEndedAt() {
		if (endedAt == null || lastChunkAt == null) {
			return endedAt;
		}
		return lastChunkAt.isBefore(endedAt) ? lastChunkAt : endedAt;
	}

	public void close(Instant now) {
		if (endedAt == null) {
			this.endedAt = now;
		}
	}
}
