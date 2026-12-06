package com.mockdata.zipfit.tour;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.mockdata.zipfit.tour.service.RecordingVault;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** TOUR-07 녹화 조각 암호화 (DB 저장용) */
class RecordingVaultTest {

	@TempDir
	Path dir;

	@Test
	@DisplayName("암호화한 조각은 원문이 보이지 않고, 같은 녹화·구간·순번으로만 복호화된다")
	void segmentAad() {
		RecordingVault vault = new RecordingVault(dir.toString(), "", "test-secret-key-for-zipfit-must-be-at-least-32-bytes-long");
		String storageKey = UUID.randomUUID().toString();
		byte[] plain = "hello".getBytes(StandardCharsets.UTF_8);

		byte[] stored = vault.encrypt(storageKey, 0, 0, plain);
		assertThat(stored).hasSize(12 + plain.length + 16);
		assertThat(new String(stored, StandardCharsets.ISO_8859_1)).doesNotContain("hello");
		assertThat(vault.decrypt(storageKey, 0, 0, stored)).isEqualTo(plain);

		// 구간마다 순번이 0부터라, 구간 번호가 다르면 같은 순번이어도 실패해야 한다.
		assertThatThrownBy(() -> vault.decrypt(storageKey, 1, 0, stored)).isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> vault.decrypt(storageKey, 0, 1, stored)).isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> vault.decrypt(UUID.randomUUID().toString(), 0, 0, stored))
			.isInstanceOf(IllegalStateException.class);

		// 다른 키로는 열 수 없다.
		RecordingVault other = new RecordingVault(dir.toString(), "", "another-secret-key-for-zipfit-at-least-32-bytes");
		assertThatThrownBy(() -> other.decrypt(storageKey, 0, 0, stored)).isInstanceOf(IllegalStateException.class);
	}
}
