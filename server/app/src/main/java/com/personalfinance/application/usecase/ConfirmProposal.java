package com.personalfinance.application.usecase;

import com.personalfinance.application.BookLoader;
import com.personalfinance.application.Outcome;
import com.personalfinance.application.bot.Gap;
import com.personalfinance.application.bot.MovementKind;
import com.personalfinance.application.bot.PersonRef;
import com.personalfinance.application.bot.Proposal;
import com.personalfinance.application.command.BorrowCommand;
import com.personalfinance.application.command.CollectLoanCommand;
import com.personalfinance.application.command.ConfirmProposalCommand;
import com.personalfinance.application.command.ExpenseCommand;
import com.personalfinance.application.command.IncomeCommand;
import com.personalfinance.application.command.LendCommand;
import com.personalfinance.application.command.LinkAccountToPersonCommand;
import com.personalfinance.application.command.MovementCommand;
import com.personalfinance.application.command.OpenAccountCommand;
import com.personalfinance.application.command.OpenPersonCommand;
import com.personalfinance.application.command.PayCardCommand;
import com.personalfinance.application.command.RepayDebtCommand;
import com.personalfinance.application.command.TransferCommand;
import com.personalfinance.application.port.BookLock;
import com.personalfinance.domain.ledger.Account;
import com.personalfinance.domain.ledger.AccountId;
import com.personalfinance.domain.ledger.AccountType;
import com.personalfinance.domain.ledger.Person;
import com.personalfinance.domain.ledger.Transaction;
import com.personalfinance.domain.ledger.TransactionId;
import com.personalfinance.domain.ledger.TransactionSource;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * HU29. Registrar lo que el dueño confirmó en el bot.
 *
 * <p>Puede escribir hasta cuatro cosas —la persona nueva, su cuenta, el vínculo
 * y el movimiento— y las escribe <strong>en una sola transacción</strong>: o
 * queda todo o no queda nada. Sin eso, un movimiento rechazado dejaría a una
 * persona sin cuenta, o una cuenta sin el préstamo que la explicaba.
 *
 * <p>No repite ninguna regla: abre la persona, la cuenta y el vínculo con sus
 * propios casos de uso, y registra con {@link RecordMovement}. Cada uno se suma
 * a esta transacción, toma el mismo candado (el de Postgres es reentrante dentro
 * de una transacción) y deja su propia línea de bitácora. El candado se toma
 * aquí primero, por lo mismo que en todas las escrituras: lo que se cargue
 * después tiene que ser lo último.
 *
 * <p>Un reintento con los mismos ids no escribe nada, porque cada caso de uso
 * reconoce su propio reintento.
 */
@Service
public class ConfirmProposal {

    private final BookLock lock;
    private final BookLoader loader;
    private final OpenPerson openPerson;
    private final OpenAccount openAccount;
    private final LinkAccountToPerson linkAccountToPerson;
    private final RecordMovement recordMovement;

    ConfirmProposal(
            BookLock lock,
            BookLoader loader,
            OpenPerson openPerson,
            OpenAccount openAccount,
            LinkAccountToPerson linkAccountToPerson,
            RecordMovement recordMovement) {

        this.lock = lock;
        this.loader = loader;
        this.openPerson = openPerson;
        this.openAccount = openAccount;
        this.linkAccountToPerson = linkAccountToPerson;
        this.recordMovement = recordMovement;
    }

    /**
     * @return el movimiento que quedó en el libro, o el que ya estaba si esto
     *         era un reintento
     * @throws IllegalArgumentException si la propuesta todavía tiene preguntas:
     *         la conversación no debe ofrecer el «Sí» antes de tiempo
     */
    @Transactional
    public Outcome<Transaction> execute(ConfirmProposalCommand command) {
        Proposal proposal = command.proposal();
        if (!proposal.isComplete()) {
            throw new IllegalArgumentException("una propuesta con preguntas no se confirma");
        }

        lock.acquire();

        AccountId personAccount = proposal.kind().counterpart() == Gap.PERSON
                ? accountOfThePerson(command)
                : null;

        MovementCommand movement = movementOf(command.movement(), proposal, personAccount);
        return recordMovement.execute(movement, TransactionSource.BOT);
    }

    /**
     * La cuenta de la persona del lado que toca: lo que me debe si le presto o
     * me paga, lo que le debo si me presta o le pago. La que ya tiene, o una
     * nueva con su nombre, vinculada a ella.
     *
     * <p>Si tiene más de una abierta de ese lado, la más antigua: su posición
     * suma todas sus cuentas, así que el total que el dueño lee es el mismo.
     */
    private AccountId accountOfThePerson(ConfirmProposalCommand command) {
        Proposal proposal = command.proposal();
        AccountType side = proposal.kind() == MovementKind.LEND
                || proposal.kind() == MovementKind.COLLECT_LOAN
                ? AccountType.RECEIVABLE
                : AccountType.PAYABLE;

        Person person = switch (proposal.person()) {
            case PersonRef.Known known -> loader.load().directory().require(known.id());
            case PersonRef.Newcomer newcomer -> openPerson.execute(
                    new OpenPersonCommand(command.newPerson(), newcomer.name())).value();
        };

        Optional<Account> existing = loader.load().chart().selectableOf(person).stream()
                .filter(account -> account.type() == side)
                .findFirst();
        if (existing.isPresent()) {
            return existing.get().id();
        }

        openAccount.execute(new OpenAccountCommand(command.newAccount(), side, person.name()));
        linkAccountToPerson.execute(
                new LinkAccountToPersonCommand(command.newAccount(), person.id()));
        return command.newAccount();
    }

    /**
     * El comando del libro para lo que el bot propuso. Cada tipo pone la cuenta
     * de plata y la contraparte en su hueco: el orden de los campos no es el
     * mismo en todos los comandos, y por eso esto va campo por campo.
     */
    private static MovementCommand movementOf(
            TransactionId id, Proposal p, AccountId personAccount) {

        return switch (p.kind()) {
            case EXPENSE -> new ExpenseCommand(
                    id, p.date(), p.description(), p.account(), p.category(), p.amount());
            case INCOME -> new IncomeCommand(
                    id, p.date(), p.description(), p.account(), p.category(), p.amount());
            case LEND -> new LendCommand(
                    id, p.date(), p.description(), p.account(), personAccount, p.amount());
            case COLLECT_LOAN -> new CollectLoanCommand(
                    id, p.date(), p.description(), personAccount, p.account(), p.amount());
            case BORROW -> new BorrowCommand(
                    id, p.date(), p.description(), personAccount, p.account(), p.amount());
            case REPAY_DEBT -> new RepayDebtCommand(
                    id, p.date(), p.description(), p.account(), personAccount, p.amount());
            case PAY_CARD -> new PayCardCommand(
                    id, p.date(), p.description(), p.account(), p.destination(), p.amount());
            case TRANSFER -> new TransferCommand(
                    id, p.date(), p.description(), p.account(), p.destination(), p.amount());
        };
    }
}
