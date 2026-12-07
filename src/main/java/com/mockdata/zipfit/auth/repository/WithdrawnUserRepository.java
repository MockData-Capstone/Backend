package com.mockdata.zipfit.auth.repository;

import com.mockdata.zipfit.auth.entity.WithdrawnUser;
import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface WithdrawnUserRepository extends JpaRepository<WithdrawnUser, Long> {

	List<WithdrawnUser> findAllByUserId(Long userId);

	/** 보관 기간이 지난 기록을 한 번에 지운다. */
	@Modifying
	@Query("delete from WithdrawnUser w where w.expiresAt <= :now")
	int deleteExpired(@Param("now") Instant now);
}
