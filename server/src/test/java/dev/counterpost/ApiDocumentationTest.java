package dev.counterpost;

import static org.assertj.core.api.Assertions.assertThat;

import dev.counterpost.web.ValidCurrency;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Currency;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.core.util.DefaultIndenter;
import tools.jackson.core.util.DefaultPrettyPrinter;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The web console generates its types from this document. */
@IntegrationTest
class ApiDocumentationTest {

    @Autowired
    Api api;

    @Autowired
    JsonMapper json;

    @Test
    void saysWhatMayBeMissing() {
        JsonNode document = api.read("/openapi").body();
        JsonNode payment = document.at("/components/schemas/PaymentView");
        assertThat(payment.path("required").values()).hasSize(13);
        assertThat(payment.at("/properties/closedAt/type").toString()).contains("string", "null");
        assertThat(payment.at("/properties/id/type").toString()).doesNotContain("null");
        assertThat(document.at("/components/schemas/TimelineEvent/properties/request")
                        .toString())
                .contains("schemas/Request", "null");
        assertThat(document.at("/components/schemas/PagePaymentView/properties/nextCursor/type")
                        .toString())
                .contains("null");
        assertThat(document.at("/components/schemas/AuthorizeRequest/required").toString())
                .doesNotContain("reference");
    }

    @Test
    void describesCreationAndErrors() {
        JsonNode responses = api.read("/openapi").body().at("/paths/~1v1~1transfers/post/responses");
        assertThat(responses.propertyNames()).containsExactlyInAnyOrder("201", "default");
        assertThat(responses.at("/default/content").toString()).contains("application/problem+json", "Problem");
    }

    /**
     * The console must read "100" as the same number of minor units as the service. Browsers have tables of their own that
     * differ from ISO 4217, for example for HUF, so the console gets this one. Copy {@code server/build/currencies.json}
     * over the committed file after a new Java release changed it.
     */
    @Test
    void theConsoleKnowsTheDecimalsOfEveryCurrency() throws IOException {
        Map<String, Integer> digits = new TreeMap<>();
        for (Currency currency : Currency.getAvailableCurrencies()) {
            if (ValidCurrency.Validator.isKnown(currency.getCurrencyCode())) {
                digits.put(currency.getCurrencyCode(), currency.getDefaultFractionDigits());
            }
        }
        Files.writeString(Path.of("build/currencies.json"), json.writeValueAsString(digits));
        assertThat(json.readTree(Files.readString(Path.of("../web/src/money/currencies.json"))))
                .isEqualTo(json.valueToTree(digits));
    }

    /** After a change of the API, copy {@code server/build/openapi.json} over the committed file. */
    @Test
    void theCommittedDocumentIsCurrent() throws IOException {
        JsonNode document = api.read("/openapi").body();
        Path current = Path.of("build/openapi.json");
        String text = json.writerWithDefaultPrettyPrinter()
                .with(new DefaultPrettyPrinter()
                        .withObjectIndenter(new DefaultIndenter("  ", "\n"))
                        .withArrayIndenter(new DefaultIndenter("  ", "\n")))
                .writeValueAsString(document);
        Files.writeString(current, text + "\n");
        assertThat(json.readTree(Files.readString(Path.of("../docs/openapi.json"))))
                .isEqualTo(json.readTree(Files.readString(current)));
    }
}
