package cal;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.LongAdder;

public final class CalculatorHttpServer {

    private static final int DEFAULT_PORT = 8080;
    private static final CalculatorEngine ENGINE = new CalculatorEngine();
    private static final Set<String> CALCULATION_PARAMETERS = Set.of("a", "op", "b");
    private static final ConcurrentMap<Integer, LongAdder> RESPONSE_COUNTS = new ConcurrentHashMap<>();
    private static final ConcurrentMap<Integer, LongAdder> ERROR_COUNTS = new ConcurrentHashMap<>();

    private CalculatorHttpServer() {
    }

    public static void start() throws IOException {
        String configuredPort = System.getenv("PORT");
        int port = configuredPort == null || configuredPort.isBlank()
                ? DEFAULT_PORT
                : Integer.parseInt(configuredPort);
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("PORT must be between 1 and 65535");
        }

        HttpServer server = createServer(port);
        server.start();
        System.out.println("Calculator HTTP API listening on port " + port);
    }

    static HttpServer createServer(int port) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);
        server.createContext("/health", CalculatorHttpServer::handleHealth);
        server.createContext("/calculate", CalculatorHttpServer::handleCalculation);
        server.createContext("/metrics", CalculatorHttpServer::handleMetrics);
        return server;
    }

    private static void handleMetrics(HttpExchange exchange) throws IOException {
        if (!"GET".equals(exchange.getRequestMethod())) {
            exchange.getResponseHeaders().set("Allow", "GET");
            sendJson(exchange, 405, "{\"error\":\"Only GET is supported\"}");
            return;
        }
        if (!"/metrics".equals(exchange.getRequestURI().getPath())) {
            sendJson(exchange, 404, "{\"error\":\"Not found\"}");
            return;
        }

        String body = formatMetrics();
        byte[] response = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set(
                "Content-Type", "text/plain; version=0.0.4; charset=utf-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(200, response.length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(response);
        }
    }

    private static String formatMetrics() {
        StringBuilder body = new StringBuilder()
                .append("# HELP calculator_http_responses_total Total HTTP responses by status code.\n")
                .append("# TYPE calculator_http_responses_total counter\n");
        appendCounters(body, "calculator_http_responses_total", RESPONSE_COUNTS);
        body.append("# HELP calculator_http_errors_total Total HTTP error responses by status code.\n")
                .append("# TYPE calculator_http_errors_total counter\n");
        appendCounters(body, "calculator_http_errors_total", ERROR_COUNTS);
        return body.toString();
    }

    private static void appendCounters(
            StringBuilder body, String metricName, ConcurrentMap<Integer, LongAdder> counters) {
        new TreeMap<>(counters).forEach((status, count) ->
                body.append(metricName)
                        .append("{status=\"")
                        .append(status)
                        .append("\"} ")
                        .append(count.sum())
                        .append('\n'));
    }

    private static void handleHealth(HttpExchange exchange) throws IOException {
        if (!"GET".equals(exchange.getRequestMethod())) {
            sendJson(exchange, 405, "{\"error\":\"Only GET is supported\"}");
            return;
        }
        if (!"/health".equals(exchange.getRequestURI().getPath())) {
            sendJson(exchange, 404, "{\"error\":\"Not found\"}");
            return;
        }
        sendJson(exchange, 200, "{\"status\":\"ok\"}");
    }

    private static void handleCalculation(HttpExchange exchange) throws IOException {
        if (!"GET".equals(exchange.getRequestMethod())) {
            exchange.getResponseHeaders().set("Allow", "GET");
            sendJson(exchange, 405, "{\"error\":\"Only GET is supported\"}");
            return;
        }
        if (!"/calculate".equals(exchange.getRequestURI().getPath())) {
            sendJson(exchange, 404, "{\"error\":\"Not found\"}");
            return;
        }

        Map<String, String> parameters;
        try {
            parameters = parseQuery(exchange.getRequestURI().getRawQuery());
        } catch (IllegalArgumentException ex) {
            sendJson(exchange, 400, "{\"error\":\"Invalid query parameters\"}");
            return;
        }

        if (parameters.size() != CALCULATION_PARAMETERS.size()
                || !parameters.keySet().containsAll(CALCULATION_PARAMETERS)) {
            sendJson(exchange, 400, "{\"error\":\"Required query parameters: a, op, b\"}");
            return;
        }

        String operatorValue = parameters.get("op");
        if (operatorValue.length() != 1) {
            sendJson(exchange, 400, "{\"error\":\"Operator must be one of +, -, *, /\"}");
            return;
        }

        double a;
        double b;
        try {
            a = Double.parseDouble(parameters.get("a"));
            b = Double.parseDouble(parameters.get("b"));
        } catch (NumberFormatException ex) {
            sendJson(exchange, 400, "{\"error\":\"Operands must be numbers\"}");
            return;
        }
        if (!Double.isFinite(a) || !Double.isFinite(b)) {
            sendJson(exchange, 400, "{\"error\":\"Operands must be finite numbers\"}");
            return;
        }

        try {
            double result = ENGINE.apply(operatorValue.charAt(0), a, b);
            if (!Double.isFinite(result)) {
                sendJson(exchange, 422, "{\"error\":\"Result is not finite\"}");
                return;
            }
            sendJson(exchange, 200, "{\"result\":" + result + "}");
        } catch (ArithmeticException ex) {
            sendJson(exchange, 422, "{\"error\":\"Cannot divide by zero\"}");
        } catch (IllegalArgumentException ex) {
            sendJson(exchange, 400, "{\"error\":\"Unsupported operator\"}");
        }
    }

    private static Map<String, String> parseQuery(String rawQuery) {
        Map<String, String> parameters = new HashMap<>();
        if (rawQuery == null || rawQuery.isEmpty()) {
            return parameters;
        }

        for (String pair : rawQuery.split("&", -1)) {
            String[] parts = pair.split("=", 2);
            if (parts.length != 2) {
                throw new IllegalArgumentException("Invalid query parameter");
            }
            String key = URLDecoder.decode(parts[0], StandardCharsets.UTF_8);
            String value = URLDecoder.decode(parts[1], StandardCharsets.UTF_8);
            if (!CALCULATION_PARAMETERS.contains(key) || parameters.putIfAbsent(key, value) != null) {
                throw new IllegalArgumentException("Unexpected or duplicate query parameter");
            }
        }
        return parameters;
    }

    private static void sendJson(HttpExchange exchange, int status, String body) throws IOException {
        RESPONSE_COUNTS.computeIfAbsent(status, ignored -> new LongAdder()).increment();
        if (status >= 400) {
            ERROR_COUNTS.computeIfAbsent(status, ignored -> new LongAdder()).increment();
        }
        byte[] response = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, response.length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(response);
        }
    }
}
