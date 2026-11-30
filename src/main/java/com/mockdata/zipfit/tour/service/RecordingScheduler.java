package com.mockdata.zipfit.tour.service;

import java.time.Instant;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 답이 없는 녹화 동의 요청을 취소하고(TOUR-07), 보관 기간이 지난 녹화를 지운다(TOUR-09). */
@Slf4j
@Component
@RequiredArgsConstructor
public class RecordingScheduler {

	private final RecordingService recordingService;

	@Scheduled(fixedDelayString = "${tour.check-interval:5s}")
	public void cancelUnanswered() {
		try {
			recordingService.cancelUnansweredRequests(Instant.now());
		} catch (RuntimeException e) {
			log.warn("녹화 동의 시간 초과 확인 실패", e);
		}
	}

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
	}
}
