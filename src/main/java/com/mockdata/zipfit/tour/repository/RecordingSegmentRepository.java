package com.mockdata.zipfit.tour.repository;

import com.mockdata.zipfit.tour.entity.RecordingSegment;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface RecordingSegmentRepository extends JpaRepository<RecordingSegment, Long> {

	Optional<RecordingSegment> findByRecordingIdAndSegmentNo(Long recordingId, int segmentNo);

	Optional<RecordingSegment> findFirstByRecordingIdOrderBySegmentNoDesc(Long recordingId);

	List<RecordingSegment> findAllByRecordingIdOrderBySegmentNoAsc(Long recordingId);

	List<RecordingSegment> findAllByRecordingIdInOrderBySegmentNoAsc(Collection<Long> recordingIds);

	@Query("select distinct s.recordingId from RecordingSegment s where s.recorderUserId = :userId")
	List<Long> findRecordingIdsByRecorderUserId(Long userId);

	@Modifying(flushAutomatically = true)
	@Query("delete from RecordingSegment s where s.recordingId in :recordingIds")
	int deleteAllByRecordingIdIn(Collection<Long> recordingIds);
}
