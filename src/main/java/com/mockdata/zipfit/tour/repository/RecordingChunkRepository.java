package com.mockdata.zipfit.tour.repository;

import com.mockdata.zipfit.tour.entity.RecordingChunk;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

/** 조각 내용(data)은 크므로 엔티티로 불러오지 않고, 필요한 칸만 골라 읽는다. */
public interface RecordingChunkRepository extends JpaRepository<RecordingChunk, Long> {

	/** 구간 안의 조각 순번과 복호화한 크기 (재생 범위 계산용, 내용은 읽지 않는다) */
	@Query("""
		select c.seq as seq, c.plainSize as plainSize from RecordingChunk c
		where c.recordingId = :recordingId and c.segmentNo = :segmentNo order by c.seq""")
	List<ChunkSize> findSizes(Long recordingId, int segmentNo);

	/**
	 * 조각 내용. 없으면 null.
	 * {@code Optional<byte[]>}로 받으면 Spring Data가 배열을 원소마다 변환해 1.7MB 조각 하나에 약 1초가 걸려서 byte[]로 받는다.
	 */
	@Query("select c.data from RecordingChunk c where c.recordingId = :recordingId and c.segmentNo = :segmentNo and c.seq = :seq")
	byte[] findData(Long recordingId, int segmentNo, int seq);

	@Modifying(flushAutomatically = true)
	@Query("delete from RecordingChunk c where c.recordingId in :recordingIds")
	int deleteAllByRecordingIdIn(Collection<Long> recordingIds);

	interface ChunkSize {
		int getSeq();

		int getPlainSize();
	}
}
