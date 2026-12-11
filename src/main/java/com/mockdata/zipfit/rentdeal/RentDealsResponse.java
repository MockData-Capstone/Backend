package com.mockdata.zipfit.rentdeal;

import java.time.LocalDate;
import java.util.List;

/**
 * 추천 범위(위치 주변 법정동) 안 전월세 실거래가와 매물 사이트 링크. 매물(광고) 데이터가 아니라 신고된 계약이다.
 *
 * @param available 실거래가를 가져올 수 있으면 true. 서비스 키가 없으면 false이고 links만 쓴다
 * @param partial   일부 월·유형·주소를 가져오지 못했으면 true (받은 것만 담았다)
 * @param from      조회한 계약 기간 시작 (yyyy-MM)
 * @param to        조회한 계약 기간 끝 (yyyy-MM)
 * @param links     범위 중심으로 연 매물 사이트 지도 (조건 반영)
 * @param deals     범위 법정동 안 연립다세대·오피스텔 계약, 최근 계약 순
 * @param dongStats 범위를 이루는 법정동별 경계와 단독·다가구 계약 통계, 위치 중심 동부터
 */
public record RentDealsResponse(
	boolean available,
	boolean partial,
	String from,
	String to,
	List<Link> links,
	List<Deal> deals,
	List<DongStat> dongStats
) {

	/**
	 * 법정동 하나의 단독·다가구 전월세 통계. 지번이 공개되지 않아 계약을 지도에 찍을 수 없어 동 단위로 모은다.
	 *
	 * @param dong          법정동
	 * @param latitude      동 중심 위도 (찾지 못하면 null)
	 * @param longitude     동 중심 경도 (찾지 못하면 null)
	 * @param count         계약 수 (전세 포함)
	 * @param jeonseCount   전세 계약 수 (월세 0)
	 * @param matchingCount 그룹 조건(보증금·월세·면적) 범위 안 계약 수
	 * @param monthly       월세 계약 전체
	 * @param oneRoom       월세 계약 중 원룸 크기 (계약면적 33㎡ 이하)
	 * @param boundary      동 경계. 다각형마다 바깥 고리 하나, 고리는 [위도, 경도] 점 목록. 찾지 못하면 null
	 */
	public record DongStat(
		String dong,
		Double latitude,
		Double longitude,
		int count,
		int jeonseCount,
		int matchingCount,
		Prices monthly,
		Prices oneRoom,
		List<List<double[]>> boundary
	) {
	}

	/**
	 * @param count             계약 수
	 * @param medianDeposit     보증금 중간값 (만원). 계약이 없으면 null
	 * @param medianMonthlyRent 월세 중간값 (만원). 계약이 없으면 null
	 */
	public record Prices(int count, Integer medianDeposit, Integer medianMonthlyRent) {
	}

	/**
	 * @param type             건물 유형 (연립다세대, 오피스텔)
	 * @param address          법정동 + 지번 (동·호는 공개되지 않는다)
	 * @param deposit          보증금 (만원)
	 * @param monthlyRent      월세 (만원). 0이면 전세
	 * @param area             전용면적 (㎡)
	 * @param matchesCondition 그룹 조건(확정 조건, 없으면 분석 초안)의 보증금·월세·면적 범위 안이면 true
	 * @param links            이 위치를 중심으로 연 매물 사이트 지도. 실제 매물은 사이트에서 본다
	 */
	public record Deal(
		String type,
		String name,
		String address,
		int deposit,
		int monthlyRent,
		Double area,
		Integer floor,
		Integer buildYear,
		LocalDate contractDate,
		double latitude,
		double longitude,
		boolean matchesCondition,
		List<Link> links
	) {
	}

	public record Link(String site, String siteName, String url) {
	}
}
