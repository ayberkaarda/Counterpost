package dev.counterpost.accounts;

import dev.counterpost.domain.Account;
import dev.counterpost.domain.AccountId;
import dev.counterpost.domain.Balance;
import dev.counterpost.domain.Money;
import dev.counterpost.domain.Rejection;
import dev.counterpost.events.EventType;
import dev.counterpost.events.Outbox;
import dev.counterpost.web.ApiException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Opens, finds and locks accounts. */
@Repository
public class Accounts {

    private final Outbox outbox;
    private final JdbcClient jdbc;

    Accounts(JdbcClient jdbc, Outbox outbox) {
        this.outbox = outbox;
        this.jdbc = jdbc;
    }

    /** The account that stands for the outside world in one currency. */
    public static AccountId settlement(Currency currency) {
        return new AccountId(AccountId.SYSTEM_PREFIX + "SETTLE-" + currency.getCurrencyCode());
    }

    /** Opens a customer account, and the settlement account of its currency if this is the first one. */
    @Transactional
    public AccountView open(AccountId id, Currency currency, String name) {
        insert(settlement(currency), Account.Type.SYSTEM, currency, "Settlement " + currency.getCurrencyCode());
        if (!insert(id, Account.Type.CUSTOMER, currency, name)) {
            throw new ApiException(HttpStatus.CONFLICT, "account_exists", "Account " + id + " already exists.");
        }
        AccountView account = get(id);
        outbox.add(EventType.ACCOUNT_OPENED, account.id(), account.openedAt(), new AccountOpened(account));
        return account;
    }

    private record AccountOpened(AccountView account) {}

    private boolean insert(AccountId id, Account.Type type, Currency currency, String name) {
        return jdbc.sql("""
                        insert into account (id, type, currency, name) values (:id, :type, :currency, :name)
                        on conflict (id) do nothing
                        """)
                        .param("id", id.value())
                        .param("type", type.name())
                        .param("currency", currency.getCurrencyCode())
                        .param("name", name)
                        .update()
                == 1;
    }

    @Transactional(readOnly = true)
    public AccountView get(AccountId id) {
        return jdbc.sql("""
                        select id, type, currency, name, posted, held, posted - held as available, opened_at
                          from account where id = :id
                        """)
                .param("id", id.value())
                .query((rs, row) -> view(rs))
                .optional()
                .orElseThrow(() -> ApiException.notFound("account", id));
    }

    /** The accounts that mirror the outside world, in ID order. */
    @Transactional(readOnly = true)
    public List<AccountId> system() {
        return jdbc.sql("select id from account where type = 'SYSTEM' order by id")
                .query((rs, row) -> new AccountId(rs.getString("id")))
                .list();
    }

    /** The clock of the database, which is the one that counts. */
    @Transactional(readOnly = true)
    public Instant now() {
        return jdbc.sql("select clock_timestamp() as now")
                .query((rs, row) -> rs.getObject("now", OffsetDateTime.class).toInstant())
                .single();
    }

    /** Accounts in ID order, starting after {@code after}. */
    @Transactional(readOnly = true)
    public List<AccountView> list(String after, int limit) {
        return jdbc.sql("""
                        select id, type, currency, name, posted, held, posted - held as available, opened_at
                          from account where id > :after order by id limit :limit
                        """)
                .param("after", after)
                .param("limit", limit)
                .query((rs, row) -> view(rs))
                .list();
    }

    private static AccountView view(ResultSet rs) throws SQLException {
        return new AccountView(
                rs.getString("id"),
                Account.Type.valueOf(rs.getString("type")),
                rs.getString("currency"),
                rs.getString("name"),
                rs.getLong("posted"),
                rs.getLong("held"),
                rs.getLong("available"),
                rs.getTimestamp("opened_at").toInstant());
    }

    /**
     * Locks the accounts until the end of the transaction and returns their current state. Every writer locks in
     * ascending ID order, which rules out deadlocks between them.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Map<AccountId, Account> lock(AccountId... ids) {
        String[] sorted =
                Arrays.stream(ids).distinct().sorted().map(AccountId::value).toArray(String[]::new);
        Map<AccountId, Account> locked = jdbc
                .sql("""
                        select id, type, currency, posted, held
                          from account where id = any (:ids) order by id for update
                        """)
                .param("ids", sorted)
                .query((rs, row) -> {
                    Currency currency = Currency.getInstance(rs.getString("currency"));
                    return new Account(
                            new AccountId(rs.getString("id")),
                            Account.Type.valueOf(rs.getString("type")),
                            currency,
                            new Balance(
                                    new Money(rs.getLong("posted"), currency),
                                    new Money(rs.getLong("held"), currency)));
                })
                .list()
                .stream()
                .collect(Collectors.toMap(Account::id, Function.identity()));
        for (AccountId id : ids) {
            if (!locked.containsKey(id)) {
                throw ApiException.notFound("account", id);
            }
        }
        return locked;
    }

    /**
     * The time at which the next change of these accounts takes effect. The caller must hold their locks. It is later
     * than anything the accounts have already recorded or reported, even if the clock goes back.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Instant nextTime(AccountId... ids) {
        return jdbc.sql("""
                        select greatest(clock_timestamp(), max(closed_until) + interval '1 microsecond') as next
                          from account where id = any (:ids)
                        """)
                .param("ids", Arrays.stream(ids).map(AccountId::value).toArray(String[]::new))
                .query((rs, row) -> rs.getObject("next", OffsetDateTime.class).toInstant())
                .single();
    }

    /**
     * Makes the balance at {@code until} final: waits for writers at work on the account and refuses later entries at or
     * before that time.
     *
     * @param until the time, or null for now
     * @return the time, or empty if it is in the future
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Instant> closeUntil(AccountId id, Instant until) {
        return jdbc.sql("select close_account_until(:id, :until) as until")
                .param("id", id.value())
                .param("until", until == null ? null : until.atOffset(ZoneOffset.UTC), Types.TIMESTAMP_WITH_TIMEZONE)
                .query((rs, row) -> Optional.ofNullable(rs.getObject("until", OffsetDateTime.class))
                        .map(OffsetDateTime::toInstant))
                .single();
    }

    /** Like {@link #closeUntil}, but refuses a time in the future. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Instant requireClosedUntil(AccountId id, @Nullable Instant until) {
        return closeUntil(id, until == null ? null : until.truncatedTo(ChronoUnit.MICROS))
                .orElseThrow(
                        () -> new ApiException(HttpStatus.BAD_REQUEST, "as_of_in_future", "asOf is in the future."));
    }

    @Transactional(readOnly = true)
    public void requireCurrency(AccountId id, Currency currency) {
        String actual = get(id).currency();
        if (!actual.equals(currency.getCurrencyCode())) {
            throw new Rejection(
                    Rejection.Code.CURRENCY_MISMATCH,
                    "Account %s is in %s, the request is in %s.".formatted(id, actual, currency));
        }
    }
}
