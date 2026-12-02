package com.mockdata.zipfit.listinglink;

import com.mockdata.zipfit.ai.dto.RoomType;
import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 네이버 부동산, 다방 (FR-041).
 * 네이버 부동산 새 지도(fin.land)는 위치·보증금·월세·방 개수·면적을 주소 파라미터로 받는다.
 * 다방 지도도 위치(m_lat·m_lng)와 거래유형·보증금·월세·방 구조·면적(평) 필터를 주소로 받는다.
 * 직방은 주소로 위치만 받고 가격 필터를 무시해서(2026-12 확인) 다방으로 바꿨다.
 */
@Configuration
public class ListingSites {

	/** 네이버 매물유형 중 집: 아파트, 오피스텔, 빌라(연립·다세대·도시형생활주택·빌라), 원룸, 단독/다가구 */
	private static final String NAVER_HOMES = "A01-A02-A05-A06-A07-C02-C01-C03";

	/** 다방 면적 필터는 평 단위다. 최소는 내림, 최대는 올림해 조건 범위를 넓게 잡는다. */
	private static final double SQUARE_METERS_PER_PYEONG = 3.305785;

	/** 다방에서 상한 없음을 뜻하는 값 */
	private static final int DABANG_UNLIMITED = 999_999;

	private static Long won(Integer manwon) {
		return manwon == null ? null : manwon * 10_000L;
	}

	private static void appendRange(StringBuilder url, String key, Number min, Number max) {
		if (min == null && max == null) {
			return;
		}
		url.append('&').append(key).append('=').append(min == null ? "0" : plain(min))
			.append('-').append(max == null ? "" : plain(max));
	}

	/** 33.0 → 33, 33.5 → 33.5 */
	private static String plain(Number n) {
		return new BigDecimal(n.toString()).stripTrailingZeros().toPlainString();
	}

	private static void dabangRange(StringBuilder url, String key, Integer min, Integer max) {
		if (min == null && max == null) {
			return;
		}
		dabangParam(url, key, "{\"min\":%d,\"max\":%d}".formatted(min == null ? 0 : min, max == null ? DABANG_UNLIMITED : max));
	}

	private static void dabangParam(StringBuilder url, String key, String json) {
		url.append(key).append('=').append(URLEncoder.encode(json, StandardCharsets.UTF_8)).append('&');
	}

	@Bean
	public ListingSite naverLand() {
		return new ListingSite() {
			@Override
			public String code() {
				return "NAVER_LAND";
			}

			@Override
			public String displayName() {
				return "네이버 부동산";
			}

			@Override
			public Set<ListingCondition> supported() {
				return EnumSet.allOf(ListingCondition.class);
			}

			@Override
			public String buildUrl(double latitude, double longitude, ListingFilter c) {
				// 새 지도는 center=경도-위도. 소수 좌표를 넣으면 네이버가 자체 형식(base62)으로 바꿔 준다.
				StringBuilder url = new StringBuilder(String.format(Locale.ROOT,
					"https://fin.land.naver.com/map?center=%.6f-%.6f&zoom=16", longitude, latitude));
				// 월세 조건이 있으면 월세만, 없으면 전세·월세. 월세 범위는 거래유형에 월세가 있어야 적용된다.
				boolean monthly = c.monthlyRentMin() != null || c.monthlyRentMax() != null;
				url.append("&tradeTypes=").append(monthly ? "B2" : "B1-B2");
				url.append("&realEstateTypes=").append(NAVER_HOMES);
				// 범위는 최소-최대, 최대를 비우면 상한 없음. 금액은 원 단위라 만원에 10000을 곱한다.
				appendRange(url, "warrantyPrice", won(c.depositMin()), won(c.depositMax()));
				appendRange(url, "rentPrice", won(c.monthlyRentMin()), won(c.monthlyRentMax()));
				appendRange(url, "space", c.areaMin(), c.areaMax());
				if (c.roomType() != null) {
					url.append("&roomCount=").append(switch (c.roomType()) {
						case ONE_ROOM -> "RCF01";
						case TWO_ROOM -> "RCF02";
						case THREE_ROOM_OR_MORE -> "RCF03-RCF04";
					});
				}
				return url.toString();
			}

			@Override
			public String fallbackUrl() {
				return "https://fin.land.naver.com/map";
			}
		};
	}

	@Bean
	public ListingSite dabang() {
		return new ListingSite() {
			@Override
			public String code() {
				return "DABANG";
			}

			@Override
			public String displayName() {
				return "다방";
			}

			@Override
			public Set<ListingCondition> supported() {
				return EnumSet.allOf(ListingCondition.class);
			}

			@Override
			public String buildUrl(double latitude, double longitude, ListingFilter c) {
				// 원룸·투룸은 원/투룸 지도, 쓰리룸 이상은 주택/빌라 지도. 방 구조 필터 이름도 지도마다 다르다.
				boolean house = c.roomType() == RoomType.THREE_ROOM_OR_MORE;
				StringBuilder url = new StringBuilder("https://dabangapp.com/map/").append(house ? "house" : "onetwo")
					.append('?');
				// 필터는 JSON 값을 주소에 담는다. 월세 조건이 있으면 월세만, 없으면 월세·전세 (매매 제외).
				boolean monthly = c.monthlyRentMin() != null || c.monthlyRentMax() != null;
				dabangParam(url, "sellingTypeList", monthly ? "[\"MONTHLY_RENT\"]" : "[\"MONTHLY_RENT\",\"LEASE\"]");
				// 금액은 만원 그대로, 면적은 평. 상한이 없으면 다방의 '무제한' 값(999999)을 쓴다.
				dabangRange(url, "depositRange", c.depositMin(), c.depositMax());
				dabangRange(url, "priceRange", c.monthlyRentMin(), c.monthlyRentMax());
				if (c.areaMin() != null || c.areaMax() != null) {
					dabangRange(url, "pyeongRange",
						c.areaMin() == null ? null : (int) Math.floor(c.areaMin() / SQUARE_METERS_PER_PYEONG),
						c.areaMax() == null ? null : (int) Math.ceil(c.areaMax() / SQUARE_METERS_PER_PYEONG));
				}
				if (c.roomType() != null) {
					dabangParam(url, house ? "roomCountList" : "roomTypeList", switch (c.roomType()) {
						case ONE_ROOM -> "[\"ONE_ROOM\"]";
						case TWO_ROOM -> "[\"TWO_ROOM\"]";
						case THREE_ROOM_OR_MORE -> "[\"THREE_ROOM\",\"FOUR_ROOM\"]";
					});
				}
				url.append(String.format(Locale.ROOT, "m_lat=%.6f&m_lng=%.6f&m_zoom=15", latitude, longitude));
				return url.toString();
			}

			@Override
			public String fallbackUrl() {
				return "https://dabangapp.com/";
			}
		};
	}
}
