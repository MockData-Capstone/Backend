package com.mockdata.zipfit.tour.service;

import java.time.Instant;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 보관 기간이 지난 녹화(TOUR-09)와, 탈퇴·Workspace 삭제 뒤 백그라운드에서 다 지우지 못한 DELETING 녹화(AUTH-06·WS-04)를 지운다. */
@Slf4j
@Component
@RequiredArgsConstructor
public class RecordingScheduler {

	private final RecordingService recordingService;

	@Scheduled(fixedDelayString = "${recording.cleanup-interval:1h}", initialDelayString = "1m")
	public void deleteExpired() {
		try {
			int deleted = recordingService.deleteExpired(Instant.now());
			if (deleted > 0) {
				log.info("보관 기간이 지난 녹화 {}개를 지웠다.", deleted);
			}
		} catch (RuntimeException e) {
			log.warn("보관 기간이 지난 녹화 삭제 실패", e);
		}
		try {
			int purged = recordingService.purgeDeleting();
			if (purged > 0) {
				log.info("지울 녹화(DELETING) {}개를 지웠다.", purged);
			}
		} catch (RuntimeException e) {
			log.warn("지울 녹화(DELETING) 삭제 실패", e);
		}
	}
}
