package com.mockdata.zipfit.listinglink;

import com.mockdata.zipfit.ai.dto.ExtractedConditions;
import com.mockdata.zipfit.ai.dto.RoomType;
import com.mockdata.zipfit.condition.entity.HouseCondition;

/**
 * 매물 검색 링크와 실거래가 거르기에 쓰는 조건. 확정 조건(HouseCondition)이나 분석 초안(ExtractedConditions)에서 만든다.
 * 금액은 만원, 면적은 ㎡. 값이 없으면 그 조건으로 거르지 않는다.
 */
public record ListingFilter(
	Integer depositMin,
	Integer depositMax,
	Integer monthlyRentMin,
	Integer monthlyRentMax,
	RoomType roomType,
	Double areaMin,
	Double areaMax
) {

	public static final ListingFilter NONE = new ListingFilter(null, null, null, null, null, null, null);

	public static ListingFilter of(HouseCondition c) {
		return new ListingFilter(c.getDepositMin(), c.getDepositMax(), c.getMonthlyRentMin(), c.getMonthlyRentMax(),
			c.getRoomType(), c.getAreaMin(), c.getAreaMax());
	}

	public static ListingFilter of(ExtractedConditions c) {
		return new ListingFilter(c.depositMin(), c.depositMax(), c.monthlyRentMin(), c.monthlyRentMax(),
			c.roomType(), c.areaMin(), c.areaMax());
	}

	/** 보증금·월세·면적이 조건 범위 안인지. 방 구조는 실거래가 자료에 없어 보지 않는다. */
	public boolean matches(int deposit, int monthlyRent, Double area) {
		return within(deposit, depositMin, depositMax) && within(monthlyRent, monthlyRentMin, monthlyRentMax)
			&& (area == null || within(area, areaMin, areaMax));
	}

	private static boolean within(double value, Number min, Number max) {
		return (min == null || value >= min.doubleValue()) && (max == null || value <= max.doubleValue());
	}
}
