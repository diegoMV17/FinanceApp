package com.personalfinance.application.bot;

/**
 * Lo que el bot no sabe y tiene que preguntar antes de proponer un «Sí».
 *
 * <p>La regla del spike del parser: lo que sobra se pregunta, nunca se adivina.
 * Cada constante es una pregunta que el bot sabe hacer.
 */
public enum Gap {

    /** Cuánto: no vino, vinieron dos, o vino en palabras. */
    AMOUNT,

    /** Cuándo: «el lunes», «el 15», o dos fechas en la misma frase. */
    DATE,

    /**
     * Qué fue: el bot tiene una lectura, pero algo en la frase sugiere otra.
     * Es la única pregunta que no deja un campo vacío.
     */
    KIND,

    /** De dónde salió o a dónde llegó la plata: «con nequi» y nadie sabe qué es nequi. */
    ACCOUNT,

    /** En qué se gastó o de qué fue el ingreso. */
    CATEGORY,

    /** Con quién es el préstamo o la deuda. */
    PERSON,

    /** A qué cuenta va una transferencia o qué tarjeta se paga. */
    DESTINATION
}
