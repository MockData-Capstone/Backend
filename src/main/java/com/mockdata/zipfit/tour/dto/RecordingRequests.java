package com.mockdata.zipfit.tour.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** 투어 녹화 요청 본문 (TOUR-07) */
public final class RecordingRequests {

	private RecordingRequests() {
	}

	/** @param mimeType 방문자 브라우저 MediaRecorder가 녹화하는 형식 (예: video/webm;codecs=vp8,opus) */
	public record Start(
		@NotBlank @Size(max = 100) @Pattern(regexp = "video/(webm|mp4)(;[ a-zA-Z0-9=,.\"-]*)?") String mimeType
	) {
	}

	public record Consent(@NotNull Boolean agreed) {
	}

	/** @param mimeType 이 구간을 녹화하는 브라우저 MediaRecorder 형식 (예: video/webm;codecs=vp8,opus) */
	public record OpenSegment(
		@NotBlank @Size(max = 100) @Pattern(regexp = "video/(webm|mp4)(;[ a-zA-Z0-9=,.\"-]*)?") String mimeType
	) {
	}

	/** 구간 열기 결과. 조각은 이 구간 번호로 0번부터 올린다. */
	public record SegmentResult(int segmentNo) {
	}

	/** 조각 업로드 결과 (이 구간의 조각 수·크기) */
	public record ChunkResult(int chunkCount, long sizeBytes) {
	}
}
