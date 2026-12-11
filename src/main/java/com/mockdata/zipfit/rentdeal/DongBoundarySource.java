package com.mockdata.zipfit.rentdeal;

import java.util.List;
import java.util.Optional;

/** 법정동 경계 (브이월드 읍면동 경계). 추천 범위를 원 대신 동 경계로 그릴 때 쓴다. */
public interface DongBoundarySource {

	boolean available();

	/**
	 * 좌표가 속한 법정동의 경계. 동 이름이 dong과 다르면(경계 자료와 카카오 법정동이 어긋나면) 비어 있다.
	 *
	 * @return 다각형마다 바깥 고리 하나, 고리는 [위도, 경도] 점 목록. 구멍은 뺀다
	 */
	Optional<List<List<double[]>>> boundaryAt(double latitude, double longitude, String dong);
}
