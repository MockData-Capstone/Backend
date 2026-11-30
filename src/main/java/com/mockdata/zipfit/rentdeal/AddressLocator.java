package com.mockdata.zipfit.rentdeal;

import java.util.Optional;

/** 좌표 ↔ 행정구역·주소 변환 (카카오 로컬) */
public interface AddressLocator {

	boolean available();

	/** 좌표가 속한 법정동. 바다 등 행정구역이 없으면 비어 있다. */
	Optional<Region> regionAt(double latitude, double longitude);

	/** 지번 주소 → 좌표 [위도, 경도]. 찾지 못하면 비어 있다. */
	Optional<double[]> locate(String address);

	/**
	 * @param lawdCode 법정동 코드 앞 5자리 (시군구)
	 * @param sigungu  주소 앞부분 (예: 대구광역시 수성구)
	 * @param dong     법정동 (예: 범어동)
	 */
	record Region(String lawdCode, String sigungu, String dong) {
	}
}
