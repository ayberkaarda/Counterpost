package dev.counterpost.security;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import java.util.List;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class ApiDocumentation {

    @Bean
    OpenAPI openApi() {
        return new OpenAPI()
                // Relative, so that the document is the same wherever the service runs.
                .servers(List.of(new Server().url("/")))
                .info(
                        new Info()
                                .title("Counterpost API")
                                .version("v1")
                                .description(
                                        "Accounts, payments and a double-entry ledger. Amounts are integers in minor units. "
                                                + "Every POST needs an Idempotency-Key; repeating it returns the first response."))
                .components(new Components()
                        .addSecuritySchemes(
                                "token",
                                new SecurityScheme()
                                        .type(SecurityScheme.Type.HTTP)
                                        .scheme("bearer")
                                        .bearerFormat("JWT")))
                .addSecurityItem(new SecurityRequirement().addList("token"));
    }

    /** Every POST creates something, and every error is a problem document. */
    @Bean
    OpenApiCustomizer responses() {
        return api -> {
            api.getComponents().addSchemas("Problem", problem());
            Content content = new Content()
                    .addMediaType(
                            "application/problem+json",
                            new MediaType().schema(new Schema<>().$ref("#/components/schemas/Problem")));
            for (PathItem path : api.getPaths().values()) {
                for (Operation operation : path.readOperations()) {
                    operation
                            .getResponses()
                            .addApiResponse(
                                    "default",
                                    new ApiResponse()
                                            .description("The request was refused")
                                            .content(content));
                }
                if (path.getPost() != null) {
                    ApiResponses responses = path.getPost().getResponses();
                    ApiResponse created = responses.remove("200");
                    if (created != null) {
                        responses.addApiResponse("201", created.description("Created"));
                    }
                }
            }
        };
    }

    private static Schema<?> problem() {
        Schema<?> violation =
                new ObjectSchema().addProperty("field", new StringSchema()).addProperty("message", new StringSchema());
        violation.setRequired(List.of("field", "message"));
        ArraySchema violations = new ArraySchema();
        violations.setItems(violation);
        violations.setDescription("What is wrong with which field, if the request is invalid");
        Schema<?> problem = new ObjectSchema()
                .addProperty("status", new IntegerSchema())
                .addProperty("title", new StringSchema())
                .addProperty("detail", new StringSchema().description("For people"))
                .addProperty("code", new StringSchema().description("Stable, for programs"))
                .addProperty("violations", violations);
        problem.setRequired(List.of("status", "title", "detail", "code"));
        return problem;
    }
}
