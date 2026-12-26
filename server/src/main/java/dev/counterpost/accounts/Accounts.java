package dev.counterpost.accounts;

import dev.counterpost.domain.Account;
import dev.counterpost.domain.AccountId;
import dev.counterpost.domain.Balance;
import dev.counterpost.domain.Money;
import dev.counterpost.domain.Rejection;
import dev.counterpost.web.ApiException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Opens, finds and locks accounts. */
@Repository
public class Accounts {

    private final JdbcClient jdbc;

    Accounts(JdbcClient jdbc) {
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
        return get(id);
    }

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

    /** A lock that keeps writers out while others may still read, with the database time at which it was held. */
    public record SharedLock(String currency, Instant lockedAt) {}

    /** Waits for writers that are at work on the account and keeps new ones out until the end of the transaction. */
    @Transactional(propagation = Propagation.MANDATORY)
    public SharedLock lockShared(AccountId id) {
        String currency = jdbc.sql("select currency from account where id = :id for share")
                .param("id", id.value())
                .query(String.class)
                .optional()
                .orElseThrow(() -> ApiException.notFound("account", id));
        // A separate statement, so that the time is read after the lock was granted. An entry can carry the time of a
        // later entry of another account, so the account's own last entry counts as well.
        Instant now = jdbc.sql("select greatest(clock_timestamp(), last_posted_at) as now from account where id = :id")
                .param("id", id.value())
                .query((rs, row) -> rs.getObject("now", OffsetDateTime.class).toInstant())
                .single();
        return new SharedLock(currency, now);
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
