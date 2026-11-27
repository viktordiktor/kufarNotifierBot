package com.nikanenka.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * Состояние диалога мастера создания подписки.
 */
@Entity
@Table(name = "chat_states")
public class ChatState {

    @Id
    private Long chatId;

    @Column(nullable = false)
    private String step = "IDLE";

    @Column(length = 4000)
    private String payload = "{}";

    @Column(nullable = false)
    private Instant updatedAt = Instant.now();

    public Long getChatId() {
        return chatId;
    }

    public void setChatId(Long chatId) {
        this.chatId = chatId;
    }

    public String getStep() {
        return step;
    }

    public void setStep(String step) {
        this.step = step;
    }

    public String getPayload() {
        return payload;
    }

    public void setPayload(String payload) {
        this.payload = payload;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }
}
