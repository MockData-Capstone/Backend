package com.mockdata.zipfit.auth.service;

import java.time.Instant;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 보관 기간(1년)이 지난 탈퇴 회원 기록을 지운다 (개인정보 처리방침 제3조). */
@Slf4j
@Component
@RequiredArgsConstructor
public class WithdrawnUserScheduler {

	private final WithdrawnUserService withdrawnUserService;

	@Scheduled(fixedDelayString = "${user.withdrawn-cleanup-interval:6h}", initialDelayString = "2m")
	public void deleteExpired() {
		try {
			int deleted = withdrawnUserService.deleteExpired(Instant.now());
			if (deleted > 0) {
				log.info("보관 기간이 지난 탈퇴 회원 기록 {}개를 지웠다.", deleted);
			}
		} catch (RuntimeException e) {
			log.warn("보관 기간이 지난 탈퇴 회원 기록 삭제 실패", e);
		}
	}
}
