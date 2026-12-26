package com.tomato.live.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.live.dto.Requests.AskRequest;
import com.tomato.live.dto.Responses.Answer;
import com.tomato.live.dto.Responses.Tracking;
import com.tomato.live.entity.*;
import com.tomato.live.security.AuthUser;
import java.time.Duration;
import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

@Service
public class SupportService {
    private static final Logger log = LoggerFactory.getLogger(SupportService.class);
    private static final String SYSTEM = "You are a food delivery support assistant. Always call the tools before "
            + "answering. State only facts present in tool results, in at most three sentences. Never invent a status, "
            + "time or location. You cannot change orders.";

    private final OrderService orders;
    private final SupportTools tools;
    private final TrackingService tracking;
    private final ObjectMapper mapper;
    private final String apiKey;
    private final String model;
    private final RestClient client;

    public SupportService(OrderService orders, SupportTools tools, TrackingService tracking, ObjectMapper mapper,
                          @Value("${app.ai.api-key}") String apiKey, @Value("${app.ai.model}") String model,
                          @Value("${app.ai.base-url}") String baseUrl) {
        this.orders = orders;
        this.tools = tools;
        this.tracking = tracking;
        this.mapper = mapper;
        this.apiKey = apiKey;
        this.model = model;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(Duration.ofSeconds(10));
        this.client = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
    }


    public Answer ask(AskRequest req, AuthUser user) {
        user.require(Role.CUSTOMER);
        Order order = orders.authorized(req.orderId(), user);
        Tracking t = tracking.tracking(order);

        String answer = null;
        String source = "deterministic_fallback";

        if (!apiKey.isBlank() && !model.isBlank()) {
            try {
                answer = askModel(req.question(), order);
                if (answer != null && !answer.isBlank()
                        && Grounding.consistent(answer, order.status, t.etaMinutes())) {
                    source = "ai_tool_assisted";
                } else {
                    answer = null;
                }
            } catch (Exception e) {
                log.warn("LLM unavailable, using fallback: {}",
                        e.getClass().getSimpleName());
            }
        }

        if (answer == null || answer.isBlank()) {
            answer = Grounding.fallback(
                    order.status,
                    order.paymentStatus == PaymentStatus.SUCCEEDED,
                    order.assignedRiderId != null,
                    t.etaMinutes());
        }

        return new Answer(answer, order.id, source);
    }


    /** Returns null unless the model used at least one tool. */
    private String askModel(String question, Order order) throws Exception {
        List<Object> messages = new ArrayList<>();
        messages.add(Map.of("role", "system", "content", SYSTEM));
        messages.add(Map.of("role", "user", "content", "Order " + order.id + ": " + question));
        List<Object> specs = new ArrayList<>();
        for (String name : List.of("get_order_status", "get_order_tracking", "classify_delay")) {
            specs.add(Map.of("type", "function", "function", Map.of("name", name,
                    "description", name.replace('_', ' ') + " for the customer's order",
                    "parameters", Map.of("type", "object",
                            "properties", Map.of("order_id", Map.of("type", "string"))))));
        }
        boolean usedTool = false;
        for (int round = 0; round < 4; round++) {
            JsonNode response = client.post().uri("/chat/completions")
                    .header("Authorization", "Bearer " + apiKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("model", model, "messages", messages, "tools", specs))
                    .retrieve().body(JsonNode.class);
            JsonNode message = response.path("choices").path(0).path("message");
            JsonNode calls = message.path("tool_calls");
            if (!calls.isArray() || calls.isEmpty()) {
                return usedTool ? message.path("content").asText(null) : null;
            }
            messages.add(message);
            for (JsonNode call : calls) {
                // The model's order_id argument is ignored: tools only see the authorized order.
                String result = mapper.writeValueAsString(tools.run(call.path("function").path("name").asText(), order));
                messages.add(Map.of("role", "tool", "tool_call_id", call.path("id").asText(), "content", result));
                usedTool = true;
            }
        }
        return null;
    }
}
