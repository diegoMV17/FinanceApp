package com.personalfinance.application.bot;

import java.util.Objects;
import java.util.regex.Pattern;

/** Lo que el parser sacó de una frase: una propuesta, o que no la entendió. */
public sealed interface Reading {

    /**
     * Una propuesta, y lo que el bot podría aprender de ella.
     *
     * @param categoryWord la única palabra desconocida donde iba la categoría
     *                     («pan» en «gasté 5000 en pan»), o {@code null}. Si el
     *                     dueño elige la categoría, el bot le ofrece recordarla.
     * @param accountWord  el «X» de un «con X» que no es ninguna cuenta, o
     *                     {@code null}. Lo mismo, con la cuenta que elija.
     */
    record Understood(Proposal proposal, String categoryWord, String accountWord)
            implements Reading {

        private static final Pattern FOLDED_WORD = Pattern.compile("[a-z0-9]+");

        public Understood {
            Objects.requireNonNull(proposal, "proposal");
            requireFolded(categoryWord);
            requireFolded(accountWord);
        }

        public Understood(Proposal proposal) {
            this(proposal, null, null);
        }

        private static void requireFolded(String word) {
            if (word != null && !FOLDED_WORD.matcher(word).matches()) {
                throw new IllegalArgumentException("una palabra para recordar va plegada y sola");
            }
        }

        /** Sin las palabras, a propósito: son del dueño. */
        @Override
        public String toString() {
            return "Understood[" + proposal + "]";
        }
    }

    /**
     * Sin verbo conocido, o con dos que se contradicen. No lleva la frase: el
     * bot no guarda el texto de lo que no entendió.
     */
    record NotUnderstood() implements Reading {
    }
}
