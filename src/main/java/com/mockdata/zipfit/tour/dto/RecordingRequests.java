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

	/** 조각 업로드 결과 */
	public record ChunkResult(int chunkCount, long sizeBytes) {
	}
}
