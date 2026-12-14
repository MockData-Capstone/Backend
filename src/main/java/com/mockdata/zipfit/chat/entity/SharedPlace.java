package com.mockdata.zipfit.chat.entity;

import com.mockdata.zipfit.ai.dto.SlopeGrade;
import com.mockdata.zipfit.ai.dto.VehicleAccess;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 대화에 공유한 집 주소 카드 (CHAT-01, LOC-03). 공유한 때 화면에 보이던 경사·차량 진입을 그대로 남긴다.
 * 산출하지 못한 항목은 비어 있다("정보 없음").
 */
@Embeddable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SharedPlace {

	public static final int NAME_MAX_LENGTH = 100;
	public static final int ADDRESS_MAX_LENGTH = 200;

	@Column(name = "place_name", length = NAME_MAX_LENGTH)
	private String name;

	@Column(name = "place_address", length = ADDRESS_MAX_LENGTH)
	private String address;

	@Column(name = "place_latitude")
	private Double latitude;

	@Column(name = "place_longitude")
	private Double longitude;

	@Enumerated(EnumType.STRING)
	@Column(name = "place_vehicle_access", length = 10)
	private VehicleAccess vehicleAccess;

	@Column(name = "place_width_meters")
	private Double widthMeters;

	@Column(name = "place_slope_average_percent")
	private Double slopeAveragePercent;

	@Enumerated(EnumType.STRING)
	@Column(name = "place_slope_grade", length = 10)
	private SlopeGrade slopeGrade;

	public SharedPlace(String name, String address, double latitude, double longitude, VehicleAccess vehicleAccess,
		Double widthMeters, Double slopeAveragePercent, SlopeGrade slopeGrade) {
		this.name = name;
		this.address = address;
		this.latitude = latitude;
		this.longitude = longitude;
		this.vehicleAccess = vehicleAccess;
		this.widthMeters = widthMeters;
		this.slopeAveragePercent = slopeAveragePercent;
		this.slopeGrade = slopeGrade;
	}
}
