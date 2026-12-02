package com.personalfinance.infrastructure.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Consultas derivadas del nombre del método: ningún SQL armado a mano. */
interface BotWordRowRepository extends JpaRepository<BotWordRow, UUID> {

    List<BotWordRow> findAllByOrderByCreatedAtAscIdAsc();

    Optional<BotWordRow> findByWordAndKind(String word, String kind);
}
