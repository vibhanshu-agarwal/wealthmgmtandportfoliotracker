package com.wealth.insight.adapter.in.web;

import com.wealth.insight.application.port.in.AnswerChat;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Error bodies as a real caller sees them, under the shipped application.yml. A real port is needed:
 * MockMvc never runs the container's error dispatch.
 */
@SpringBootTest(
        classes = ErrorResponseDisclosureTest.App.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ErrorResponseDisclosureTest {

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @Import({ChatController.class, GlobalExceptionHandler.class})
    static class App {
        @Bean
        AnswerChat failingChat() {
            return request -> {
                throw new IllegalStateException("internal-detail-do-not-leak");
            };
        }
    }

    @LocalServerPort int port;

    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void serverError_doesNotDiscloseExceptionClassOrMessage() throws Exception {
        HttpResponse<String> response = send("POST", "/api/chat", "{\"message\":\"hi\"}");

        assertThat(response.statusCode()).isEqualTo(500);
        assertThat(response.body())
                .contains("\"status\":500")
                .doesNotContain("IllegalStateException", "internal-detail-do-not-leak");
    }

    @Test
    void clientErrors_keepTheirStatus() throws Exception {
        assertThat(send("POST", "/api/chat", "{not json").statusCode()).isEqualTo(400);
        assertThat(send("GET", "/api/nope", "").statusCode()).isEqualTo(404);
        assertThat(send("GET", "/api/chat", "").statusCode()).isEqualTo(405);
    }

    private HttpResponse<String> send(String method, String path, String body) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .method(method, HttpRequest.BodyPublishers.ofString(body))
                .build();
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
