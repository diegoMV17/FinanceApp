package com.personalfinance.infrastructure.telegram;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatNoException;

import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

/**
 * W1–W3. La configuración del bot, antes de que llegue un solo mensaje.
 *
 * <p>Sin token, el bot no existe: así el servidor que ya guarda datos reales se
 * actualiza sin tener que crear un bot primero. Con token, la whitelist y las
 * dos cuentas son obligatorias, porque un bot encendido sin whitelist le
 * obedece a cualquiera que adivine su nombre en Telegram.
 */
@DisplayName("La configuración del bot")
class BotPropertiesTest {

    /** La forma de un token de BotFather: el id del bot, dos puntos y 35 caracteres. */
    static final String TOKEN = "1234567890:AAH5kQ9vN7pLxT4wZ9bY6cH1jF5dS3gA0eU";

    private static final Set<Long> OWNER = Set.of(5550001L);

    @Nested
    @DisplayName("sin token")
    class WithoutToken {

        @Test
        @DisplayName("W1 · está apagado, y no pide nada más")
        void isOffAndAsksForNothingElse() {
            BotProperties off = new BotProperties(null, null, null, null);

            assertThat(off.enabled()).isFalse();
            assertThat(new BotProperties("", Set.of(), "", "").enabled()).isFalse();
            assertThat(new BotProperties("   ", null, null, null).enabled()).isFalse();
        }

        @Test
        @DisplayName("W1 · y así queda si el entorno no dice nada")
        void staysOffWhenTheEnvironmentIsSilent() {
            // Lo que pasa en el servidor que ya está en uso al actualizarlo:
            // application.yml deja las cuatro claves vacías y el bot no arranca.
            MapConfigurationPropertySource written = new MapConfigurationPropertySource();
            written.put("finance.bot.token", "");
            written.put("finance.bot.allowed-chats", "");
            written.put("finance.bot.default-account", "");
            written.put("finance.bot.cash-account", "");

            BotProperties bound = new Binder(written)
                    .bindOrCreate("finance.bot", BotProperties.class);

            assertThat(bound.enabled()).isFalse();
        }
    }

    @Nested
    @DisplayName("con token")
    class WithToken {

        @Test
        @DisplayName("W2 · se enciende con la whitelist y las dos cuentas")
        void turnsOnWithEverything() {
            BotProperties on = new BotProperties(TOKEN, OWNER, "Banco", "Efectivo");

            assertThat(on.enabled()).isTrue();
            assertThat(on.token()).isEqualTo(TOKEN);
            assertThat(on.allowedChats()).containsExactly(5550001L);
            assertThat(on.defaultAccount()).isEqualTo("Banco");
            assertThat(on.cashAccount()).isEqualTo("Efectivo");
        }

        @Test
        @DisplayName("W2 · no arranca sin whitelist: no es opcional")
        void refusesWithoutAWhitelist() {
            assertThatExceptionOfType(IllegalArgumentException.class)
                    .isThrownBy(() -> new BotProperties(TOKEN, null, "Banco", "Efectivo"))
                    .withMessageContaining("TELEGRAM_ALLOWED_CHAT_IDS");
            assertThatExceptionOfType(IllegalArgumentException.class)
                    .isThrownBy(() -> new BotProperties(TOKEN, Set.of(), "Banco", "Efectivo"));
        }

        @Test
        @DisplayName("W2 · solo chats privados: un id negativo es un grupo")
        void onlyPrivateChats() {
            // En Telegram los grupos y los canales tienen ids negativos. En un
            // grupo escribe cualquiera de sus miembros, y la whitelist dejaría
            // de decir quién manda.
            assertThatExceptionOfType(IllegalArgumentException.class)
                    .isThrownBy(() -> new BotProperties(
                            TOKEN, Set.of(5550001L, -1001234567890L), "Banco", "Efectivo"));
            assertThatExceptionOfType(IllegalArgumentException.class)
                    .isThrownBy(() -> new BotProperties(TOKEN, Set.of(0L), "Banco", "Efectivo"));
        }

        @Test
        @DisplayName("W2 · no arranca sin la cuenta por omisión ni la de efectivo")
        void refusesWithoutTheAccounts() {
            assertThatExceptionOfType(IllegalArgumentException.class)
                    .isThrownBy(() -> new BotProperties(TOKEN, OWNER, null, "Efectivo"))
                    .withMessageContaining("BOT_DEFAULT_ACCOUNT");
            assertThatExceptionOfType(IllegalArgumentException.class)
                    .isThrownBy(() -> new BotProperties(TOKEN, OWNER, "Banco", " "))
                    .withMessageContaining("BOT_CASH_ACCOUNT");
        }

        @Test
        @DisplayName("W2 · las dos cuentas no pueden ser la misma")
        void theTwoAccountsDiffer() {
            // El botón «Efectivo» cambia de cuenta: si las dos fueran la misma,
            // el botón no haría nada y nadie entendería por qué.
            assertThatExceptionOfType(IllegalArgumentException.class)
                    .isThrownBy(() -> new BotProperties(TOKEN, OWNER, "Banco", "Banco"));
        }

        @Test
        @DisplayName("W2 · rechaza un token que no tiene la forma de BotFather")
        void rejectsAMalformedToken() {
            assertThatExceptionOfType(IllegalArgumentException.class)
                    .isThrownBy(() -> new BotProperties("corto", OWNER, "Banco", "Efectivo"));
            assertThatExceptionOfType(IllegalArgumentException.class)
                    .isThrownBy(() -> new BotProperties(
                            "sin-dos-puntos-AAH5kQ9vN7pLxT4wZ9bY6cH1jF5dS3gA0eU",
                            OWNER, "Banco", "Efectivo"));
            // El token va en la ruta de la URL: una barra o un signo de
            // interrogación cambiarían a dónde se manda la petición.
            assertThatExceptionOfType(IllegalArgumentException.class)
                    .isThrownBy(() -> new BotProperties(
                            "1234567890:AAH5kQ9vN7pL/T4wZ9bY6cH1jF5dS3gA0eU",
                            OWNER, "Banco", "Efectivo"));
            assertThatExceptionOfType(IllegalArgumentException.class)
                    .isThrownBy(() -> new BotProperties(
                            "1234567890:AAH5kQ9vN7pL?T4wZ9bY6cH1jF5dS3gA0eU",
                            OWNER, "Banco", "Efectivo"));
        }

        @Test
        @DisplayName("W2 · rechaza el salto de línea en vez de recortarlo")
        void rejectsATrailingNewline() {
            assertThatExceptionOfType(IllegalArgumentException.class)
                    .isThrownBy(() -> new BotProperties(TOKEN + "\n", OWNER, "Banco", "Efectivo"));
        }

        @Test
        @DisplayName("W2 · rechaza un marcador que nadie resolvió")
        void rejectsAnUnresolvedPlaceholder() {
            assertThatExceptionOfType(IllegalArgumentException.class)
                    .isThrownBy(() -> new BotProperties(
                            "${TELEGRAM_BOT_TOKEN}", OWNER, "Banco", "Efectivo"));
        }

        @Test
        @DisplayName("W2 · la whitelist se liga desde una lista separada por comas")
        void bindsTheWhitelistFromACommaSeparatedList() {
            MapConfigurationPropertySource written = new MapConfigurationPropertySource();
            written.put("finance.bot.token", TOKEN);
            written.put("finance.bot.allowed-chats", "5550001,5550002");
            written.put("finance.bot.default-account", "Banco");
            written.put("finance.bot.cash-account", "Efectivo");

            BotProperties bound = new Binder(written)
                    .bindOrCreate("finance.bot", BotProperties.class);

            assertThat(bound.allowedChats()).containsExactlyInAnyOrder(5550001L, 5550002L);
            assertThat(bound.allows(5550002L)).isTrue();
            assertThat(bound.allows(5550003L)).isFalse();
        }

        @Test
        @DisplayName("W2 · y con token pero sin whitelist en el entorno, no arranca")
        void aTokenWithoutWhitelistInTheEnvironmentFails() {
            MapConfigurationPropertySource written = new MapConfigurationPropertySource();
            written.put("finance.bot.token", TOKEN);
            written.put("finance.bot.allowed-chats", "");
            written.put("finance.bot.default-account", "Banco");
            written.put("finance.bot.cash-account", "Efectivo");

            assertThatExceptionOfType(Exception.class)
                    .isThrownBy(() -> new Binder(written)
                            .bindOrCreate("finance.bot", BotProperties.class));
        }
    }

    @Nested
    @DisplayName("apagado")
    class WhenOff {

        @Test
        @DisplayName("W1 · nadie está en la whitelist")
        void nobodyIsAllowed() {
            assertThat(new BotProperties(null, null, null, null).allows(5550001L)).isFalse();
        }
    }

    @Nested
    @DisplayName("el secreto")
    class TheSecret {

        @Test
        @DisplayName("W3 · no se imprime nunca")
        void neverPrintsItself() {
            String printed = new BotProperties(TOKEN, OWNER, "Banco", "Efectivo").toString();

            assertThat(printed).doesNotContain(TOKEN);
            assertThat(printed).doesNotContain(TOKEN.substring(TOKEN.indexOf(':')));
        }

        @Test
        @DisplayName("W3 · tampoco lo imprime el mensaje que lo rechaza")
        void neverPrintsTheRejectedToken() {
            String almost = "1234567890:AAH5kQ9vN7pL?T4wZ9bY6cH1jF5dS3gA0eU";

            assertThatExceptionOfType(IllegalArgumentException.class)
                    .isThrownBy(() -> new BotProperties(almost, OWNER, "Banco", "Efectivo"))
                    .withMessageNotContaining("AAH5kQ9");
        }

        @Test
        @DisplayName("W3 · y apagado tampoco presume de nada")
        void offPrintsNothingUseful() {
            assertThatNoException().isThrownBy(
                    () -> new BotProperties(null, null, null, null).toString());
        }
    }
}
