package dev.counterpost.ledger;

import static dev.counterpost.Api.cash;
import static dev.counterpost.Api.payment;
import static dev.counterpost.Api.transfer;
import static org.assertj.core.api.Assertions.assertThat;

import dev.counterpost.Api;
import dev.counterpost.Api.Response;
import dev.counterpost.IntegrationTest;
import dev.counterpost.LedgerInvariants;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.lifecycle.BeforeProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestContextManager;

/**
 * Runs random sequences of operations against the service and against a model that is small enough to be obviously
 * right. After each operation both must agree and the ledger must be consistent. A failing sequence is shrunk.
 */
@IntegrationTest
class RandomOperationsTest {

    private static final int ACCOUNTS = 3;

    @Autowired
    Api api;

    @Autowired
    JdbcClient jdbc;

    enum Action {
        DEPOSIT,
        WITHDRAW,
        TRANSFER,
        REVERSE,
        AUTHORIZE,
        CAPTURE,
        VOID,
        REFUND,
        REPEAT
    }

    /** @param pick selects an earlier transaction or request for the actions that need one */
    record Step(Action action, int from, int to, long amount, int pick) {}

    record Request(String key, String path, Map<String, Object> body, Response response) {}

    record Moved(String id, int from, int to, long amount) {}

    /** A payment in the model. {@code captured} is what the payee got, or {@code OPEN}. */
    private static final class Hold {

        static final long OPEN = -1;

        final String id;
        final int payer;
        final int payee;
        final long amount;
        long captured = OPEN;
        long refunded;

        Hold(String id, int payer, int payee, long amount) {
            this.id = id;
            this.payer = payer;
            this.payee = payee;
            this.amount = amount;
        }
    }

    /** The model: available balances by account, and which movements can still be reversed. {@code OUTSIDE} is settlement. */
    private final class Run {

        static final int OUTSIDE = -1;

        final List<String> accounts = new ArrayList<>();
        final long[] balances = new long[ACCOUNTS];
        final List<Moved> moved = new ArrayList<>();
        final List<String> reversed = new ArrayList<>();
        final List<Hold> holds = new ArrayList<>();
        final List<Request> requests = new ArrayList<>();

        void execute(Step step) {
            String from = accounts.get(step.from());
            String to = accounts.get(step.to());
            switch (step.action()) {
                case DEPOSIT ->
                    move("/v1/deposits", cash(from, step.amount(), "EUR"), OUTSIDE, step.from(), step.amount());
                case WITHDRAW ->
                    move("/v1/withdrawals", cash(from, step.amount(), "EUR"), step.from(), OUTSIDE, step.amount());
                case TRANSFER ->
                    move(
                            "/v1/transfers",
                            transfer(from, to, step.amount(), "EUR"),
                            step.from(),
                            step.to(),
                            step.amount());
                case REVERSE -> {
                    if (!moved.isEmpty()) {
                        reverse(moved.get(step.pick() % moved.size()));
                    }
                }
                case AUTHORIZE -> authorize(step);
                case CAPTURE, VOID, REFUND -> {
                    if (!holds.isEmpty()) {
                        Hold hold = holds.get(step.pick() % holds.size());
                        switch (step.action()) {
                            case CAPTURE -> capture(hold, step.amount());
                            case VOID -> voidHold(hold);
                            default -> refund(hold, step.amount());
                        }
                    }
                }
                case REPEAT -> {
                    if (!requests.isEmpty()) {
                        repeat(requests.get(step.pick() % requests.size()));
                    }
                }
            }
        }

        private void move(String path, Map<String, Object> body, int from, int to, long amount) {
            boolean allowed = from != to && (from == OUTSIDE || balances[from] >= amount);
            Response response = send(path, body);
            assertThat(response.status()).isEqualTo(allowed ? 201 : 422);
            if (allowed) {
                apply(from, to, amount);
                moved.add(new Moved(response.text("id"), from, to, amount));
            }
        }

        private void reverse(Moved original) {
            boolean allowed = !reversed.contains(original.id())
                    && (original.to() == OUTSIDE || balances[original.to()] >= original.amount());
            Response response = send("/v1/transactions/" + original.id() + "/reversals", Map.of());
            assertThat(response.status()).isEqualTo(allowed ? 201 : 422);
            if (allowed) {
                apply(original.to(), original.from(), original.amount());
                reversed.add(original.id());
            }
        }

        private void authorize(Step step) {
            boolean allowed = step.from() != step.to() && balances[step.from()] >= step.amount();
            Response response = send(
                    "/v1/payments", payment(accounts.get(step.from()), accounts.get(step.to()), step.amount(), "EUR"));
            assertThat(response.status()).isEqualTo(allowed ? 201 : 422);
            if (allowed) {
                balances[step.from()] -= step.amount();
                holds.add(new Hold(response.text("id"), step.from(), step.to(), step.amount()));
            }
        }

        private void capture(Hold hold, long amount) {
            boolean allowed = hold.captured == Hold.OPEN && amount <= hold.amount;
            Response response = send("/v1/payments/" + hold.id + "/captures", Map.of("amount", amount));
            assertThat(response.status()).isEqualTo(allowed ? 201 : 422);
            if (allowed) {
                hold.captured = amount;
                balances[hold.payee] += amount;
                balances[hold.payer] += hold.amount - amount;
            }
        }

        private void voidHold(Hold hold) {
            boolean allowed = hold.captured == Hold.OPEN;
            Response response = send("/v1/payments/" + hold.id + "/void", Map.of());
            assertThat(response.status()).isEqualTo(allowed ? 201 : 422);
            if (allowed) {
                hold.captured = 0;
                balances[hold.payer] += hold.amount;
            }
        }

        private void refund(Hold hold, long amount) {
            boolean allowed = hold.captured - hold.refunded >= amount && balances[hold.payee] >= amount;
            Response response = send("/v1/payments/" + hold.id + "/refunds", Map.of("amount", amount));
            assertThat(response.status()).isEqualTo(allowed ? 201 : 422);
            if (allowed) {
                hold.refunded += amount;
                balances[hold.payee] -= amount;
                balances[hold.payer] += amount;
            }
        }

        private void repeat(Request request) {
            Response again = api.send(request.key(), request.path(), request.body());
            assertThat(again.replayed()).isTrue();
            assertThat(again.status()).isEqualTo(request.response().status());
            assertThat(again.body()).isEqualTo(request.response().body());
        }

        private Response send(String path, Map<String, Object> body) {
            String key = accounts.getFirst() + "-" + requests.size();
            Response response = api.send(key, path, body);
            requests.add(new Request(key, path, body, response));
            return response;
        }

        private void apply(int from, int to, long amount) {
            if (from != OUTSIDE) {
                balances[from] -= amount;
            }
            if (to != OUTSIDE) {
                balances[to] += amount;
            }
        }
    }

    @BeforeProperty
    void startApplication() throws Exception {
        new TestContextManager(getClass()).prepareTestInstance(this);
    }

    @Property(tries = 60)
    void theServiceAgreesWithTheModelAfterEveryOperation(@ForAll("steps") List<Step> steps) {
        Run run = new Run();
        for (int i = 0; i < ACCOUNTS; i++) {
            run.accounts.add(api.account("EUR", 0));
        }
        for (Step step : steps) {
            run.execute(step);
            for (int i = 0; i < ACCOUNTS; i++) {
                assertThat(api.available(run.accounts.get(i))).isEqualTo(run.balances[i]);
            }
            LedgerInvariants.check(jdbc);
        }
    }

    @Provide
    Arbitrary<List<Step>> steps() {
        Arbitrary<Integer> account = Arbitraries.integers().between(0, ACCOUNTS - 1);
        return Combinators.combine(
                        Arbitraries.of(Action.class),
                        account,
                        account,
                        Arbitraries.longs().between(1, 1000),
                        Arbitraries.integers().between(0, 100))
                .as(Step::new)
                .list()
                .ofMinSize(1)
                .ofMaxSize(40);
    }
}
