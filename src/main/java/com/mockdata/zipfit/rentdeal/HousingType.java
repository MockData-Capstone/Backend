package com.mockdata.zipfit.rentdeal;

/**
 * 실거래가를 가져오는 주택 유형.
 * 연립다세대·오피스텔은 지번이 공개되어 계약 하나하나를 지도에 찍는다.
 * 단독·다가구는 개인정보 보호로 지번이 공개되지 않아(법정동까지만) 동 단위 통계로만 쓴다. 대학가 원룸 대부분이 다가구다.
 *
 * @param service   공공데이터포털 국토교통부 실거래가 서비스 이름 (apis.data.go.kr/1613000/{service}/get{service})
 * @param nameField 건물 이름 필드 (연립다세대명, 오피스텔 단지명). 단독·다가구는 이름이 없어 주택유형(단독, 다가구)
 * @param areaField 면적 필드 (전용면적). 단독·다가구는 계약면적
 * @param mappable  지번이 공개되어 지도에 찍을 수 있으면 true
 */
public enum HousingType {
	ROW_HOUSE("연립다세대", "RTMSDataSvcRHRent", "mhouseNm", "excluUseAr", true),
	OFFICETEL("오피스텔", "RTMSDataSvcOffiRent", "offiNm", "excluUseAr", true),
	DETACHED("단독·다가구", "RTMSDataSvcSHRent", "houseType", "totalFloorAr", false);

	private final String label;
	private final String service;
	private final String nameField;
	private final String areaField;
	private final boolean mappable;

	HousingType(String label, String service, String nameField, String areaField, boolean mappable) {
		this.label = label;
		this.service = service;
		this.nameField = nameField;
		this.areaField = areaField;
		this.mappable = mappable;
	}

	public String label() {
		return label;
	}

	public String service() {
		return service;
	}

	public String nameField() {
		return nameField;
	}

	public String areaField() {
		return areaField;
	}

	public boolean mappable() {
		return mappable;
	}
}
