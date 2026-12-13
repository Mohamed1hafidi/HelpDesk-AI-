package com.helpdesk.acceptance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

public class SmokeSteps {

    private final HttpClient client = HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(5))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build();

    private String baseUrl;
    private String hostHeader;
    private HttpResponse<String> response;

    @Given("l'URL de base est {string} avec l'en-tête Host {string}")
    public void configureTarget(String baseUrl, String hostHeader) {
        this.baseUrl = System.getProperty("app.baseUrl", baseUrl);
        this.hostHeader = System.getProperty("app.hostHeader", hostHeader);
    }

    @When("je consulte la page d'accueil")
    public void getHomePage() throws Exception {
        response = send(request("/").GET());
    }

    @When("je consulte le health check du core")
    public void getCoreHealth() throws Exception {
        response = send(request("/actuator/health").GET());
    }

    @When("j'appelle la route de connexion avec des identifiants invalides")
    public void postInvalidLogin() throws Exception {
        String payload = "{\"email\":\"smoke@example.com\",\"password\":\"wrong-password\"}";
        response = send(request("/api/auth/login")
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(payload)));
    }

    @Then("le statut HTTP est {int}")
    public void assertStatus(int expected) {
        assertEquals(expected, response.statusCode(), response.body());
    }

    @Then("le statut HTTP est {int} ou {int}")
    public void assertStatusOneOf(int first, int second) {
        int actual = response.statusCode();
        assertTrue(actual == first || actual == second, "unexpected status " + actual + ": " + response.body());
    }

    @Then("le corps contient {string}")
    public void assertBodyContains(String expected) {
        assertTrue(response.body().contains(expected), response.body());
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create(baseUrl + path))
            .timeout(Duration.ofSeconds(10))
            .header("Host", hostHeader);
    }

    private HttpResponse<String> send(HttpRequest.Builder builder) throws Exception {
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
}
