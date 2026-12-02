package com.personalfinance.infrastructure.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** Una fila de {@code bot_aliases}: cómo llama el dueño a una de sus cuentas. */
@Entity
@Table(name = "bot_aliases")
class BotAliasRow extends AssignedIdRow {

    @Id
    private UUID id;

    @Column(name = "alias", nullable = false, updatable = false)
    private String alias;

    @Column(name = "account_id", nullable = false)
    private UUID accountId;

    /** La pone la base. Solo se lee, para cargar en el orden de llegada. */
    @Column(name = "created_at", insertable = false, updatable = false)
    private Instant createdAt;

    /** Lo exige JPA. */
    protected BotAliasRow() {
    }

    BotAliasRow(UUID id, String alias, UUID accountId) {
        this.id = id;
        this.alias = alias;
        this.accountId = accountId;
    }

    @Override
    public UUID getId() {
        return id;
    }

    String alias() {
        return alias;
    }

    UUID accountId() {
        return accountId;
    }

    void moveTo(UUID account) {
        this.accountId = account;
    }
}
