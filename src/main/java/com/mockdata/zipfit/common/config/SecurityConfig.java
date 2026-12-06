package com.mockdata.zipfit.common.config;

import com.mockdata.zipfit.common.security.JwtAuthenticationEntryPoint;
import com.mockdata.zipfit.common.security.JwtAuthenticationFilter;
import com.mockdata.zipfit.common.security.JwtProvider;
import com.mockdata.zipfit.common.storage.LocalFileStorage;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

@Configuration
public class SecurityConfig {

	private final JwtProvider jwtProvider;
	private final JwtAuthenticationEntryPoint jwtAuthenticationEntryPoint;
	private final List<String> allowedOrigins;

	public SecurityConfig(
		JwtProvider jwtProvider,
		JwtAuthenticationEntryPoint jwtAuthenticationEntryPoint,
		@Value("${cors.allowed-origins}") List<String> allowedOrigins
	) {
		this.jwtProvider = jwtProvider;
		this.jwtAuthenticationEntryPoint = jwtAuthenticationEntryPoint;
		this.allowedOrigins = allowedOrigins;
	}

	@Bean
	public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
		http
			.csrf(AbstractHttpConfigurer::disable)
			.formLogin(AbstractHttpConfigurer::disable)
			.httpBasic(AbstractHttpConfigurer::disable)
			.cors(Customizer.withDefaults())
			.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.authorizeHttpRequests(auth -> auth
				.requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
				.requestMatchers("/api/auth/**", "/error").permitAll()
				// WebSocket은 접속 주소의 token으로 핸들러에서 인증한다 (SocketAuthInterceptor).
				.requestMatchers("/ws/**").permitAll()
				.requestMatchers(HttpMethod.GET, LocalFileStorage.URL_PATH + "**").permitAll()
				// 녹화 구간 영상은 video 요소가 부르므로 재생 티켓(?ticket=)으로 컨트롤러에서 확인한다 (TOUR-08).
				.requestMatchers(HttpMethod.GET, "/api/recordings/*/segments/*/video").permitAll()
				// 로그인 전에도 쓰는 조회: 가입 화면의 닉네임 확인, 초대 참여 확인 화면
				.requestMatchers(HttpMethod.GET, "/api/users/nickname-availability", "/api/invitations/*").permitAll()
				.anyRequest().authenticated())
			.exceptionHandling(exception -> exception.authenticationEntryPoint(jwtAuthenticationEntryPoint))
			.addFilterBefore(new JwtAuthenticationFilter(jwtProvider), UsernamePasswordAuthenticationFilter.class);
		return http.build();
	}

	/** 자체 가입 비밀번호는 복호화할 수 없게 BCrypt로 저장한다 (AUTH-01). */
	@Bean
	public PasswordEncoder passwordEncoder() {
		return new BCryptPasswordEncoder();
	}

	@Bean
	public CorsConfigurationSource corsConfigurationSource() {
		CorsConfiguration configuration = new CorsConfiguration();
		configuration.setAllowedOrigins(allowedOrigins);
		configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
		configuration.setAllowedHeaders(List.of("*"));
		// 재발급 토큰 쿠키를 주고받으려면 필요하다. 프론트는 axios에 withCredentials: true를 켠다.
		configuration.setAllowCredentials(true);
		configuration.setMaxAge(3600L);

		UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
		source.registerCorsConfiguration("/**", configuration);
		return source;
	}
}
