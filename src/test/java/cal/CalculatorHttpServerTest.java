package cal;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CalculatorHttpServerTest {

    private HttpServer server;
    private HttpClient client;
    private String baseUrl;

    @BeforeEach
    void startServer() throws IOException {
        server = CalculatorHttpServer.createServer(0);
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
        client = HttpClient.newHttpClient();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void healthEndpointReportsHealthy() throws IOException, InterruptedException {
        HttpResponse<String> response = get("/health");

        assertEquals(200, response.statusCode());
        assertEquals("{\"status\":\"ok\"}", response.body());
    }

    @Test
    void calculationEndpointReturnsTheResult() throws IOException, InterruptedException {
        HttpResponse<String> response = get("/calculate?a=6&op=%2B&b=3");

        assertEquals(200, response.statusCode());
        assertEquals("{\"result\":9.0}", response.body());
    }

    @Test
    void calculationEndpointRejectsDivisionByZero() throws IOException, InterruptedException {
        HttpResponse<String> response = get("/calculate?a=6&op=%2F&b=0");

        assertEquals(422, response.statusCode());
        assertEquals("{\"error\":\"Cannot divide by zero\"}", response.body());
    }

    private HttpResponse<String> get(String path) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + path)).GET().build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
