package dev.counterpost.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.counterpost.Api;
import dev.counterpost.Infrastructure;
import dev.counterpost.IntegrationTest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

/** Goes around the application and shows that the database alone keeps the ledger consistent. */
@IntegrationTest
class LedgerSchemaTest {

    @Autowired
    Api api;

    private String alice;
    private String bob;

    @BeforeEach
    void accounts() {
        alice = api.account("EUR", 100_00);
        bob = api.account("EUR", 0);
    }

    @Test
    void refusesATransactionWhoseEntriesDoNotSumToZero() {
        assertThatThrownBy(() -> inTransaction("app", journal(Ids.next("txn"), -100, 99)))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("does not balance");
    }

    @Test
    void refusesATransactionWithoutEntries() {
        assertThatThrownBy(() -> inTransaction("app", transaction(Ids.next("txn"))))
                .hasMessageContaining("does not balance: 0 entries");
    }

    @Test
    void refusesEntriesAddedAfterTheChecksWereForced() {
        String id = Ids.next("txn");
        assertThatThrownBy(() -> inTransaction(
                        "app",
                        journal(id, -100, 100),
                        "set constraints all immediate",
                        "insert into ledger_entry (transaction_id, account_id, currency, amount) values ('" + id
                                + "', 'SYS-SETTLE-EUR', 'EUR', 5)"))
                .hasMessageContaining("does not balance");
    }

    @Test
    void refusesEntriesForACommittedTransaction() throws SQLException {
        String id = Ids.next("txn");
        inTransaction("app", journal(id, -100, 100));
        assertThatThrownBy(() -> inTransaction("app", entry(id, "SYS-SETTLE-EUR", 5)))
                .hasMessageContaining("closed for new entries");
    }

    @Test
    void refusesAnOverdraft() {
        assertThatThrownBy(() -> inTransaction("app", journal(Ids.next("txn"), -100_01, 100_01)))
                .hasMessageContaining("account_no_overdraft");
    }

    @Test
    void refusesAnEntryInAnotherCurrency() {
        String usd = api.account("USD", 0);
        String id = Ids.next("txn");
        assertThatThrownBy(() -> inTransaction("app", transaction(id), entry(id, alice, -1), entry(id, usd, 1)))
                .hasMessageContaining("violates foreign key constraint");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "update ledger_entry set amount = amount + 1",
                "delete from ledger_entry",
                "truncate ledger_entry cascade",
                "update ledger_transaction set kind = 'DEPOSIT'",
                "delete from ledger_transaction",
                "truncate ledger_transaction cascade"
            })
    void historyCannotBeChanged(String sql) {
        assertThatThrownBy(() -> inTransaction("app", sql)).hasMessageContaining("permission denied");
        assertThatThrownBy(() -> inTransaction("owner", sql)).hasMessageContaining("append-only");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "update account set posted = 1",
                "update account set held = 0",
                "update account set last_posted_at = now()",
                "insert into account (id, type, currency, name, posted) values ('CHEAT', 'CUSTOMER', 'EUR', 'x', 5)",
                "alter table ledger_entry disable trigger all",
                "create table mine (id int)"
            })
    void theServiceRoleCannotWriteBalancesOrChangeTheSchema(String sql) {
        assertThatThrownBy(() -> inTransaction("app", sql))
                .isInstanceOfSatisfying(
                        SQLException.class, e -> assertThat(e.getSQLState()).isEqualTo("42501"));
    }

    private String journal(String id, long debit, long credit) {
        return String.join(";", transaction(id), entry(id, alice, debit), entry(id, bob, credit));
    }

    private static String transaction(String id) {
        return "insert into ledger_transaction (id, kind, currency, posted_at) values ('" + id
                + "', 'DEPOSIT', 'EUR', clock_timestamp())";
    }

    private static String entry(String transaction, String account, long amount) {
        return "insert into ledger_entry (transaction_id, account_id, currency, amount) values ('%s', '%s', 'EUR', %d)"
                .formatted(transaction, account, amount);
    }

    private static void inTransaction(String role, String... statements) throws SQLException {
        try (Connection connection = DriverManager.getConnection(
                        Infrastructure.database().getJdbcUrl(), "counterpost_" + role, role);
                Statement statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            for (String sql : statements) {
                statement.execute(sql);
            }
            connection.commit();
        }
    }
}
