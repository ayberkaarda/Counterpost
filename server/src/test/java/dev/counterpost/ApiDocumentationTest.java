package dev.counterpost;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;

/** The web console generates its types from this document. */
@IntegrationTest
class ApiDocumentationTest {

    @Autowired
    Api api;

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
}
