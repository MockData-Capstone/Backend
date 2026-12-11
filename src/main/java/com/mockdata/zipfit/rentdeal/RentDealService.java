package com.mockdata.zipfit.rentdeal;

import com.mockdata.zipfit.condition.service.ConditionService;
import com.mockdata.zipfit.listinglink.ListingFilter;
import com.mockdata.zipfit.listinglink.ListingSite;
import com.mockdata.zipfit.recommendation.service.RecommendationService;
import com.mockdata.zipfit.rentdeal.AddressLocator.Region;
import com.mockdata.zipfit.rentdeal.RentDealSource.Record;
import com.mockdata.zipfit.workspace.service.WorkspaceAccess;
import java.time.Duration;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 추천 위치 주변 법정동의 전월세 실거래가를 지도에 찍을 수 있게 모은다.
 * <ol>
 *   <li>추천 위치 중심과 반경 radius 둘레 8곳의 법정동을 구한다. 이 동들이 추천 범위이고, 지도에는 동 경계로 그린다.</li>
 *   <li>그 시군구들의 최근 몇 달 실거래가를 유형별로 받고, 그 법정동 계약만 남긴다.</li>
 *   <li>연립다세대·오피스텔은 지번 주소를 좌표로 바꿔 돌려준다. 경계와 핀이 맞도록 거리로 다시 거르지 않는다.</li>
 *   <li>단독·다가구는 지번이 없어 법정동별 통계(건수, 보증금·월세 중간값)로 돌려준다.
 *       동 위치는 경계의 가운데(무게중심)이고, 경계가 없거나 가운데가 경계 밖이면 카카오 동 대표 좌표다.</li>
 * </ol>
 * singleDong이면 둘레를 보지 않고 위치가 속한 법정동 하나만 본다 (동 단위 추천·후보지).
 * 실거래가·주소 좌표·동 경계는 메모리에 담아 두고 다시 묻지 않는다 (공공데이터 하루 호출 수가 정해져 있다).
 */
@Slf4j
@Service
public class RentDealService {

	static final int MIN_RADIUS = 100;
	static final int MAX_RADIUS = 1500;
	private static final int MAX_DEALS = 300;
	/** 범위 둘레에서 법정동을 확인하는 점 수 (45° 간격) */
	private static final int SAMPLES = 8;
	/** 원룸으로 볼 계약면적 상한 (㎡). 단독·다가구 통계의 원룸 줄에 쓴다 */
	static final double ONE_ROOM_MAX_AREA = 33.0;
	private static final ZoneId KST = ZoneId.of("Asia/Seoul");

	private final RentDealSource source;
	private final AddressLocator locator;
	private final DongBoundarySource boundaries;
	private final WorkspaceAccess workspaceAccess;
	private final ConditionService conditionService;
	private final RecommendationService recommendationService;
	private final List<ListingSite> sites;
	private final int months;
	private final TtlCache<String, List<Record>> dealCache = new TtlCache<>(Duration.ofHours(12));
	private final TtlCache<String, Optional<double[]>> pointCache = new TtlCache<>(Duration.ofDays(30));
	private final TtlCache<String, Optional<Region>> regionCache = new TtlCache<>(Duration.ofDays(30));
	private final TtlCache<String, Optional<List<List<double[]>>>> boundaryCache = new TtlCache<>(Duration.ofDays(30));
	private final ExecutorService pool = Executors.newFixedThreadPool(6);

	public RentDealService(
		RentDealSource source,
		AddressLocator locator,
		DongBoundarySource boundaries,
		WorkspaceAccess workspaceAccess,
		ConditionService conditionService,
		RecommendationService recommendationService,
		List<ListingSite> sites,
		@Value("${rentdeal.months:6}") int months
	) {
		this.source = source;
		this.locator = locator;
		this.boundaries = boundaries;
		this.workspaceAccess = workspaceAccess;
		this.conditionService = conditionService;
		this.recommendationService = recommendationService;
		this.sites = sites;
		this.months = months;
	}

	@jakarta.annotation.PreDestroy
	void close() {
		pool.shutdownNow();
	}

	public RentDealsResponse find(Long workspaceId, Long userId, double latitude, double longitude, int radiusMeters,
		boolean singleDong) {
		workspaceAccess.requireMember(workspaceId, userId);
		int radius = Math.clamp(radiusMeters, MIN_RADIUS, MAX_RADIUS);
		ListingFilter filter = currentFilter(workspaceId);
		YearMonth to = YearMonth.now(KST);
		YearMonth from = to.minusMonths(months - 1L);
		List<RentDealsResponse.Link> areaLinks = links(latitude, longitude, filter);
		if (!source.available() || !locator.available()) {
			return new RentDealsResponse(false, false, from.toString(), to.toString(), areaLinks, List.of(), List.of());
		}

		AtomicBoolean partial = new AtomicBoolean(false);
		Map<Region, double[]> regions = regionsAround(latitude, longitude, radius, singleDong ? 0 : SAMPLES, partial);
		List<Located> located = new ArrayList<>();
		Map<String, Future<Optional<double[]>>> points = new LinkedHashMap<>();
		Map<Region, Future<Optional<List<List<double[]>>>>> outlines = new LinkedHashMap<>();
		Map<Region, List<Record>> detached = new LinkedHashMap<>();
		for (Map.Entry<Region, double[]> entry : regions.entrySet()) {
			Region region = entry.getKey();
			double[] inside = entry.getValue();
			detached.put(region, new ArrayList<>());
			outlines.put(region, pool.submit(() -> boundary(region, inside)));
			points.computeIfAbsent(dongAddress(region), a -> pool.submit(() -> locate(a, partial)));
			for (Record r : records(region.lawdCode(), from, to, partial)) {
				if (!region.dong().equals(r.dong())) {
					continue;
				}
				if (!r.type().mappable()) {
					detached.get(region).add(r);
					continue;
				}
				if (r.jibun() == null) {
					continue;
				}
				String address = region.sigungu() + " " + r.dong() + " " + r.jibun();
				points.computeIfAbsent(address, a -> pool.submit(() -> locate(a, partial)));
				located.add(new Located(r, address));
			}
		}

		List<RentDealsResponse.Deal> deals = new ArrayList<>();
		for (Located l : located) {
			Optional<double[]> point = get(points.get(l.address()), partial);
			if (point.isEmpty()) {
				continue;
			}
			double lat = point.get()[0];
			double lon = point.get()[1];
			Record r = l.record();
			deals.add(new RentDealsResponse.Deal(r.type().label(), r.name(), r.dong() + " " + r.jibun(), r.deposit(),
				r.monthlyRent(), r.area(), r.floor(), r.buildYear(), r.contractDate(), lat, lon,
				filter.matches(r.deposit(), r.monthlyRent(), r.area()), links(lat, lon, filter)));
		}
		deals.sort(Comparator.comparing(RentDealsResponse.Deal::contractDate).reversed());

		List<RentDealsResponse.DongStat> dongStats = new ArrayList<>();
		detached.forEach((region, records) -> {
			List<List<double[]>> boundary = boundaryOf(outlines.get(region));
			Optional<double[]> center = centerOf(boundary).or(() -> get(points.get(dongAddress(region)), partial));
			dongStats.add(dongStat(region, records, center, boundary, filter));
		});
		return new RentDealsResponse(true, partial.get(), from.toString(), to.toString(), areaLinks,
			deals.size() > MAX_DEALS ? List.copyOf(deals.subList(0, MAX_DEALS)) : deals, dongStats);
	}

	private record Located(Record record, String address) {
	}

	private static String dongAddress(Region region) {
		return region.sigungu() + " " + region.dong();
	}

	/** 단독·다가구 계약 → 동 통계. 보증금·월세 중간값은 월세 계약(월세 0 초과)만으로 낸다 */
	private static RentDealsResponse.DongStat dongStat(Region region, List<Record> records, Optional<double[]> center,
		List<List<double[]>> boundary, ListingFilter filter) {
		List<Record> monthly = records.stream().filter(r -> r.monthlyRent() > 0).toList();
		List<Record> oneRoom = monthly.stream()
			.filter(r -> r.area() != null && r.area() <= ONE_ROOM_MAX_AREA).toList();
		int matching = (int) records.stream()
			.filter(r -> filter.matches(r.deposit(), r.monthlyRent(), r.area())).count();
		return new RentDealsResponse.DongStat(region.dong(), center.map(p -> p[0]).orElse(null),
			center.map(p -> p[1]).orElse(null), records.size(), records.size() - monthly.size(), matching,
			prices(monthly), prices(oneRoom), boundary);
	}

	private static RentDealsResponse.Prices prices(List<Record> records) {
		return new RentDealsResponse.Prices(records.size(), median(records.stream().map(Record::deposit).toList()),
			median(records.stream().map(Record::monthlyRent).toList()));
	}

	/** 중간값. 개수가 짝수면 가운데 두 값의 평균(반올림) */
	static Integer median(List<Integer> values) {
		if (values.isEmpty()) {
			return null;
		}
		List<Integer> sorted = values.stream().sorted().toList();
		int n = sorted.size();
		return n % 2 == 1 ? sorted.get(n / 2) : Math.round((sorted.get(n / 2 - 1) + sorted.get(n / 2)) / 2f);
	}

	/** 확정 조건이 있으면 그것, 없으면 최근 분석 초안 */
	private ListingFilter currentFilter(Long workspaceId) {
		return conditionService.find(workspaceId).map(ListingFilter::of)
			.or(() -> recommendationService.getLatestConditions(workspaceId).map(ListingFilter::of))
			.orElse(ListingFilter.NONE);
	}

	private List<RentDealsResponse.Link> links(double latitude, double longitude, ListingFilter filter) {
		List<RentDealsResponse.Link> links = new ArrayList<>();
		for (ListingSite site : sites) {
			String url;
			try {
				url = site.buildUrl(latitude, longitude, filter);
			} catch (RuntimeException e) {
				url = site.fallbackUrl();
			}
			links.add(new RentDealsResponse.Link(site.code(), site.displayName(), url));
		}
		return links;
	}

	/**
	 * 위치 주변 법정동 (추천 위치를 동 단위로 나눌 때 쓴다). 위치가 속한 동이 먼저고, 나머지는 동 가운데가 가까운 순이다.
	 * 동 가운데는 경계의 무게중심, 없으면 카카오 동 대표 좌표, 그것도 없으면 그 동 안 표본 좌표다.
	 * 키가 없으면 비어 있다. 일부 조회가 실패하면 찾은 동만 준다.
	 */
	public List<DongArea> dongsAround(double latitude, double longitude, int radiusMeters, int limit) {
		if (!locator.available()) {
			return List.of();
		}
		AtomicBoolean partial = new AtomicBoolean(false);
		int radius = Math.clamp(radiusMeters, MIN_RADIUS, MAX_RADIUS);
		Map<Region, double[]> regions = regionsAround(latitude, longitude, radius, SAMPLES, partial);
		List<DongArea> areas = new ArrayList<>();
		for (Map.Entry<Region, double[]> entry : regions.entrySet()) {
			Region region = entry.getKey();
			double[] inside = entry.getValue();
			double[] center = centerOf(boundary(region, inside).orElse(null))
				.or(() -> locate(dongAddress(region), partial))
				.orElse(inside);
			areas.add(new DongArea(region.dong(), dongAddress(region), center[0], center[1]));
		}
		List<DongArea> rest = new ArrayList<>(areas.subList(Math.min(1, areas.size()), areas.size()));
		rest.sort(Comparator.comparingDouble(a -> squaredDistance(latitude, longitude, a.latitude(), a.longitude())));
		List<DongArea> ordered = new ArrayList<>(areas.subList(0, Math.min(1, areas.size())));
		ordered.addAll(rest);
		return List.copyOf(ordered.subList(0, Math.min(limit, ordered.size())));
	}

	/**
	 * @param dong      법정동 (예: 신당동)
	 * @param address   시군구와 법정동 (예: 대구광역시 달서구 신당동). 같은 이름의 동을 가를 때 쓴다
	 * @param latitude  동 가운데 위도
	 * @param longitude 동 가운데 경도
	 */
	public record DongArea(String dong, String address, double latitude, double longitude) {
	}

	private static double squaredDistance(double lat1, double lon1, double lat2, double lon2) {
		double dLat = lat1 - lat2;
		double dLon = (lon1 - lon2) * Math.cos(Math.toRadians(lat1));
		return dLat * dLat + dLon * dLon;
	}

	/**
	 * 경계의 가운데: 가장 넓은 고리의 무게중심. 오목한 동이라 무게중심이 경계 밖이면 비어 있다.
	 * 고리 점은 [위도, 경도]이고, 동 하나 크기에서는 평면으로 셈해도 된다.
	 */
	static Optional<double[]> centerOf(List<List<double[]>> rings) {
		if (rings == null || rings.isEmpty()) {
			return Optional.empty();
		}
		List<double[]> largest = rings.stream().max(Comparator.comparingDouble(r -> Math.abs(signedArea(r)))).orElseThrow();
		if (largest.size() < 3) {
			return Optional.empty();
		}
		// 위경도 값이 커서 그대로 곱하면 자릿수가 깎인다. 첫 꼭짓점을 원점으로 옮겨 셈한다
		double[] origin = largest.get(0);
		List<double[]> ring = largest.stream().map(p -> new double[] {p[0] - origin[0], p[1] - origin[1]}).toList();
		double area = signedArea(ring);
		if (area == 0) {
			return Optional.empty();
		}
		double cLat = 0;
		double cLon = 0;
		for (int i = 0; i < ring.size(); i++) {
			double[] a = ring.get(i);
			double[] b = ring.get((i + 1) % ring.size());
			double cross = a[1] * b[0] - b[1] * a[0];
			cLon += (a[1] + b[1]) * cross;
			cLat += (a[0] + b[0]) * cross;
		}
		double[] center = {origin[0] + cLat / (6 * area), origin[1] + cLon / (6 * area)};
		return contains(largest, center[0], center[1]) ? Optional.of(center) : Optional.empty();
	}

	/** 경도를 x, 위도를 y로 둔 고리 넓이 (방향에 따라 부호가 바뀐다) */
	private static double signedArea(List<double[]> ring) {
		double sum = 0;
		for (int i = 0; i < ring.size(); i++) {
			double[] a = ring.get(i);
			double[] b = ring.get((i + 1) % ring.size());
			sum += a[1] * b[0] - b[1] * a[0];
		}
		return sum / 2;
	}

	/** 점이 고리 안에 있는지 (반직선 교차 횟수) */
	static boolean contains(List<double[]> ring, double latitude, double longitude) {
		boolean inside = false;
		for (int i = 0, j = ring.size() - 1; i < ring.size(); j = i++) {
			double[] a = ring.get(i);
			double[] b = ring.get(j);
			if ((a[0] > latitude) != (b[0] > latitude)
				&& longitude < (b[1] - a[1]) * (latitude - a[0]) / (b[0] - a[0]) + a[1]) {
				inside = !inside;
			}
		}
		return inside;
	}

	/** 중심과 둘레 samples곳(같은 간격)의 법정동. 값은 그 동 안에 있는 표본 좌표 (경계를 찾을 때 쓴다) */
	private Map<Region, double[]> regionsAround(double latitude, double longitude, int radius, int samplesAround,
		AtomicBoolean partial) {
		Map<Region, double[]> regions = new LinkedHashMap<>();
		double dLat = radius / 111_320.0;
		double dLon = radius / (111_320.0 * Math.cos(Math.toRadians(latitude)));
		List<double[]> samples = new ArrayList<>(List.of(new double[] {latitude, longitude}));
		for (int i = 0; i < samplesAround; i++) {
			double a = 2 * Math.PI * i / samplesAround;
			samples.add(new double[] {latitude + dLat * Math.sin(a), longitude + dLon * Math.cos(a)});
		}
		for (double[] p : samples) {
			String key = "%.4f,%.4f".formatted(p[0], p[1]);
			try {
				regionCache.get(key, () -> locator.regionAt(p[0], p[1])).ifPresent(r -> regions.putIfAbsent(r, p));
			} catch (RentDealException e) {
				log.warn("법정동 조회 실패: {}", key, e);
				partial.set(true);
			}
		}
		return regions;
	}

	private List<Record> records(String lawdCode, YearMonth from, YearMonth to, AtomicBoolean partial) {
		List<Record> all = new ArrayList<>();
		for (YearMonth m = from; !m.isAfter(to); m = m.plusMonths(1)) {
			for (HousingType type : HousingType.values()) {
				YearMonth month = m;
				String key = type + ":" + lawdCode + ":" + month;
				try {
					all.addAll(dealCache.get(key, () -> source.fetch(type, lawdCode, month)));
				} catch (RentDealException e) {
					log.warn("실거래가 조회 실패: {}", key, e);
					partial.set(true);
				}
			}
		}
		return all;
	}

	/** 법정동 경계. 키가 없거나 조회에 실패하면 비어 있다 (경계는 그림일 뿐이라 partial로 알리지 않는다) */
	private Optional<List<List<double[]>>> boundary(Region region, double[] inside) {
		if (!boundaries.available()) {
			return Optional.empty();
		}
		try {
			return boundaryCache.get(dongAddress(region), () -> boundaries.boundaryAt(inside[0], inside[1], region.dong()));
		} catch (RentDealException e) {
			log.warn("법정동 경계 조회 실패: {}", dongAddress(region), e);
			return Optional.empty();
		}
	}

	private static List<List<double[]>> boundaryOf(Future<Optional<List<List<double[]>>>> future) {
		try {
			return future.get().orElse(null);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return null;
		} catch (Exception e) {
			return null;
		}
	}

	private Optional<double[]> locate(String address, AtomicBoolean partial) {
		try {
			return pointCache.get(address, () -> locator.locate(address));
		} catch (RentDealException e) {
			log.warn("주소 좌표 변환 실패: {}", address, e);
			partial.set(true);
			return Optional.empty();
		}
	}

	private static Optional<double[]> get(Future<Optional<double[]>> future, AtomicBoolean partial) {
		try {
			return future.get();
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			partial.set(true);
			return Optional.empty();
		} catch (Exception e) {
			partial.set(true);
			return Optional.empty();
		}
	}
}
