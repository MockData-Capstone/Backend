package com.mockdata.zipfit.tour;

import static org.assertj.core.api.Assertions.assertThat;

import com.mockdata.zipfit.tour.entity.RecordingSegment;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** TOUR-08 재생 막대에 쓰는 구간 영상의 끝 시각 */
class RecordingSegmentTest {

	private static final Instant START = Instant.parse("2026-12-06T14:00:00Z");

	private static RecordingSegment segment() {
		return new RecordingSegment(1L, 0, 1L, "지민", "video/webm", START);
	}

	@Test
	@DisplayName("열려 있으면 끝 시각이 없다")
	void open() {
		RecordingSegment segment = segment();
		segment.appendChunk(10, START.plusSeconds(4));
		assertThat(segment.mediaEndedAt()).isNull();
	}

	@Test
	@DisplayName("조각을 놓쳤거나 화면을 떠나 녹화가 먼저 멈췄으면 마지막 조각을 받은 시각에서 끝난다")
	void endsAtLastChunk() {
		RecordingSegment segment = segment();
		segment.appendChunk(10, START.plusSeconds(4));
		segment.appendChunk(10, START.plusSeconds(20));
		segment.close(START.plusSeconds(38));
		assertThat(segment.mediaEndedAt()).isEqualTo(START.plusSeconds(20));
		assertThat(segment.getEndedAt()).isEqualTo(START.plusSeconds(38));
	}

	@Test
	@DisplayName("닫힌 뒤 늦게 온 조각은 다음 구간 자리로 넘어가지 않게 닫힌 시각에서 끝난다")
	void lateChunkEndsAtClose() {
		RecordingSegment segment = segment();
		segment.appendChunk(10, START.plusSeconds(56));
		segment.close(START.plusSeconds(60));
		segment.appendChunk(10, START.plusSeconds(61));
		assertThat(segment.mediaEndedAt()).isEqualTo(START.plusSeconds(60));
	}

	@Test
	@DisplayName("조각 시각이 없으면(열을 넣기 전 녹화·조각 없는 구간) 닫힌 시각에서 끝난다")
	void withoutChunkTime() {
		RecordingSegment segment = segment();
		segment.close(START.plusSeconds(60));
		assertThat(segment.mediaEndedAt()).isEqualTo(START.plusSeconds(60));
	}
}
