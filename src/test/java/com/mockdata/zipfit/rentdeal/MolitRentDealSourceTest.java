package com.mockdata.zipfit.rentdeal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.mockdata.zipfit.rentdeal.RentDealSource.Record;
import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 국토교통부 전월세 실거래가 응답 읽기 */
class MolitRentDealSourceTest {

	private static final String OK = """
		<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
		<response><header><resultCode>000</resultCode><resultMsg>OK</resultMsg></header>
		<body><items>
		<item><buildYear>2015</buildYear><dealDay>5</dealDay><dealMonth>11</dealMonth><dealYear>2026</dealYear>
		<deposit>1,000</deposit><excluUseAr>29.97</excluUseAr><floor>3</floor><jibun>123-4</jibun>
		<mhouseNm>범어빌라</mhouseNm><monthlyRent> 45</monthlyRent><sggCd>27260</sggCd><umdNm>범어동</umdNm></item>
		<item><dealYear>2026</dealYear><dealMonth>11</dealMonth><deposit>15000</deposit><monthlyRent>0</monthlyRent>
		<umdNm>범어동</umdNm><jibun> </jibun></item>
		</items><numOfRows>1000</numOfRows><pageNo>1</pageNo><totalCount>2</totalCount></body></response>
		""";

	@Test
	@DisplayName("쉼표·공백이 든 금액과 빈 지번을 읽는다")
	void parse() {
		MolitRentDealSource.Page page = MolitRentDealSource.parse(OK.strip(), HousingType.ROW_HOUSE);

		assertThat(page.totalCount()).isEqualTo(2);
		Record first = page.records().getFirst();
		assertThat(first).isEqualTo(new Record(HousingType.ROW_HOUSE, "범어동", "123-4", "범어빌라", 1000, 45, 29.97, 3,
			2015, LocalDate.of(2026, 11, 5)));
		Record jeonse = page.records().get(1);
		assertThat(jeonse.jibun()).isNull();
		assertThat(jeonse.monthlyRent()).isZero();
		assertThat(jeonse.contractDate()).isEqualTo(LocalDate.of(2026, 11, 1));
	}

	@Test
	@DisplayName("키 오류 등 결과 코드가 정상이 아니면 예외")
	void errors() {
		assertThatThrownBy(() -> MolitRentDealSource.parse("""
			<OpenAPI_ServiceResponse><cmmMsgHeader><errMsg>SERVICE ERROR</errMsg>
			<returnAuthMsg>SERVICE_KEY_IS_NOT_REGISTERED_ERROR</returnAuthMsg><returnReasonCode>30</returnReasonCode>
			</cmmMsgHeader></OpenAPI_ServiceResponse>""", HousingType.OFFICETEL))
			.isInstanceOf(RentDealException.class).hasMessageContaining("SERVICE_KEY_IS_NOT_REGISTERED_ERROR");
		assertThatThrownBy(() -> MolitRentDealSource.parse(
			"<response><header><resultCode>03</resultCode><resultMsg>NO_DATA</resultMsg></header></response>",
			HousingType.OFFICETEL))
			.isInstanceOf(RentDealException.class).hasMessageContaining("NO_DATA");
		assertThatThrownBy(() -> MolitRentDealSource.parse("not xml", HousingType.OFFICETEL))
			.isInstanceOf(RentDealException.class);
	}
}
