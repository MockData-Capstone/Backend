package com.mockdata.zipfit.rentdeal;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * 카카오 로컬 좌표→행정구역(법정동 B), 주소→좌표. 카카오 로그인과 같은 REST API 키를 쓴다.
 * https://developers.kakao.com/docs/latest/ko/local/dev-guide
 */
public class KakaoAddressLocator implements AddressLocator {

	private static final String BASE_URL = "https://dapi.kakao.com/v2/local";

	private final RestClient restClient;

	public KakaoAddressLocator(String restApiKey, Duration connectTimeout, Duration readTimeout) {
		SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
		requestFactory.setConnectTimeout(connectTimeout);
		requestFactory.setReadTimeout(readTimeout);
		this.restClient = RestClient.builder()
			.baseUrl(BASE_URL)
			.requestFactory(requestFactory)
			.defaultHeader(HttpHeaders.AUTHORIZATION, "KakaoAK " + restApiKey)
			.build();
	}

	@Override
	public boolean available() {
		return true;
	}

	@Override
	public Optional<Region> regionAt(double latitude, double longitude) {
		RegionResponse response = call(() -> restClient.get()
			.uri(uri -> uri.path("/geo/coord2regioncode.json").queryParam("x", longitude).queryParam("y", latitude).build())
			.retrieve()
			.body(RegionResponse.class));
		if (response == null || response.documents() == null) {
			return Optional.empty();
		}
		return response.documents().stream()
			.filter(d -> "B".equals(d.regionType()) && d.code() != null && d.code().length() >= 5)
			.findFirst()
			.map(d -> new Region(d.code().substring(0, 5), (d.region1() + " " + d.region2()).strip(), d.region3()));
	}

	@Override
	public Optional<double[]> locate(String address) {
		AddressResponse response = call(() -> restClient.get()
			.uri(uri -> uri.path("/search/address.json").queryParam("query", address).queryParam("size", 1).build())
			.retrieve()
			.body(AddressResponse.class));
		if (response == null || response.documents() == null || response.documents().isEmpty()) {
			return Optional.empty();
		}
		AddressDocument d = response.documents().getFirst();
		try {
			return Optional.of(new double[] {Double.parseDouble(d.y()), Double.parseDouble(d.x())});
		} catch (NumberFormatException | NullPointerException e) {
			return Optional.empty();
		}
	}

	private static <T> T call(java.util.function.Supplier<T> request) {
		try {
			return request.get();
		} catch (RestClientException e) {
			throw new RentDealException("카카오 주소 조회 실패", e);
		}
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record RegionResponse(List<RegionDocument> documents) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record RegionDocument(
		@JsonProperty("region_type") String regionType,
		String code,
		@JsonProperty("region_1depth_name") String region1,
		@JsonProperty("region_2depth_name") String region2,
		@JsonProperty("region_3depth_name") String region3
	) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record AddressResponse(List<AddressDocument> documents) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record AddressDocument(String x, String y) {
	}
}
