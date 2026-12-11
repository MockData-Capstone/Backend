package com.mockdata.zipfit.rentdeal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** 브이월드 읍면동 경계 응답 읽기 */
class VWorldDongBoundarySourceTest {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private static VWorldDongBoundarySource.Wrapper read(String json) {
		return MAPPER.readValue(json, VWorldDongBoundarySource.Wrapper.class);
	}

	@Test
	@DisplayName("MultiPolygon의 다각형마다 바깥 고리만 [위도, 경도]로 바꾸고, 구멍과 점 3개 미만 고리는 뺀다")
	void outlines() {
		var wrapper = read("""
			{"response":{"status":"OK","result":{"featureCollection":{"features":[{
			  "geometry":{"type":"MultiPolygon","coordinates":[
			    [[[128.48,35.85],[128.49,35.85],[128.49,35.86],[128.48,35.85]],
			     [[128.485,35.852],[128.486,35.852],[128.486,35.853],[128.485,35.852]]],
			    [[[128.50,35.87],[128.5000004,35.8700004]]],
			    [[[128.51,35.88],[128.52,35.88],[128.52,35.89],[128.51,35.88]]]]},
			  "properties":{"emd_kor_nm":"신당동","emd_cd":"27290107"}}]}}}}
			""");

		List<List<double[]>> rings = VWorldDongBoundarySource.pick(wrapper, "신당동").orElseThrow();

		assertThat(rings).hasSize(2);
		assertThat(rings.get(0)).hasSize(4);
		assertThat(rings.get(0).get(1)).containsExactly(35.85, 128.49);
		assertThat(rings.get(1).get(0)).containsExactly(35.88, 128.51);
	}

	@Test
	@DisplayName("동 이름이 다르거나 결과가 없으면 비어 있다")
	void mismatch() {
		var other = read("""
			{"response":{"status":"OK","result":{"featureCollection":{"features":[{
			  "geometry":{"type":"MultiPolygon","coordinates":[[[[128.48,35.85],[128.49,35.85],[128.49,35.86]]]]},
			  "properties":{"emd_kor_nm":"이곡동"}}]}}}}
			""");
		assertThat(VWorldDongBoundarySource.pick(other, "신당동")).isEmpty();
		assertThat(VWorldDongBoundarySource.pick(read("{\"response\":{\"status\":\"NOT_FOUND\"}}"), "신당동")).isEmpty();
	}

	@Test
	@DisplayName("키 오류 등 상태가 OK가 아니거나 응답이 비면 예외")
	void errors() {
		var error = read("""
			{"response":{"status":"ERROR","error":{"code":"INCORRECT_KEY","text":"인증키 정보가 올바르지 않습니다."}}}
			""");
		assertThatThrownBy(() -> VWorldDongBoundarySource.pick(error, "신당동"))
			.isInstanceOf(RentDealException.class)
			.hasMessageContaining("INCORRECT_KEY");
		assertThatThrownBy(() -> VWorldDongBoundarySource.pick(read("{}"), "신당동"))
			.isInstanceOf(RentDealException.class);
	}
}
