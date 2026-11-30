package com.mockdata.zipfit.listinglink;

import com.mockdata.zipfit.candidate.entity.Candidate;
import com.mockdata.zipfit.condition.entity.HouseCondition;
import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 네이버 부동산, 직방 (FR-041).
 * 네이버 부동산 새 지도(fin.land)는 위치·보증금·월세·방 개수·면적을 주소 파라미터로 받는다.
 * 직방은 지도 메인으로 연결한다.
 */
@Configuration
public class ListingSites {

	/** 네이버 매물유형 중 집: 아파트, 오피스텔, 빌라(연립·다세대·도시형생활주택·빌라), 원룸, 단독/다가구 */
	private static final String NAVER_HOMES = "A01-A02-A05-A06-A07-C02-C01-C03";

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
			public String buildUrl(Candidate candidate, HouseCondition c) {
				// 새 지도는 center=경도-위도. 소수 좌표를 넣으면 네이버가 자체 형식(base62)으로 바꿔 준다.
				StringBuilder url = new StringBuilder(String.format(Locale.ROOT,
					"https://fin.land.naver.com/map?center=%.6f-%.6f&zoom=16",
					candidate.getLongitude(), candidate.getLatitude()));
				// 월세 조건이 있으면 월세만, 없으면 전세·월세. 월세 범위는 거래유형에 월세가 있어야 적용된다.
				boolean monthly = c.getMonthlyRentMin() != null || c.getMonthlyRentMax() != null;
				url.append("&tradeTypes=").append(monthly ? "B2" : "B1-B2");
				url.append("&realEstateTypes=").append(NAVER_HOMES);
				// 범위는 최소-최대, 최대를 비우면 상한 없음. 금액은 원 단위라 만원에 10000을 곱한다.
				appendRange(url, "warrantyPrice", won(c.getDepositMin()), won(c.getDepositMax()));
				appendRange(url, "rentPrice", won(c.getMonthlyRentMin()), won(c.getMonthlyRentMax()));
				appendRange(url, "space", c.getAreaMin(), c.getAreaMax());
				if (c.getRoomType() != null) {
					url.append("&roomCount=").append(switch (c.getRoomType()) {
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
	public ListingSite zigbang() {
		return new ListingSite() {
			@Override
			public String code() {
				return "ZIGBANG";
			}

			@Override
			public String displayName() {
				return "직방";
			}

			@Override
			public Set<ListingCondition> supported() {
				return Set.of();
			}

			@Override
			public String buildUrl(Candidate candidate, HouseCondition condition) {
				return "https://www.zigbang.com/home/oneroom/map";
			}

			@Override
			public String fallbackUrl() {
				return "https://www.zigbang.com/";
			}
		};
	}
}
