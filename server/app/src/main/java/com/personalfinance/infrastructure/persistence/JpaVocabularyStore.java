package com.personalfinance.infrastructure.persistence;

import com.personalfinance.application.bot.MovementKind;
import com.personalfinance.application.bot.TaughtAlias;
import com.personalfinance.application.bot.TaughtWord;
import com.personalfinance.application.port.VocabularyStore;
import com.personalfinance.domain.ledger.AccountId;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * Lo que el dueño le enseñó al bot, contra Postgres.
 *
 * <p>Enseñar es buscar y, si ya estaba, mover; si no, insertar. Dos enseñanzas
 * de la misma palabra a la vez las ordena el índice único: la segunda falla en
 * vez de duplicar, y el que la mandó la vuelve a enseñar.
 */
@Repository
class JpaVocabularyStore implements VocabularyStore {

    private final BotWordRowRepository words;
    private final BotAliasRowRepository aliases;

    JpaVocabularyStore(BotWordRowRepository words, BotAliasRowRepository aliases) {
        this.words = words;
        this.aliases = aliases;
    }

    @Override
    @Transactional(readOnly = true)
    public List<TaughtWord> words() {
        return words.findAllByOrderByCreatedAtAscIdAsc().stream()
                .map(row -> new TaughtWord(
                        row.word(), MovementKind.valueOf(row.kind()), new AccountId(row.categoryId())))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<TaughtAlias> aliases() {
        return aliases.findAllByOrderByCreatedAtAscIdAsc().stream()
                .map(row -> new TaughtAlias(row.alias(), new AccountId(row.accountId())))
                .toList();
    }

    @Override
    @Transactional
    public void teach(TaughtWord word) {
        UUID category = word.category().value();
        words.findByWordAndKind(word.word(), word.kind().name()).ifPresentOrElse(
                row -> row.moveTo(category),
                () -> words.saveAndFlush(
                        new BotWordRow(UUID.randomUUID(), word.word(), word.kind().name(), category)));
    }

    @Override
    @Transactional
    public void teach(TaughtAlias alias) {
        UUID account = alias.account().value();
        aliases.findByAlias(alias.alias()).ifPresentOrElse(
                row -> row.moveTo(account),
                () -> aliases.saveAndFlush(new BotAliasRow(UUID.randomUUID(), alias.alias(), account)));
    }
}
