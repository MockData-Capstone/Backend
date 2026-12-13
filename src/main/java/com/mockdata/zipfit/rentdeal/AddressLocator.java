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
	 * 사용자가 입력한 주소(도로명·지번, 없으면 장소 이름) → 좌표와 정식 주소. 찾지 못하면 비어 있다.
	 *
	 * @throws RentDealException 카카오 호출에 실패하면
	 */
	Optional<FoundAddress> search(String query);

	/**
	 * @param lawdCode 법정동 코드 앞 5자리 (시군구)
	 * @param sigungu  주소 앞부분 (예: 대구광역시 수성구)
	 * @param dong     법정동 (예: 범어동)
	 */
	record Region(String lawdCode, String sigungu, String dong) {
	}

	/**
	 * @param address     지번 주소 (예: 대구 남구 대명동 1234-5). 장소 이름으로 찾았으면 그 장소의 지번 주소
	 * @param roadAddress 도로명 주소. 없으면 null
	 * @param placeName   장소 이름으로 찾았을 때 그 이름 (예: 계명대학교 대명캠퍼스), 주소로 찾았으면 건물 이름(없으면 null)
	 */
	record FoundAddress(double latitude, double longitude, String address, String roadAddress, String placeName) {
	}
}
