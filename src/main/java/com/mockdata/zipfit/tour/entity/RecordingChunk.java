package com.mockdata.zipfit.tour.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 암호화한 녹화 조각 (TOUR-07). data는 [IV 12바이트][암호문+인증 태그]이고 PostgreSQL bytea로 저장한다.
 * 조각 내용은 커서 매일 백업 파일에서 뺀다(deploy/backup-db.sh). 그래서 백업으로 되살린 녹화는 조각이 없다.
 * 재생할 때는 plainSize만 먼저 읽어 요청 범위에 걸치는 조각만 꺼낸다.
 */
@Entity
@Table(name = "recording_chunk",
	uniqueConstraints = @UniqueConstraint(columnNames = {"recording_id", "segment_no", "seq"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RecordingChunk {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "recording_id", nullable = false)
	private Long recordingId;

	@Column(name = "segment_no", nullable = false)
	private int segmentNo;

	@Column(nullable = false)
	private int seq;

	/** 복호화한 크기(바이트) */
	@Column(nullable = false)
	private int plainSize;

	@Column(nullable = false)
	private byte[] data;

	public RecordingChunk(Long recordingId, int segmentNo, int seq, int plainSize, byte[] data) {
		this.recordingId = recordingId;
		this.segmentNo = segmentNo;
		this.seq = seq;
		this.plainSize = plainSize;
		this.data = data;
	}
}
