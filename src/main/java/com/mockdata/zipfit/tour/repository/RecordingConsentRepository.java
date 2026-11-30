package com.mockdata.zipfit.tour.repository;

import com.mockdata.zipfit.tour.entity.RecordingConsent;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface RecordingConsentRepository extends JpaRepository<RecordingConsent, Long> {

	List<RecordingConsent> findAllByRecordingIdOrderByIdAsc(Long recordingId);

	List<RecordingConsent> findAllByRecordingIdInOrderByIdAsc(Collection<Long> recordingIds);

	Optional<RecordingConsent> findByRecordingIdAndUserId(Long recordingId, Long userId);

	boolean existsByRecordingIdAndUserId(Long recordingId, Long userId);

	@Modifying(flushAutomatically = true)
	@Query("delete from RecordingConsent c where c.recordingId in :recordingIds")
	int deleteAllByRecordingIdIn(Collection<Long> recordingIds);
}
