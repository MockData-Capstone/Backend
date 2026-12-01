package com.mockdata.zipfit.rentdeal;

import java.io.StringReader;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

/**
 * 공공데이터포털 국토교통부 전월세 실거래가 API (XML).
 * https://www.data.go.kr/data/15126473/openapi.do (연립다세대), https://www.data.go.kr/data/15126475/openapi.do (오피스텔),
 * https://www.data.go.kr/data/15126472/openapi.do (단독/다가구)
 */
public class MolitRentDealSource implements RentDealSource {

	static final String BASE_URL = "https://apis.data.go.kr/1613000";
	private static final int PAGE_SIZE = 1000;
	private static final int MAX_PAGES = 5;
	private static final DateTimeFormatter YM = DateTimeFormatter.ofPattern("yyyyMM");

	private final RestClient restClient;
	private final String baseUrl;
	private final String encodedKey;

	public MolitRentDealSource(String serviceKey, Duration connectTimeout, Duration readTimeout) {
		this(BASE_URL, serviceKey, connectTimeout, readTimeout);
	}

	MolitRentDealSource(String baseUrl, String serviceKey, Duration connectTimeout, Duration readTimeout) {
		SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
		requestFactory.setConnectTimeout(connectTimeout);
		requestFactory.setReadTimeout(readTimeout);
		this.restClient = RestClient.builder().requestFactory(requestFactory).build();
		this.baseUrl = baseUrl;
		// 포털은 인코딩된 키와 디코딩된 키를 둘 다 준다. 어느 쪽을 넣어도 한 번만 인코딩되게 한다(+, /, = 이 섞여 있다).
		this.encodedKey = serviceKey.contains("%") ? serviceKey : URLEncoder.encode(serviceKey, StandardCharsets.UTF_8);
	}

	@Override
	public boolean available() {
		return true;
	}

	@Override
	public List<Record> fetch(HousingType type, String lawdCode, YearMonth month) {
		List<Record> records = new ArrayList<>();
		for (int page = 1; page <= MAX_PAGES; page++) {
			URI uri = URI.create("%s/%s/get%s?serviceKey=%s&LAWD_CD=%s&DEAL_YMD=%s&pageNo=%d&numOfRows=%d".formatted(
				baseUrl, type.service(), type.service(), encodedKey, lawdCode, month.format(YM), page, PAGE_SIZE));
			String xml;
			try {
				xml = restClient.get().uri(uri).retrieve().body(String.class);
			} catch (RestClientException e) {
				throw new RentDealException("실거래가 호출 실패: " + type.service(), e);
			}
			Page parsed = parse(xml, type);
			records.addAll(parsed.records());
			if (parsed.records().isEmpty() || page * PAGE_SIZE >= parsed.totalCount()) {
				break;
			}
		}
		return records;
	}

	record Page(List<Record> records, int totalCount) {
	}

	/** 응답 XML → 계약 목록. 결과 코드가 정상(00, 000)이 아니면 예외 */
	static Page parse(String xml, HousingType type) {
		Document doc;
		try {
			DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
			factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
			factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
			doc = factory.newDocumentBuilder().parse(new InputSource(new StringReader(xml == null ? "" : xml)));
		} catch (Exception e) {
			throw new RentDealException("실거래가 응답이 XML이 아닙니다.", e);
		}
		Element root = doc.getDocumentElement();
		String code = text(root, "resultCode");
		if (code == null) {
			// 키 오류 등은 <OpenAPI_ServiceResponse>의 returnAuthMsg로 온다
			throw new RentDealException("실거래가 오류: " + firstNonNull(text(root, "returnAuthMsg"), text(root, "errMsg"), "응답 형식 오류"));
		}
		if (!code.equals("00") && !code.equals("000")) {
			throw new RentDealException("실거래가 오류 " + code + ": " + text(root, "resultMsg"));
		}
		List<Record> records = new ArrayList<>();
		NodeList items = root.getElementsByTagName("item");
		for (int i = 0; i < items.getLength(); i++) {
			Element item = (Element) items.item(i);
			Integer deposit = integer(text(item, "deposit"));
			Integer rent = integer(text(item, "monthlyRent"));
			Integer year = integer(text(item, "dealYear"));
			Integer month = integer(text(item, "dealMonth"));
			Integer day = integer(text(item, "dealDay"));
			if (deposit == null || rent == null || year == null || month == null) {
				continue;
			}
			records.add(new Record(type, trim(text(item, "umdNm")), trim(text(item, "jibun")),
				trim(text(item, type.nameField())), deposit, rent, decimal(text(item, type.areaField())),
				integer(text(item, "floor")), integer(text(item, "buildYear")),
				LocalDate.of(year, month, day == null ? 1 : day)));
		}
		Integer total = integer(text(root, "totalCount"));
		return new Page(records, total == null ? records.size() : total);
	}

	private static String text(Element parent, String tag) {
		NodeList nodes = parent.getElementsByTagName(tag);
		return nodes.getLength() == 0 ? null : nodes.item(0).getTextContent();
	}

	private static String trim(String s) {
		return s == null || s.isBlank() ? null : s.strip();
	}

	/** "1,000", " 45 " → 정수. 숫자가 없으면 null */
	private static Integer integer(String s) {
		if (s == null) {
			return null;
		}
		String digits = s.replaceAll("[^0-9-]", "");
		try {
			return digits.isEmpty() || digits.equals("-") ? null : Integer.parseInt(digits);
		} catch (NumberFormatException e) {
			return null;
		}
	}

	private static Double decimal(String s) {
		try {
			return s == null || s.isBlank() ? null : Double.parseDouble(s.strip().replace(",", ""));
		} catch (NumberFormatException e) {
			return null;
		}
	}

	private static String firstNonNull(String... values) {
		for (String v : values) {
			if (v != null && !v.isBlank()) {
				return v.strip();
			}
		}
		return null;
	}
}
