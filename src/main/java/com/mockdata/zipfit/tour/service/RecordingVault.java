package com.mockdata.zipfit.tour.service;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.Comparator;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 녹화 조각을 AES-256-GCM으로 암호화해 디스크에 둔다 (TOUR-07).
 * 파일은 {recording.dir}/{storageKey}/{순번}.bin 이고 [IV 12바이트][암호문+인증 태그] 순서다.
 * 순번과 storageKey를 AAD로 넣어 조각을 다른 녹화나 다른 순서로 바꿔 끼우면 복호화가 실패한다.
 * 이 폴더는 /uploads처럼 공개로 서빙하지 않고, 영상은 권한을 확인한 API로만 복호화해 내보낸다.
 */
@Slf4j
@Component
public class RecordingVault {

	private static final String TRANSFORMATION = "AES/GCM/NoPadding";
	private static final int IV_BYTES = 12;
	private static final int TAG_BITS = 128;
	private static final Pattern STORAGE_KEY = Pattern.compile("[0-9a-f-]{36}");

	private final Path root;
	private final SecretKey key;
	private final SecureRandom random = new SecureRandom();

	public RecordingVault(
		@Value("${recording.dir}") String dir,
		@Value("${recording.encryption-key:}") String encodedKey,
		@Value("${jwt.secret}") String jwtSecret
	) {
		this.root = Paths.get(dir).toAbsolutePath().normalize();
		this.key = new SecretKeySpec(resolveKey(encodedKey, jwtSecret), "AES");
	}

	/** RECORDING_ENCRYPTION_KEY(Base64 32바이트)를 쓴다. 비어 있으면 JWT 비밀값에서 파생한다(개발용). */
	private static byte[] resolveKey(String encodedKey, String jwtSecret) {
		if (encodedKey != null && !encodedKey.isBlank()) {
			byte[] decoded = Base64.getDecoder().decode(encodedKey.trim());
			if (decoded.length != 32) {
				throw new IllegalStateException("RECORDING_ENCRYPTION_KEY는 Base64로 인코딩한 32바이트여야 한다. 예: openssl rand -base64 32");
			}
			return decoded;
		}
		log.warn("RECORDING_ENCRYPTION_KEY가 없어 JWT_SECRET에서 녹화 암호화 키를 만든다. 배포 서버에서는 따로 설정한다.");
		try {
			return MessageDigest.getInstance("SHA-256")
				.digest(("zipfit-recording:" + jwtSecret).getBytes(StandardCharsets.UTF_8));
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException(e);
		}
	}

	public void write(String storageKey, int seq, byte[] plain) {
		byte[] iv = new byte[IV_BYTES];
		random.nextBytes(iv);
		byte[] encrypted;
		try {
			Cipher cipher = Cipher.getInstance(TRANSFORMATION);
			cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
			cipher.updateAAD(aad(storageKey, seq));
			encrypted = cipher.doFinal(plain);
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException("녹화 조각 암호화 실패", e);
		}
		Path target = chunkPath(storageKey, seq);
		try {
			Files.createDirectories(target.getParent());
			Files.write(target, ByteBuffer.allocate(iv.length + encrypted.length).put(iv).put(encrypted).array());
		} catch (IOException e) {
			throw new UncheckedIOException("녹화 조각 저장 실패: " + target, e);
		}
	}

	public byte[] read(String storageKey, int seq) {
		Path source = chunkPath(storageKey, seq);
		try {
			byte[] stored = Files.readAllBytes(source);
			Cipher cipher = Cipher.getInstance(TRANSFORMATION);
			cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, Arrays.copyOf(stored, IV_BYTES)));
			cipher.updateAAD(aad(storageKey, seq));
			return cipher.doFinal(stored, IV_BYTES, stored.length - IV_BYTES);
		} catch (IOException e) {
			throw new UncheckedIOException("녹화 조각 읽기 실패: " + source, e);
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException("녹화 조각 복호화 실패: " + source, e);
		}
	}

	/** 조각을 순서대로 복호화해 이어 붙여 내보낸다. 한 번에 조각 하나만 메모리에 둔다. */
	public void copyTo(String storageKey, int chunkCount, OutputStream out) throws IOException {
		for (int seq = 0; seq < chunkCount; seq++) {
			out.write(read(storageKey, seq));
		}
		out.flush();
	}

	public void deleteAll(String storageKey) {
		Path dir = directory(storageKey);
		if (!Files.exists(dir)) {
			return;
		}
		try (Stream<Path> files = Files.walk(dir)) {
			files.sorted(Comparator.reverseOrder()).forEach(path -> {
				try {
					Files.deleteIfExists(path);
				} catch (IOException e) {
					log.warn("녹화 파일 삭제 실패: {}", path, e);
				}
			});
		} catch (IOException e) {
			log.warn("녹화 폴더 삭제 실패: {}", dir, e);
		}
	}

	public boolean exists(String storageKey) {
		return Files.exists(directory(storageKey));
	}

	Path chunkPath(String storageKey, int seq) {
		return directory(storageKey).resolve("%06d.bin".formatted(seq));
	}

	private Path directory(String storageKey) {
		if (!STORAGE_KEY.matcher(storageKey).matches()) {
			throw new IllegalArgumentException("잘못된 storageKey: " + storageKey);
		}
		return root.resolve(storageKey).normalize();
	}

	private static byte[] aad(String storageKey, int seq) {
		return (storageKey + ":" + seq).getBytes(StandardCharsets.UTF_8);
	}
}
