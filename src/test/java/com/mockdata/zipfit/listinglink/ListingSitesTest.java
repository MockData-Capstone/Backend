package com.mockdata.zipfit.listinglink;

import static org.assertj.core.api.Assertions.assertThat;

import com.mockdata.zipfit.ai.dto.RoomType;
import com.mockdata.zipfit.candidate.entity.Candidate;
import com.mockdata.zipfit.condition.dto.ConditionRequest;
import com.mockdata.zipfit.condition.entity.HouseCondition;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** LINK-01 사이트별 매물 검색 주소 */
class ListingSitesTest {

	private final ListingSites sites = new ListingSites();
	private final Candidate candidate = new Candidate(null, null, "중앙로역", 35.8714, 128.5933, null, null, null);

	private static HouseCondition condition(Integer depositMin, Integer depositMax, Integer rentMin, Integer rentMax,
		RoomType roomType, Double areaMin, Double areaMax) {
		return new HouseCondition(null, new ConditionRequest(depositMin, depositMax, rentMin, rentMax, roomType,
			areaMin, areaMax, null, null), 1L, "멤버", Instant.now());
	}

	@Test
	@DisplayName("네이버: 보증금·월세는 원 단위, 면적은 ㎡로 최소-최대 범위를 넘긴다")
	void naverRanges() {
		String url = sites.naverLand().buildUrl(candidate,
			condition(500, 3000, null, 50, RoomType.THREE_ROOM_OR_MORE, 33.0, null));

		assertThat(url).isEqualTo("https://fin.land.naver.com/map?center=128.593300-35.871400&zoom=16"
			+ "&tradeTypes=B2&realEstateTypes=A01-A02-A05-A06-A07-C02-C01-C03"
			+ "&warrantyPrice=5000000-30000000&rentPrice=0-500000&space=33-&roomCount=RCF03-RCF04");
	}

	@Test
	@DisplayName("네이버: 월세 조건이 없으면 전세·월세를 모두 보고, 없는 조건은 넣지 않는다")
	void naverWithoutRent() {
		String url = sites.naverLand().buildUrl(candidate, condition(null, 20000, null, null, null, null, null));

		assertThat(url).endsWith("&tradeTypes=B1-B2&realEstateTypes=A01-A02-A05-A06-A07-C02-C01-C03"
			+ "&warrantyPrice=0-200000000");
	}

	@Test
	@DisplayName("다방: 보증금·월세는 만원, 면적은 평으로 바꿔 필터 JSON을 주소에 담는다")
	void dabangRanges() {
		String url = sites.dabang().buildUrl(candidate,
			condition(1000, 2000, 70, 100, RoomType.ONE_ROOM, 20.0, 40.0));

		assertThat(decode(url)).isEqualTo("https://dabangapp.com/map/onetwo?sellingTypeList=[\"MONTHLY_RENT\"]"
			+ "&depositRange={\"min\":1000,\"max\":2000}&priceRange={\"min\":70,\"max\":100}"
			+ "&pyeongRange={\"min\":6,\"max\":13}&roomTypeList=[\"ONE_ROOM\"]"
			+ "&m_lat=35.871400&m_lng=128.593300&m_zoom=15");
	}

	@Test
	@DisplayName("다방: 월세 조건이 없으면 월세·전세를 보고, 상한이 없으면 무제한(999999)을 넣는다")
	void dabangWithoutRent() {
		String url = sites.dabang().buildUrl(candidate, condition(500, null, null, null, null, null, null));

		assertThat(decode(url)).isEqualTo("https://dabangapp.com/map/onetwo?sellingTypeList=[\"MONTHLY_RENT\",\"LEASE\"]"
			+ "&depositRange={\"min\":500,\"max\":999999}&m_lat=35.871400&m_lng=128.593300&m_zoom=15");
	}

	@Test
	@DisplayName("다방: 쓰리룸 이상은 주택/빌라 지도로 가고 방 개수 필터를 쓴다")
	void dabangThreeRooms() {
		String url = sites.dabang().buildUrl(candidate,
			condition(null, null, null, 80, RoomType.THREE_ROOM_OR_MORE, null, null));

		assertThat(url).startsWith("https://dabangapp.com/map/house?");
		assertThat(decode(url)).contains("&priceRange={\"min\":0,\"max\":80}&roomCountList=[\"THREE_ROOM\",\"FOUR_ROOM\"]&");
	}

	private static String decode(String url) {
		return URLDecoder.decode(url, StandardCharsets.UTF_8);
	}
}
