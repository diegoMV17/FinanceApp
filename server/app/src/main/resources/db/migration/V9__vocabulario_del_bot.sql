-- Lo que el dueño le enseña al bot (8b): qué palabra es qué categoría y cómo
-- llama a sus cuentas.
--
-- Son datos del dueño —sus comercios, sus apodos para los bancos— y por eso
-- viven aquí y nunca en el repositorio, que es público.
--
-- No es un hecho del libro: enseñar otra vez la misma palabra la mueve con un
-- UPDATE, porque es el dueño cambiando de idea sobre su propio diccionario y no
-- un movimiento cuya historia haya que conservar. Tampoco hay triggers contra
-- el borrado: finance_app no tiene DELETE sobre ninguna tabla (S16), y el dueño
-- del esquema puede querer limpiar su diccionario. Sin updated_at: nada lo
-- mantendría al día, y una columna que miente es peor que ninguna.
--
-- Las reglas viven en TaughtWord y TaughtAlias; esto es la red de atrás. El
-- largo es el de un nombre de cuenta (Account.MAX_NAME_LENGTH): si cambia uno,
-- cambia el otro.
--
-- Nota para el despliegue: finance_app recibe SELECT, INSERT y UPDATE sobre las
-- dos tablas por los privilegios por omisión de 10-roles.sh, sin tocar nada.


-- ---------------------------------------------------------------------------
-- Una palabra de gasto o de ingreso → su categoría. La misma palabra puede ser
-- una cosa en un gasto y otra en un ingreso («uber»: transporte o trabajo), y
-- por eso la unicidad es por palabra y tipo.
--
-- Plegada y sola: minúsculas sin tildes, letras y dígitos, que es como el
-- parser parte la frase. Guardada de otra forma no calzaría nunca. Los rangos
-- [a-z] se comparan en la colación "C": en otra, una «é» puede caer entre la a
-- y la z.
--
-- Sin red para "la categoría es una cuenta de gasto o de ingreso": cruza
-- tablas, igual que en los presupuestos (V7), y la clave ajena ya garantiza que
-- existe.
-- ---------------------------------------------------------------------------
CREATE TABLE bot_words (
    id          UUID PRIMARY KEY,
    word        TEXT        NOT NULL,
    kind        TEXT        NOT NULL,
    category_id UUID        NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT bot_words_category_exists
        FOREIGN KEY (category_id) REFERENCES accounts (id),
    CONSTRAINT bot_words_word_is_folded CHECK ((word COLLATE "C") ~ '^[a-z0-9]{1,60}$'),
    CONSTRAINT bot_words_kind_has_categories CHECK (kind IN ('EXPENSE', 'INCOME'))
);

CREATE UNIQUE INDEX bot_words_one_per_word_and_kind ON bot_words (word, kind);


-- ---------------------------------------------------------------------------
-- Un alias → su cuenta. Le gana al nombre automático de una cuenta: si el
-- dueño enseñó que "nu" es la tarjeta, "nu" es la tarjeta aunque otra cuenta
-- se llame "NU".
--
-- Una o varias palabras plegadas con un solo espacio entre ellas, sin espacios
-- en las puntas: "tarjeta de nu".
-- ---------------------------------------------------------------------------
CREATE TABLE bot_aliases (
    id         UUID PRIMARY KEY,
    alias      TEXT        NOT NULL,
    account_id UUID        NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT bot_aliases_account_exists
        FOREIGN KEY (account_id) REFERENCES accounts (id),
    CONSTRAINT bot_aliases_alias_is_folded CHECK (
        (alias COLLATE "C") ~ '^[a-z0-9]+( [a-z0-9]+)*$' AND length(alias) <= 60
    )
);

CREATE UNIQUE INDEX bot_aliases_one_per_alias ON bot_aliases (alias);
