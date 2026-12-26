package dev.counterpost.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.counterpost.Api;
import dev.counterpost.Infrastructure;
import dev.counterpost.IntegrationTest;
import dev.counterpost.LedgerInvariants;
import dev.counterpost.web.Ids;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Goes around the application and shows that the database alone keeps the ledger consistent. */
@IntegrationTest
class LedgerSchemaTest {

    @Autowired
    Api api;

    @Autowired
    JdbcClient jdbc;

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

    /** Both entries fit their own accounts here, so only the currency of the transaction can stop them. */
    @Test
    void refusesAJournalInTwoCurrencies() {
        String usd = api.account("USD", 0);
        String id = Ids.next("txn");
        String usdEntry =
                "insert into ledger_entry (transaction_id, account_id, currency, amount) values ('%s', '%s', 'USD', 1)"
                        .formatted(id, usd);
        assertThatThrownBy(() -> inTransaction("app", transaction(id), entry(id, alice, -1), usdEntry))
                .hasMessageContaining("ledger_entry_transaction_id_currency_fkey");
    }

    @Test
    void anEntryThatIsSkippedDoesNotChangeTheBalance() throws SQLException {
        String id = Ids.next("txn");
        inTransaction("app", transaction(id), """
                insert into ledger_entry (transaction_id, account_id, currency, amount)
                values ('%1$s', '%2$s', 'EUR', -100), ('%1$s', '%3$s', 'EUR', 100), ('%1$s', '%3$s', 'EUR', 100)
                on conflict do nothing
                """.formatted(id, alice, bob));
        assertThat(api.available(bob)).isEqualTo(100);
        assertThat(api.available(alice)).isEqualTo(99_00);
        LedgerInvariants.check(jdbc);
    }

    @Test
    void refusesEntriesThatDoNotFitTheKind() {
        String deposit = journal(Ids.next("txn"), -100, 100).replace("TRANSFER", "DEPOSIT");
        assertThatThrownBy(() -> inTransaction("app", deposit)).hasMessageContaining("is not a valid DEPOSIT");
    }

    @Test
    void refusesAReversalThatDoesNotMirrorTheOriginal() throws SQLException {
        String original = Ids.next("txn");
        inTransaction("app", journal(original, -100, 100));
        String id = Ids.next("txn");
        assertThatThrownBy(
                        () -> inTransaction("app", reversal(id, original), entry(id, alice, 50), entry(id, bob, -50)))
                .hasMessageContaining("does not mirror");
    }

    @Test
    void refusesAnEntryBeforeATimeThatWasAlreadyReported() {
        String reported = api.read("/v1/accounts/" + alice + "/balance").text("asOf");
        String late = journal(Ids.next("txn"), -100, 100).replace("clock_timestamp()", "'" + reported + "'");
        assertThatThrownBy(() -> inTransaction("app", late)).hasMessageContaining("closed until after");
    }

    @Test
    void refusesATimeInTheFuture() {
        for (String time : new String[] {"'infinity'", "now() + interval '1 day'"}) {
            String future = journal(Ids.next("txn"), -100, 100).replace("clock_timestamp()", time);
            assertThatThrownBy(() -> inTransaction("app", future)).hasMessageContaining("is in the future");
        }
    }

    @Test
    void refusesAReversalOfAReversal() throws SQLException {
        String original = Ids.next("txn");
        inTransaction("app", journal(original, -100, 100));
        String reversal = Ids.next("txn");
        inTransaction("app", reversal(reversal, original), entry(reversal, alice, 100), entry(reversal, bob, -100));
        String again = Ids.next("txn");
        assertThatThrownBy(() -> inTransaction(
                        "app", reversal(again, reversal), entry(again, alice, -100), entry(again, bob, 100)))
                .hasMessageContaining("does not mirror");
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
                "insert into payment (id, payer, payee, currency, amount, status) values ('x', 'a', 'b', 'EUR', 1, 'CAPTURED')",
                "delete from payment",
                "update payment set amount = 1",
                "update account set closed_until = now()",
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
                + "', 'TRANSFER', 'EUR', clock_timestamp())";
    }

    private static String reversal(String id, String original) {
        return "insert into ledger_transaction (id, kind, currency, reverses, posted_at) values ('" + id
                + "', 'REVERSAL', 'EUR', '" + original + "', clock_timestamp())";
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
