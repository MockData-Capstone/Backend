package com.mockdata.zipfit.rentdeal;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/** 정해진 시간 동안만 값을 들고 있는 단순 캐시. 실패(예외)는 담지 않아 다음 요청에서 다시 묻는다. */
class TtlCache<K, V> {

	private record Entry<V>(V value, Instant expiresAt) {
	}

	private final ConcurrentHashMap<K, Entry<V>> map = new ConcurrentHashMap<>();
	private final Duration ttl;

	TtlCache(Duration ttl) {
		this.ttl = ttl;
	}

	V get(K key, Supplier<V> loader) {
		Entry<V> entry = map.get(key);
		Instant now = Instant.now();
		if (entry != null && entry.expiresAt().isAfter(now)) {
			return entry.value();
		}
		V value = loader.get();
		map.put(key, new Entry<>(value, now.plus(ttl)));
		return value;
	}
}
