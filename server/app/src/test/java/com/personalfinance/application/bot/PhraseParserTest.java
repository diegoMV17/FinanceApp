package com.personalfinance.application.bot;

import static com.personalfinance.application.bot.BotFixture.DAVIVIENDA;
import static com.personalfinance.application.bot.BotFixture.EFECTIVO;
import static com.personalfinance.application.bot.BotFixture.LULO;
import static com.personalfinance.application.bot.BotFixture.PEDRO;
import static com.personalfinance.application.bot.BotFixture.PEDRO_LUIS;
import static com.personalfinance.application.bot.BotFixture.TARJETA_LULO;
import static com.personalfinance.application.bot.BotFixture.TODAY;
import static org.assertj.core.api.Assertions.assertThat;

import com.personalfinance.domain.ledger.AccountId;
import com.personalfinance.domain.ledger.PersonId;
import com.personalfinance.domain.shared.Money;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Q10–Q15. Las reglas del parser, una por una, además de los corpus.
 */
@DisplayName("El parser")
class PhraseParserTest {

    private static Proposal understood(String phrase) {
        Reading reading = BotFixture.read(phrase);
        assertThat(reading).isInstanceOf(Reading.Understood.class);
        return ((Reading.Understood) reading).proposal();
    }

    @Nested
    @DisplayName("lo que no entiende")
    class NotUnderstood {

        @ParameterizedTest(name = "Q10 · «{0}»")
        @ValueSource(strings = {
            "",
            "   ",
            "almuerzo 20000",
            "le di 20000 a pedro",
            "gaste 20000 en almuerzo y me pagaron 5000",
            "hola",
        })
        void doesNotUnderstand(String phrase) {
            assertThat(BotFixture.read(phrase)).isInstanceOf(Reading.NotUnderstood.class);
        }

        @Test
        @DisplayName("Q10 · lo que no entendió no guarda la frase")
        void notUnderstoodCarriesNothing() {
            // El bot no guarda el texto de lo que no entendió: a lo sumo lo cuenta.
            assertThat(BotFixture.read("almuerzo 20000").toString()).doesNotContain("almuerzo");
        }
    }

    @Nested
    @DisplayName("la propuesta")
    class TheProposal {

        @Test
        @DisplayName("Q10 · la descripción es la frase limpia, con sus tildes")
        void theDescriptionIsTheCleanedPhrase() {
            Proposal lunch = understood("Gasté 18000 en el almuerzo‮");

            assertThat(lunch.description()).isEqualTo("Gasté 18000 en el almuerzo");
            assertThat(lunch.amount()).isEqualTo(Money.ofUnits(18_000));
            assertThat(lunch.date()).isEqualTo(TODAY);
            assertThat(lunch.account()).isEqualTo(DAVIVIENDA);
            assertThat(lunch.isComplete()).isTrue();
        }

        @Test
        @DisplayName("Q10 · el 15 de «el 15» no es un monto")
        void theFifteenthIsNotAnAmount() {
            Proposal lunch = understood("gaste 20000 en almuerzo el 15");

            assertThat(lunch.amount()).isEqualTo(Money.ofUnits(20_000));
            assertThat(lunch.gaps()).containsExactly(Gap.DATE);
        }
    }

    @Nested
    @DisplayName("las personas")
    class People {

        @Test
        @DisplayName("Q11 · una persona nueva conserva la tilde de la frase original")
        void aNewcomerKeepsTheAccent() {
            assertThat(understood("le presté 70000 a lucía").person())
                    .isEqualTo(new PersonRef.Newcomer("Lucía"));
            assertThat(understood("le preste 70000 a lucia").person())
                    .isEqualTo(new PersonRef.Newcomer("Lucia"));
            assertThat(understood("le preste 70000 a Lucía Fernández").person())
                    .isEqualTo(new PersonRef.Newcomer("Lucía Fernández"));
        }

        @Test
        @DisplayName("Q11 · por nombre exacto sin espacios ni tildes: «pedroluis» es Pedro Luis")
        void byExactNameWithoutSpaces() {
            assertThat(understood("le preste 15000 a pedroluis").person())
                    .isEqualTo(new PersonRef.Known(PEDRO_LUIS));
            assertThat(understood("le preste 15000 a pedro luis").person())
                    .isEqualTo(new PersonRef.Known(PEDRO_LUIS));
        }

        @Test
        @DisplayName("Q11 · nunca por prefijo: «pedrol» no es Pedro")
        void neverByPrefix() {
            assertThat(understood("le preste 15000 a pedrol").person())
                    .isEqualTo(new PersonRef.Newcomer("Pedrol"));
        }

        @Test
        @DisplayName("Q11 · «pedro gomez» con Pedro en el directorio se pregunta")
        void aKnownFirstNameWithAnUnknownSurnameIsAsked() {
            Proposal loan = understood("le preste 10000 a pedro gomez");

            assertThat(loan.person()).isNull();
            assertThat(loan.gaps()).containsExactly(Gap.PERSON);
        }

        @Test
        @DisplayName("Q11 · el nombre antes del verbo: «pedro me prestó»")
        void theNameBeforeTheVerb() {
            Proposal borrowed = understood("pedro me prestó 30000");

            assertThat(borrowed.kind()).isEqualTo(MovementKind.BORROW);
            assertThat(borrowed.person()).isEqualTo(new PersonRef.Known(PEDRO));
            assertThat(borrowed.isComplete()).isTrue();
        }

        @Test
        @DisplayName("Q11 · dos personas se preguntan")
        void twoPeopleAreAsked() {
            Proposal loan = understood("le preste 20000 a pedro y 10000 a toño");

            assertThat(loan.gaps()).contains(Gap.AMOUNT, Gap.PERSON);
        }

        @Test
        @DisplayName("Q11 · dos personas con el mismo nombre plegado se preguntan")
        void twoPeopleWithTheSameFoldedNameAreAsked() {
            // «Lucía» y «Lucia» son dos personas para el directorio (que compara
            // sin plegar las tildes) y una sola palabra para el parser.
            Vocabulary twins = Vocabulary.builder()
                    .defaultAccount(DAVIVIENDA)
                    .account(DAVIVIENDA, "Davivienda", false)
                    .person(PersonId.generate(), "Lucía")
                    .person(PersonId.generate(), "Lucia")
                    .build();

            Reading reading = PhraseParser.read(Phrase.of("le preste 20000 a lucia"), twins, TODAY);

            assertThat(((Reading.Understood) reading).proposal().gaps())
                    .containsExactly(Gap.PERSON);
        }
    }

    @Nested
    @DisplayName("las cuentas")
    class Accounts {

        @Test
        @DisplayName("Q12 · el alias más largo primero: «cuenta lulo» no es la tarjeta")
        void theLongestAliasFirst() {
            assertThat(understood("gaste 20000 en almuerzo con la cuenta lulo").account())
                    .isEqualTo(LULO);
            assertThat(understood("gaste 20000 en almuerzo con la lulo").account())
                    .isEqualTo(TARJETA_LULO);
        }

        @Test
        @DisplayName("Q12 · lo que el dueño enseñó le gana al nombre de una cuenta")
        void aTaughtAliasBeatsAnAccountName() {
            // La cuenta se llama «Lulo» y su nombre sería el alias «lulo», pero
            // el dueño enseñó que «lulo» sola es la tarjeta. Sin esta regla las
            // dos chocarían y el bot preguntaría siempre.
            assertThat(understood("gaste 20000 en almuerzo desde lulo").account())
                    .isEqualTo(TARJETA_LULO);

            Vocabulary untaught = Vocabulary.builder()
                    .account(LULO, "Lulo", false)
                    .account(TARJETA_LULO, "Tarjeta Lulo", true)
                    .build();
            Reading reading = PhraseParser.read(
                    Phrase.of("gaste 20000 en almuerzo con lulo"), untaught, TODAY);
            assertThat(((Reading.Understood) reading).proposal().account()).isEqualTo(LULO);
        }

        @Test
        @DisplayName("Q12 · «con tarjeta» sin decir cuál pregunta la cuenta")
        void withAnUnnamedCardAsks() {
            assertThat(understood("gaste 20000 en almuerzo con tarjeta").gaps())
                    .containsExactly(Gap.ACCOUNT);
        }

        @Test
        @DisplayName("Q12 · «de X» desconocido en una transferencia pregunta el origen")
        void anUnknownSourceInATransferIsAsked() {
            Proposal transfer = understood("transferi 50000 de nequi a la cuenta lulo");

            assertThat(transfer.account()).isNull();
            assertThat(transfer.gaps()).contains(Gap.ACCOUNT);
        }

        @Test
        @DisplayName("Q12 · «con X» desconocido pregunta la cuenta en vez de usar la de omisión")
        void anUnknownWithAsksTheAccount() {
            Proposal lunch = understood("gaste 20000 en almuerzo con nequi");

            assertThat(lunch.account()).isNull();
            assertThat(lunch.gaps()).containsExactly(Gap.ACCOUNT);
        }

        @Test
        @DisplayName("Q12 · «con pedro» es una persona, no una cuenta")
        void withAPersonIsNotAnAccount() {
            assertThat(understood("gaste 20000 en almuerzo con pedro").account())
                    .isEqualTo(DAVIVIENDA);
        }

        @Test
        @DisplayName("Q12 · con una tarjeta se gasta, pero no se presta")
        void aCardSpendsButDoesNotLend() {
            assertThat(understood("gaste 20000 en almuerzo con la lulo").isComplete()).isTrue();

            Proposal loan = understood("le preste 20000 a pedro con la lulo");
            assertThat(loan.account()).isNull();
            assertThat(loan.gaps()).containsExactly(Gap.ACCOUNT);
        }

        @Test
        @DisplayName("Q12 · sin cuenta por omisión, se pregunta")
        void withoutADefaultItAsks() {
            Vocabulary bare = Vocabulary.builder().person(PEDRO, "Pedro").build();

            Reading reading = PhraseParser.read(Phrase.of("le preste 20000 a pedro"), bare, TODAY);

            assertThat(((Reading.Understood) reading).proposal().gaps())
                    .containsExactly(Gap.ACCOUNT);
        }
    }

    @Nested
    @DisplayName("transferir y el cajero")
    class Transfers {

        @Test
        @DisplayName("Q13 · «de» es el origen y «a» el destino")
        void fromAndTo() {
            Proposal transfer = understood("transferí 100000 de davivienda a la cuenta lulo");

            assertThat(transfer.kind()).isEqualTo(MovementKind.TRANSFER);
            assertThat(transfer.account()).isEqualTo(DAVIVIENDA);
            assertThat(transfer.destination()).isEqualTo(LULO);
            assertThat(transfer.isComplete()).isTrue();
        }

        @Test
        @DisplayName("Q13 · sin origen sale de la cuenta por omisión")
        void withoutSourceFromTheDefault() {
            Proposal transfer = understood("transferi 50000 a la cuenta lulo");

            assertThat(transfer.account()).isEqualTo(DAVIVIENDA);
            assertThat(transfer.destination()).isEqualTo(LULO);
        }

        @Test
        @DisplayName("Q13 · sin destino se pregunta")
        void withoutDestinationItAsks() {
            Proposal transfer = understood("transferi 50000 de la cuenta lulo");

            assertThat(transfer.account()).isEqualTo(LULO);
            assertThat(transfer.gaps()).containsExactly(Gap.DESTINATION);
        }

        @Test
        @DisplayName("Q13 · transferir a una tarjeta es pagarla")
        void transferringToACardIsPayingIt() {
            Proposal payment = understood("transferí 100000 de davivienda a lulo");

            assertThat(payment.kind()).isEqualTo(MovementKind.PAY_CARD);
            assertThat(payment.account()).isEqualTo(DAVIVIENDA);
            assertThat(payment.destination()).isEqualTo(TARJETA_LULO);
        }

        @Test
        @DisplayName("Q13 · el cajero lleva la plata al efectivo")
        void theAtmGoesToCash() {
            Proposal cash = understood("saqué 50000 del cajero");

            assertThat(cash.kind()).isEqualTo(MovementKind.TRANSFER);
            assertThat(cash.account()).isEqualTo(DAVIVIENDA);
            assertThat(cash.destination()).isEqualTo(EFECTIVO);
            assertThat(cash.isComplete()).isTrue();

            assertThat(understood("saque 50000 de la cuenta lulo").account()).isEqualTo(LULO);
        }

        @Test
        @DisplayName("Q13 · la misma cuenta en las dos puntas se pregunta")
        void theSameAccountOnBothEndsIsAsked() {
            Proposal odd = understood("transferi 50000 de davivienda a davivienda");

            assertThat(odd.destination()).isNull();
            assertThat(odd.gaps()).contains(Gap.DESTINATION);
        }
    }

    @Nested
    @DisplayName("lo que sobra")
    class Leftovers {

        @Test
        @DisplayName("Q14 · una palabra de gasto en un préstamo pregunta el tipo")
        void anExpenseWordInALoanAsksTheKind() {
            assertThat(understood("le preste 20000 a pedro para el almuerzo").gaps())
                    .contains(Gap.KIND);
            assertThat(understood("pagué 20000 a pedro por el almuerzo").gaps())
                    .contains(Gap.KIND);
        }

        @Test
        @DisplayName("Q14 · una persona conocida en un ingreso pregunta el tipo")
        void aKnownPersonInAnIncomeAsksTheKind() {
            assertThat(understood("me pagaron 20000 de lo que me debia pedro").gaps())
                    .contains(Gap.KIND);
        }

        @Test
        @DisplayName("Q14 · un préstamo limpio no pregunta nada")
        void aCleanLoanAsksNothing() {
            assertThat(understood("le preste 30000 a pedro para el arriendo").isComplete())
                    .isTrue();
        }
    }

    @Nested
    @DisplayName("lo que se puede recordar")
    class Learnable {

        private Reading.Understood reading(String phrase) {
            return (Reading.Understood) BotFixture.read(phrase);
        }

        @Test
        @DisplayName("Q18 · una sola palabra desconocida donde iba la categoría")
        void aSingleUnknownWordWhereTheCategoryWent() {
            assertThat(reading("gaste 5000 en pan").categoryWord()).isEqualTo("pan");
            assertThat(reading("me pagaron 20000 de propinas").categoryWord()).isEqualTo("propinas");
        }

        @Test
        @DisplayName("Q18 · con dos palabras desconocidas no se sabe cuál recordar")
        void twoUnknownWordsAreNotLearnable() {
            assertThat(reading("gaste 5000 en pan tajado").categoryWord()).isNull();
        }

        @Test
        @DisplayName("Q18 · con la categoría leída no hay nada que recordar")
        void nothingToLearnWhenTheCategoryWasRead() {
            assertThat(reading("gaste 18000 en el almuerzo").categoryWord()).isNull();
        }

        @Test
        @DisplayName("Q18 · el «con X» desconocido es el alias que se puede recordar")
        void theUnknownWithIsTheLearnableAlias() {
            assertThat(reading("gaste 20000 en almuerzo con nequi").accountWord()).isEqualTo("nequi");
            assertThat(reading("transferi 50000 de nequi a la cuenta lulo").accountWord())
                    .isEqualTo("nequi");
            assertThat(reading("gaste 20000 en almuerzo con tarjeta").accountWord()).isNull();
            assertThat(reading("gaste 20000 en almuerzo").accountWord()).isNull();
        }
    }

    @Nested
    @DisplayName("las categorías")
    class Categories {

        @Test
        @DisplayName("Q15 · la misma palabra es una categoría en un gasto y otra en un ingreso")
        void theSameWordByKind() {
            AccountId expense = understood("gaste 16000 en indrive").category();
            AccountId income = understood("me pagaron 450000 de indrive").category();

            assertThat(BotFixture.NAMES.get(expense)).isEqualTo("Transporte");
            assertThat(BotFixture.NAMES.get(income)).isEqualTo("InDrive");
        }

        @Test
        @DisplayName("Q15 · exacta antes que con un error de tipeo")
        void exactBeforeTypos() {
            assertThat(BotFixture.NAMES.get(understood("gaste 15000 en cabifi").category()))
                    .isEqualTo("Transporte");
            assertThat(BotFixture.NAMES.get(understood("gaste 20000 en almuersos").category()))
                    .isEqualTo("Alimentación");
        }

        @Test
        @DisplayName("Q15 · un error de tipeo en una palabra corta no cuenta")
        void typosInShortWordsDoNotCount() {
            // «gaz» está a uno de «gas», pero con tres letras casi todo está a
            // uno de algo: «luz», «bus», «ara».
            assertThat(understood("gaste 3000 en gaz").gaps()).containsExactly(Gap.CATEGORY);
        }

        @Test
        @DisplayName("Q15 · dos categorías se preguntan")
        void twoCategoriesAreAsked() {
            assertThat(understood("gaste 20000 en almuerzo en el d1").gaps())
                    .containsExactly(Gap.CATEGORY);
        }

        @Test
        @DisplayName("Q15 · el nombre de la categoría también es una palabra")
        void theCategoryNameIsAWord() {
            assertThat(BotFixture.NAMES.get(understood("gaste 20000 en alimentación").category()))
                    .isEqualTo("Alimentación");
        }
    }
}
