package com.mockdata.zipfit.rentdeal;

/**
 * 실거래가를 가져오는 주택 유형. 지번이 공개되어 지도에 찍을 수 있는 유형만 쓴다.
 * 단독·다가구 전월세는 개인정보 때문에 지번이 없어(법정동까지만) 위치를 알 수 없으므로 뺐다.
 *
 * @param service   공공데이터포털 국토교통부 실거래가 서비스 이름 (apis.data.go.kr/1613000/{service}/get{service})
 * @param nameField 건물 이름 필드 (연립다세대명, 오피스텔 단지명)
 */
public enum HousingType {
	ROW_HOUSE("연립다세대", "RTMSDataSvcRHRent", "mhouseNm"),
	OFFICETEL("오피스텔", "RTMSDataSvcOffiRent", "offiNm");

	private final String label;
	private final String service;
	private final String nameField;

	HousingType(String label, String service, String nameField) {
		this.label = label;
		this.service = service;
		this.nameField = nameField;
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
}
