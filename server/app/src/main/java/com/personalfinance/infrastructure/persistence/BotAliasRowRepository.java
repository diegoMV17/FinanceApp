package com.personalfinance.infrastructure.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Consultas derivadas del nombre del método: ningún SQL armado a mano. */
interface BotAliasRowRepository extends JpaRepository<BotAliasRow, UUID> {

    List<BotAliasRow> findAllByOrderByCreatedAtAscIdAsc();

    Optional<BotAliasRow> findByAlias(String alias);
}
