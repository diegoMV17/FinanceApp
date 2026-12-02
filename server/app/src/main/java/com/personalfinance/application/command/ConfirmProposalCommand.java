package com.personalfinance.application.command;

import com.personalfinance.application.bot.Proposal;
import com.personalfinance.domain.ledger.AccountId;
import com.personalfinance.domain.ledger.PersonId;
import com.personalfinance.domain.ledger.TransactionId;
import java.util.Objects;

/**
 * HU29. El «Sí» del dueño a una propuesta del bot.
 *
 * <p>Los tres ids salen al proponer, no al confirmar: así tocar «Sí» dos veces
 * —o que Telegram entregue el mismo toque dos veces— es un reintento que no
 * escribe nada, igual que el teléfono reintentando con el mismo id. La persona
 * y la cuenta nuevas solo se usan si hacen falta.
 *
 * @param movement   el id del movimiento
 * @param newPerson  el id de la persona, si la propuesta trae a alguien nuevo
 * @param newAccount el id de la cuenta de la persona, si no tiene una de ese lado
 */
public record ConfirmProposalCommand(
        Proposal proposal,
        TransactionId movement,
        PersonId newPerson,
        AccountId newAccount) {

    public ConfirmProposalCommand {
        Objects.requireNonNull(proposal, "proposal");
        Objects.requireNonNull(movement, "movement");
        Objects.requireNonNull(newPerson, "newPerson");
        Objects.requireNonNull(newAccount, "newAccount");
    }
}
