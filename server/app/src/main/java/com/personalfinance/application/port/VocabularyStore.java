package com.personalfinance.application.port;

import com.personalfinance.application.bot.TaughtAlias;
import com.personalfinance.application.bot.TaughtWord;
import java.util.List;

/**
 * Lo que el dueño le enseñó al bot, guardado.
 *
 * <p>Son datos del dueño — sus comercios y cómo llama a sus cuentas — y por eso
 * viven en la base y nunca en el repositorio, que es público. Enseñar otra vez
 * la misma palabra la mueve: es el dueño cambiando de idea sobre su propio
 * diccionario, no un hecho del libro que haya que conservar.
 */
public interface VocabularyStore {

    List<TaughtWord> words();

    List<TaughtAlias> aliases();

    /** Guarda la palabra, o la mueve a otra categoría si ya estaba para ese tipo. */
    void teach(TaughtWord word);

    /** Guarda el alias, o lo mueve a otra cuenta si ya estaba. */
    void teach(TaughtAlias alias);
}
