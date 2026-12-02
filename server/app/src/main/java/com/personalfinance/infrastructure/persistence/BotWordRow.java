package com.personalfinance.infrastructure.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** Una fila de {@code bot_words}: una palabra de gasto o de ingreso y su categoría. */
@Entity
@Table(name = "bot_words")
class BotWordRow extends AssignedIdRow {

    @Id
    private UUID id;

    @Column(name = "word", nullable = false, updatable = false)
    private String word;

    @Column(name = "kind", nullable = false, updatable = false)
    private String kind;

    @Column(name = "category_id", nullable = false)
    private UUID categoryId;

    /** La pone la base. Solo se lee, para cargar en el orden de llegada. */
    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    /** Lo exige JPA. */
    protected BotWordRow() {
    }

    BotWordRow(UUID id, String word, String kind, UUID categoryId) {
        this.id = id;
        this.word = word;
        this.kind = kind;
        this.categoryId = categoryId;
    }

    @Override
    public UUID getId() {
        return id;
    }

    String word() {
        return word;
    }

    String kind() {
        return kind;
    }

    UUID categoryId() {
        return categoryId;
    }

    void moveTo(UUID category) {
        this.categoryId = category;
    }
}
