package com.mockdata.zipfit.chat.dto;

import com.mockdata.zipfit.ai.dto.SlopeGrade;
import com.mockdata.zipfit.ai.dto.VehicleAccess;
import com.mockdata.zipfit.chat.entity.SharedPlace;

/**
 * CHAT_SEND·CHAT_MESSAGE의 place: 대화에 공유한 집 주소 카드 (LOC-03 주소 검색 결과).
 *
 * @param name                건물·장소 이름, 없으면 주소 (1~100자)
 * @param address             도로명(없으면 지번) 주소 (1~200자)
 * @param vehicleAccess       차량 진입 판정. 없으면 null
 * @param widthMeters         골목 폭(m). 없으면 null
 * @param slopeAveragePercent 평균 경사(%). 없으면 null
 * @param slopeGrade          경사 등급. 없으면 null
 */
public record SharedPlaceDto(
	String name,
	String address,
	Double latitude,
	Double longitude,
	VehicleAccess vehicleAccess,
	Double widthMeters,
	Double slopeAveragePercent,
	SlopeGrade slopeGrade
) {

	public static SharedPlaceDto of(SharedPlace place) {
		if (place == null || place.getLatitude() == null) {
			return null;
		}
		return new SharedPlaceDto(place.getName(), place.getAddress(), place.getLatitude(), place.getLongitude(),
			place.getVehicleAccess(), place.getWidthMeters(), place.getSlopeAveragePercent(), place.getSlopeGrade());
	}

	/** 값이 비었거나 범위를 벗어나면 false. 웹소켓 메시지라 Bean Validation 대신 여기서 확인한다. */
	public boolean valid() {
		return name != null && !name.isBlank() && name.length() <= SharedPlace.NAME_MAX_LENGTH
			&& address != null && !address.isBlank() && address.length() <= SharedPlace.ADDRESS_MAX_LENGTH
			&& latitude != null && latitude >= -90 && latitude <= 90
			&& longitude != null && longitude >= -180 && longitude <= 180
			&& (widthMeters == null || (widthMeters >= 0 && widthMeters <= 1000))
			&& (slopeAveragePercent == null || (slopeAveragePercent >= 0 && slopeAveragePercent <= 100));
	}

	public SharedPlace toEntity() {
		return new SharedPlace(name.strip(), address.strip(), latitude, longitude, vehicleAccess, widthMeters,
			slopeAveragePercent, slopeGrade);
	}
}
