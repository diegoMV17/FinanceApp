package com.personalfinance.application.port;

import com.personalfinance.application.Outcome;
import com.personalfinance.application.bot.BotBook;
import com.personalfinance.application.bot.TaughtAlias;
import com.personalfinance.application.bot.TaughtWord;
import com.personalfinance.application.command.ConfirmProposalCommand;
import com.personalfinance.domain.ledger.Transaction;

/**
 * Lo que la conversación del bot le pide al libro: leerlo, registrar lo
 * confirmado y recordar palabras. Detrás están los casos de uso; este puerto
 * existe para que la conversación se pruebe sin Spring y sin Postgres.
 */
public interface BotLedger {

    BotBook book();

    Outcome<Transaction> confirm(ConfirmProposalCommand command);

    void teach(TaughtWord word);

    void teach(TaughtAlias alias);
}
