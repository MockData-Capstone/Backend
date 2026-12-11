package com.mockdata.zipfit.rentdeal;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * 브이월드 데이터 API의 읍면동 경계(LT_C_ADEMD_INFO, 법정동). https://www.vworld.kr/dev/v4dv_2ddataguide2_s001.do
 * 일조 추정의 건물정보와 같은 인증키·서비스 URL(domain)을 쓴다.
 */
public class VWorldDongBoundarySource implements DongBoundarySource {

	private static final String BASE_URL = "https://api.vworld.kr/req/data";

	private final RestClient restClient;
	private final String apiKey;
	private final String domain;

	public VWorldDongBoundarySource(String apiKey, String domain, Duration connectTimeout, Duration readTimeout) {
		SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
		requestFactory.setConnectTimeout(connectTimeout);
		requestFactory.setReadTimeout(readTimeout);
		this.restClient = RestClient.builder()
			.baseUrl(BASE_URL)
			.requestFactory(requestFactory)
			.build();
		this.apiKey = apiKey;
		this.domain = domain;
	}

	@Override
	public boolean available() {
		return true;
	}

	@Override
	public Optional<List<List<double[]>>> boundaryAt(double latitude, double longitude, String dong) {
		String point = String.format(Locale.ROOT, "POINT(%.6f %.6f)", longitude, latitude);
		Wrapper wrapper;
		try {
			wrapper = restClient.get()
				.uri(uri -> uri
					.queryParam("service", "data")
					.queryParam("version", "2.0")
					.queryParam("request", "GetFeature")
					.queryParam("data", "LT_C_ADEMD_INFO")
					.queryParam("format", "json")
					.queryParam("crs", "EPSG:4326")
					.queryParam("geometry", true)
					.queryParam("attribute", true)
					.queryParam("geomFilter", point)
					.queryParam("key", apiKey)
					.queryParam("domain", domain)
					.build())
				.retrieve()
				.body(Wrapper.class);
		} catch (RestClientException e) {
			throw new RentDealException("브이월드 법정동 경계 조회 실패", e);
		}
		return pick(wrapper, dong);
	}

	/** 응답에서 이름이 dong인 법정동의 경계를 꺼낸다. 오류 상태면 예외 */
	static Optional<List<List<double[]>>> pick(Wrapper wrapper, String dong) {
		Response response = wrapper == null ? null : wrapper.response();
		if (response == null) {
			throw new RentDealException("브이월드 법정동 경계 응답이 비어 있습니다.");
		}
		if ("NOT_FOUND".equals(response.status())) {
			return Optional.empty();
		}
		if (!"OK".equals(response.status())) {
			String error = response.error() == null ? response.status() : response.error().code() + " " + response.error().text();
			throw new RentDealException("브이월드 법정동 경계 조회 실패: " + error);
		}
		if (response.result() == null || response.result().featureCollection() == null
			|| response.result().featureCollection().features() == null) {
			return Optional.empty();
		}
		return response.result().featureCollection().features().stream()
			.filter(f -> f.properties() != null && dong.equals(f.properties().name()))
			.findFirst()
			.map(VWorldDongBoundarySource::outlines)
			.filter(rings -> !rings.isEmpty());
	}

	/** MultiPolygon의 다각형마다 바깥 고리(첫 번째 고리)만 [위도, 경도]로 바꾼다 */
	static List<List<double[]>> outlines(Feature feature) {
		List<List<double[]>> rings = new ArrayList<>();
		if (feature.geometry() == null || feature.geometry().coordinates() == null) {
			return rings;
		}
		for (List<List<List<Double>>> polygon : feature.geometry().coordinates()) {
			if (polygon.isEmpty() || polygon.get(0).size() < 3) {
				continue;
			}
			List<double[]> ring = new ArrayList<>(polygon.get(0).size());
			for (List<Double> p : polygon.get(0)) {
				ring.add(new double[] {round(p.get(1)), round(p.get(0))});
			}
			rings.add(ring);
		}
		return rings;
	}

	/** 소수점 6자리(약 10cm)면 지도에 충분하고 응답이 작아진다 */
	private static double round(double value) {
		return Math.round(value * 1e6) / 1e6;
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record Wrapper(Response response) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record Response(String status, Error error, Result result) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record Error(String code, String text) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record Result(FeatureCollection featureCollection) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record FeatureCollection(List<Feature> features) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record Feature(Geometry geometry, Properties properties) {
	}

	/** MultiPolygon: 다각형 > 고리 > 점 > {경도, 위도} */
	@JsonIgnoreProperties(ignoreUnknown = true)
	record Geometry(String type, List<List<List<List<Double>>>> coordinates) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record Properties(@JsonProperty("emd_kor_nm") String name) {
	}
}
