package com.mockdata.zipfit.location.service;

import com.mockdata.zipfit.ai.AiClient;
import com.mockdata.zipfit.ai.dto.SlopeRequest;
import com.mockdata.zipfit.ai.dto.SlopeResponse;
import com.mockdata.zipfit.ai.dto.VehicleAccessRequest;
import com.mockdata.zipfit.ai.dto.VehicleAccessResponse;
import com.mockdata.zipfit.candidate.entity.LocationInfo;
import com.mockdata.zipfit.location.noise.NoiseEstimator;
import com.mockdata.zipfit.location.noise.NoiseResult;
import com.mockdata.zipfit.location.sunlight.SunlightEstimator;
import com.mockdata.zipfit.location.sunlight.SunlightResult;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 좌표 하나의 입지 정보(LOC-01 경사도, LOC-02 차량 진입성, LOC-04 일조·소음)를 산출한다.
 * 후보지 추가(CAND-01)와 주소 검색 입지 분석(LOC-03)이 함께 쓴다.
 * 외부 호출이 오래 걸릴 수 있으므로 트랜잭션 밖에서 부른다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LocationAnalyzer {

	/** 경사를 잴 목적지 최대 수 (AI 서버도 세 곳까지만 본다) */
	public static final int MAX_DESTINATIONS = 3;

	private final AiClient aiClient;
	private final SunlightEstimator sunlightEstimator;
	private final NoiseEstimator noiseEstimator;
	/** 입지 분석 4개(경사도·진입성·일조·소음)는 서로 기다릴 필요가 없어 동시에 부른다. */
	private final ExecutorService locationPool = Executors.newFixedThreadPool(8);

	@jakarta.annotation.PreDestroy
	void shutdownLocationPool() {
		locationPool.shutdownNow();
	}

	/**
	 * 항목마다 동시에 산출하고, 실패한 항목은 비워 둔다("정보 없음").
	 *
	 * @param destinations 경사를 잴 목적지(학교·직장). 비면 AI 서버가 가장 가까운 지하철역까지 잰다
	 */
	public LocationInfo analyze(double latitude, double longitude, List<String> destinations) {
		List<String> targets = destinations.stream().limit(MAX_DESTINATIONS).toList();
		CompletableFuture<SlopeResponse> slope = async("경사도", () ->
			aiClient.estimateSlope(new SlopeRequest(latitude, longitude, targets)));
		CompletableFuture<VehicleAccessResponse> vehicle = async("차량 진입성", () ->
			aiClient.estimateVehicleAccess(new VehicleAccessRequest(latitude, longitude)));
		CompletableFuture<SunlightResult> sunlight = async("일조", () ->
			sunlightEstimator.estimate(latitude, longitude).orElse(null));
		CompletableFuture<NoiseResult> noise = async("소음", () ->
			noiseEstimator.estimate(latitude, longitude).orElse(null));
		return LocationInfo.of(slope.join(), vehicle.join(), sunlight.join(), noise.join());
	}

	/** 실패하면 그 항목만 비운다(callSafely). 각 호출은 클라이언트의 읽기 시간 제한을 따른다. */
	private <T> CompletableFuture<T> async(String item, Supplier<T> call) {
		return CompletableFuture.supplyAsync(() -> callSafely(item, call), locationPool);
	}

	private static <T> T callSafely(String item, Supplier<T> call) {
		try {
			return call.get();
		} catch (RuntimeException e) {
			log.warn("{} 산출 실패. 정보 없음으로 둔다.", item, e);
			return null;
		}
	}
}
