package com.mockdata.zipfit.location.dto;

import com.mockdata.zipfit.candidate.dto.LocationResponse;
import com.mockdata.zipfit.rentdeal.AddressLocator.FoundAddress;
import java.util.List;

/**
 * LOC-03 주소 검색 입지 분석. 지도를 (latitude, longitude)로 옮기고 그 자리의 입지 정보를 보여 준다.
 *
 * @param query        사용자가 입력한 검색어
 * @param address      찾은 지번 주소
 * @param roadAddress  도로명 주소. 없으면 null
 * @param placeName    장소 이름으로 찾았으면 그 이름, 주소로 찾았으면 건물 이름. 없으면 null
 * @param destinations 경사를 잰 목적지 후보 (그룹의 학교·직장). 비어 있으면 가장 가까운 지하철역까지 쟀다
 * @param location     입지 정보 (후보지와 같은 형식). 산출하지 못한 항목은 null
 */
public record AddressLocationResponse(
	String query,
	String address,
	String roadAddress,
	String placeName,
	double latitude,
	double longitude,
	List<String> destinations,
	LocationResponse location
) {

	public static AddressLocationResponse of(String query, FoundAddress found, List<String> destinations,
		LocationResponse location) {
		return new AddressLocationResponse(query, found.address(), found.roadAddress(), found.placeName(),
			found.latitude(), found.longitude(), destinations, location);
	}
}
