package com.mockdata.zipfit.listinglink;

import static org.assertj.core.api.Assertions.assertThat;

import com.mockdata.zipfit.ai.dto.RoomType;
import com.mockdata.zipfit.candidate.entity.Candidate;
import com.mockdata.zipfit.condition.dto.ConditionRequest;
import com.mockdata.zipfit.condition.entity.HouseCondition;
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
	@DisplayName("직방: 후보지 위치로 지도를 열고, 투룸 이상이면 빌라·투룸+ 지도로 간다")
	void zigbang() {
		assertThat(sites.zigbang().buildUrl(candidate, condition(null, null, null, 50, null, null, null)))
			.isEqualTo("https://www.zigbang.com/home/oneroom/map?latitude=35.871400&longitude=128.593300&zoom=4");
		assertThat(sites.zigbang().buildUrl(candidate, condition(null, null, null, null, RoomType.TWO_ROOM, null, null)))
			.isEqualTo("https://www.zigbang.com/home/villa/map?latitude=35.871400&longitude=128.593300&zoom=4");
	}
}
