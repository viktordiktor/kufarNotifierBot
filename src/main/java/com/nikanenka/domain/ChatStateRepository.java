package com.nikanenka.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

public interface ChatStateRepository extends JpaRepository<ChatState, Long> {

    /** Брошенные черновики мастеров: пользователь начал /new и ушёл. */
    @Transactional
    int deleteByUpdatedAtBefore(Instant cutoff);
}
