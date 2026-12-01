package com.mockdata.zipfit.rentdeal;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

/** 국토교통부 전월세 실거래가 (공공데이터포털). 시군구 하나, 계약 월 하나씩 가져온다. */
public interface RentDealSource {

	/** 서비스 키가 없으면 false. 이때 실거래가는 보여 주지 않고 매물 사이트 링크만 준다. */
	boolean available();

	/**
	 * @param lawdCode 법정동 코드 앞 5자리 (시군구, 예: 대구 수성구 27260)
	 * @throws RentDealException 호출이나 응답에 문제가 있으면
	 */
	List<Record> fetch(HousingType type, String lawdCode, YearMonth month);

	/**
	 * 신고된 계약 한 건. 금액은 만원, 면적은 ㎡ (전용면적, 단독·다가구는 계약면적).
	 *
	 * @param dong  법정동 (예: 범어동)
	 * @param jibun 지번 (예: 123-4). 동·호는 공개되지 않는다. 단독·다가구는 null
	 * @param name  건물 이름. 단독·다가구는 주택유형(단독, 다가구)
	 */
	record Record(
		HousingType type,
		String dong,
		String jibun,
		String name,
		int deposit,
		int monthlyRent,
		Double area,
		Integer floor,
		Integer buildYear,
		LocalDate contractDate
	) {
	}
}
