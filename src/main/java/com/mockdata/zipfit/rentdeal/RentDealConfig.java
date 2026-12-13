package com.mockdata.zipfit.rentdeal;

import java.time.Duration;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Slf4j
@Configuration
public class RentDealConfig {

	@Bean
	public RentDealSource rentDealSource(
		@Value("${rentdeal.service-key:}") String serviceKey,
		@Value("${location.connect-timeout:3s}") Duration connectTimeout,
		@Value("${rentdeal.read-timeout:10s}") Duration readTimeout
	) {
		if (serviceKey.isBlank()) {
			log.warn("DATA_GO_KR_SERVICE_KEY가 없어 실거래가를 보여 주지 않습니다 (매물 사이트 링크만 제공).");
			return Unavailable.SOURCE;
		}
		return new MolitRentDealSource(serviceKey, connectTimeout, readTimeout);
	}

	@Bean
	public AddressLocator addressLocator(
		@Value("${location.kakao.rest-api-key:}") String restApiKey,
		@Value("${location.connect-timeout:3s}") Duration connectTimeout,
		@Value("${location.read-timeout:10s}") Duration readTimeout
	) {
		if (restApiKey.isBlank()) {
			return Unavailable.LOCATOR;
		}
		return new KakaoAddressLocator(restApiKey, connectTimeout, readTimeout);
	}

	@Bean
	public DongBoundarySource dongBoundarySource(
		@Value("${location.vworld.api-key:}") String apiKey,
		@Value("${location.vworld.domain:}") String domain,
		@Value("${location.connect-timeout:3s}") Duration connectTimeout,
		@Value("${location.read-timeout:10s}") Duration readTimeout
	) {
		if (apiKey.isBlank() || domain.isBlank()) {
			log.warn("VWORLD_API_KEY 또는 VWORLD_DOMAIN이 없어 추천 범위의 법정동 경계를 보내지 않습니다.");
			return Unavailable.BOUNDARY;
		}
		return new VWorldDongBoundarySource(apiKey, domain, connectTimeout, readTimeout);
	}

	/** 키가 없을 때 쓰는 구현. available()이 false라 서비스가 부르지 않는다. */
	private static final class Unavailable {

		static final DongBoundarySource BOUNDARY = new DongBoundarySource() {
			@Override
			public boolean available() {
				return false;
			}

			@Override
			public Optional<List<List<double[]>>> boundaryAt(double latitude, double longitude, String dong) {
				return Optional.empty();
			}
		};

		static final RentDealSource SOURCE = new RentDealSource() {
			@Override
			public boolean available() {
				return false;
			}

			@Override
			public List<Record> fetch(HousingType type, String lawdCode, YearMonth month) {
				return List.of();
			}
		};

		static final AddressLocator LOCATOR = new AddressLocator() {
			@Override
			public boolean available() {
				return false;
			}

			@Override
			public Optional<Region> regionAt(double latitude, double longitude) {
				return Optional.empty();
			}

			@Override
			public Optional<double[]> locate(String address) {
				return Optional.empty();
			}

			@Override
			public Optional<FoundAddress> search(String query) {
				return Optional.empty();
			}
		};
	}
}
