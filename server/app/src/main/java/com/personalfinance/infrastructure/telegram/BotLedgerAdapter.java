package com.personalfinance.infrastructure.telegram;

import com.personalfinance.application.Outcome;
import com.personalfinance.application.bot.BotBook;
import com.personalfinance.application.bot.TaughtAlias;
import com.personalfinance.application.bot.TaughtWord;
import com.personalfinance.application.command.ConfirmProposalCommand;
import com.personalfinance.application.port.BotLedger;
import com.personalfinance.application.usecase.ConfirmProposal;
import com.personalfinance.application.usecase.ReadBotBook;
import com.personalfinance.application.usecase.TeachAlias;
import com.personalfinance.application.usecase.TeachWord;
import com.personalfinance.domain.ledger.Transaction;

/** La conversación del bot hablando con los casos de uso. */
final class BotLedgerAdapter implements BotLedger {

    private final BotProperties properties;
    private final ReadBotBook readBotBook;
    private final ConfirmProposal confirmProposal;
    private final TeachWord teachWord;
    private final TeachAlias teachAlias;

    BotLedgerAdapter(
            BotProperties properties,
            ReadBotBook readBotBook,
            ConfirmProposal confirmProposal,
            TeachWord teachWord,
            TeachAlias teachAlias) {

        this.properties = properties;
        this.readBotBook = readBotBook;
        this.confirmProposal = confirmProposal;
        this.teachWord = teachWord;
        this.teachAlias = teachAlias;
    }

    @Override
    public BotBook book() {
        return readBotBook.read(properties.defaultAccount(), properties.cashAccount());
    }

    @Override
    public Outcome<Transaction> confirm(ConfirmProposalCommand command) {
        return confirmProposal.execute(command);
    }

    @Override
    public void teach(TaughtWord word) {
        teachWord.execute(word);
    }

    @Override
    public void teach(TaughtAlias alias) {
        teachAlias.execute(alias);
    }
}
