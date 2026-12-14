package com.mockdata.zipfit.tour.repository;

import com.mockdata.zipfit.tour.entity.RecordingEnums.RecordingStatus;
import com.mockdata.zipfit.tour.entity.TourRecording;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface TourRecordingRepository extends JpaRepository<TourRecording, Long> {

	/** 동의·멈춤·조각 올리기가 동시에 와도 상태와 조각 순서가 어긋나지 않도록 잠근다. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select r from TourRecording r where r.id = :id")
	Optional<TourRecording> findForUpdate(Long id);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select r from TourRecording r where r.activeTourId = :tourId")
	Optional<TourRecording> findActiveForUpdate(Long tourId);

	Optional<TourRecording> findByActiveTourId(Long tourId);

	/** 잠그기 전에 투어 ID만 읽는다(엔티티를 먼저 불러 두면 잠근 뒤에도 옛 상태를 보게 된다). */
	@Query("select r.tourId from TourRecording r where r.id = :id")
	Optional<Long> findTourIdById(Long id);

	List<TourRecording> findAllByWorkspaceIdAndStatusAndChunkCountGreaterThanOrderByIdDesc(Long workspaceId,
		RecordingStatus status, int chunkCount);

	List<TourRecording> findAllByStatus(RecordingStatus status);

	List<TourRecording> findAllByExpiresAtLessThanEqual(Instant now);

	List<TourRecording> findAllByWorkspaceId(Long workspaceId);

	List<TourRecording> findAllByRecorderUserId(Long userId);

	/**
	 * AUTH-06·WS-04 곧 지울 녹화로 바로 표시한다(녹화 중이었으면 투어와의 연결도 끊는다).
	 * 엔티티를 바꾸면 나중에 행 전체를 다시 써서, 같은 transaction에서 먼저 지운 회원·투어·Workspace ID를 되살리려다 외래 키에 걸린다.
	 */
	@Modifying(flushAutomatically = true)
	@Query("update TourRecording r set r.status = :status, r.activeTourId = null where r.id in :ids")
	int markDeleting(Collection<Long> ids, RecordingStatus status);

	/** 남아 있는 녹화의 크기 합(바이트). 투어를 시작할 때 저장 공간 상한과 비교한다. */
	@Query("select coalesce(sum(r.sizeBytes), 0) from TourRecording r")
	long sumSizeBytes();

	boolean existsByTourId(Long tourId);
}
