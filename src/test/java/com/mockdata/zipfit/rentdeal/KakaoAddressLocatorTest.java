package com.mockdata.zipfit.rentdeal;

import static org.assertj.core.api.Assertions.assertThat;

import com.mockdata.zipfit.rentdeal.AddressLocator.FoundAddress;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** 카카오 주소·장소 검색 응답 읽기 (LOC-03 주소 검색) */
class KakaoAddressLocatorTest {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	@Test
	@DisplayName("주소 검색: 지번 주소·좌표와 도로명 주소·건물 이름을 읽는다")
	void address() {
		var response = MAPPER.readValue("""
			{"meta":{"total_count":1},"documents":[{
			  "address_name":"대구 남구 대명동 1234-5","address_type":"REGION_ADDR","x":"128.5802","y":"35.8501",
			  "address":{"address_name":"대구 남구 대명동 1234-5"},
			  "road_address":{"address_name":"대구 남구 명덕로 100","building_name":"대명빌라"}}]}
			""", KakaoAddressLocator.AddressResponse.class);

		FoundAddress found = KakaoAddressLocator.fromAddress(response).orElseThrow();

		assertThat(found).isEqualTo(new FoundAddress(35.8501, 128.5802, "대구 남구 대명동 1234-5", "대구 남구 명덕로 100", "대명빌라"));
	}

	@Test
	@DisplayName("주소 검색: 도로명 주소가 없거나 건물 이름이 비면 null")
	void addressWithoutRoad() {
		var noRoad = MAPPER.readValue("""
			{"documents":[{"address_name":"대구 남구 대명동","x":"128.58","y":"35.85","road_address":null}]}
			""", KakaoAddressLocator.AddressResponse.class);
		var blankBuilding = MAPPER.readValue("""
			{"documents":[{"address_name":"대구 남구 대명동 1","x":"128.58","y":"35.85",
			  "road_address":{"address_name":"대구 남구 명덕로 1","building_name":""}}]}
			""", KakaoAddressLocator.AddressResponse.class);

		assertThat(KakaoAddressLocator.fromAddress(noRoad).orElseThrow())
			.isEqualTo(new FoundAddress(35.85, 128.58, "대구 남구 대명동", null, null));
		assertThat(KakaoAddressLocator.fromAddress(blankBuilding).orElseThrow().placeName()).isNull();
	}

	@Test
	@DisplayName("장소 검색: 장소 이름과 주소를 읽는다")
	void keyword() {
		var response = MAPPER.readValue("""
			{"documents":[{"place_name":"계명대학교 대명캠퍼스","address_name":"대구 남구 대명동 2139",
			  "road_address_name":"대구 남구 명덕로 104","x":"128.5836","y":"35.8536"}]}
			""", KakaoAddressLocator.KeywordResponse.class);

		assertThat(KakaoAddressLocator.fromKeyword(response).orElseThrow())
			.isEqualTo(new FoundAddress(35.8536, 128.5836, "대구 남구 대명동 2139", "대구 남구 명덕로 104", "계명대학교 대명캠퍼스"));
	}

	@Test
	@DisplayName("결과가 없거나 좌표가 숫자가 아니면 비어 있다")
	void empty() {
		assertThat(KakaoAddressLocator.fromAddress(MAPPER.readValue("{\"documents\":[]}",
			KakaoAddressLocator.AddressResponse.class))).isEmpty();
		assertThat(KakaoAddressLocator.fromKeyword(null)).isEmpty();
		assertThat(KakaoAddressLocator.fromKeyword(MAPPER.readValue("""
			{"documents":[{"place_name":"이상한곳","x":"","y":"35.85"}]}
			""", KakaoAddressLocator.KeywordResponse.class))).isEmpty();
	}
}
