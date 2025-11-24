package com.agent;

import io.restassured.RestAssured;
import io.restassured.path.json.JsonPath;
import io.restassured.response.Response;

import java.util.*;

import static io.restassured.RestAssured.given;

public class AIClient {

    private final String apiKey;

    public AIClient(Properties cfg) {
        this.apiKey = cfg.getProperty("openai.api.key", System.getenv("OPENAI_API_KEY"));
    }

    /* -------------------- POST wrapper with logging -------------------- */
    private Response post(String endpoint, Object payload) {
        RestAssured.baseURI = "https://api.openai.com/v1";
        Response response = given()
                .header("Authorization", "Bearer " + apiKey)
                .contentType("application/json")
                .body(payload)
                .log().all()       // request log
                .post(endpoint)
                .then()
//                .log().all()       // response log
                .extract()
                .response();
        System.out.println("Response Status: " + response.statusCode());
        return response;
    }

    /* -------------------- Build Chat Request for GPT-5 mini -------------------- */
    private Map<String, Object> buildChatRequest(String failureText) {
        Map<String, String> sysMsg = Map.of(
                "role", "system",
                "content", "You are an AI assistant that reads Jenkins test failures and suggests Java code fixes. Return the file path and a code snippet wrapped in ```java ... ```."
        );

        Map<String, String> userMsg = Map.of(
                "role", "user",
                "content", "Jenkins failure log:\n" + failureText +
                        "\nProvide: 1) short diagnosis 2) file path 3) code snippet wrapped in ```java```"
        );

        Map<String, Object> req = new HashMap<>();
        req.put("model", "gpt-5-mini");
        req.put("messages", List.of(sysMsg, userMsg));
        req.put("max_completion_tokens", 10000);

        return req;
    }

    /* -------------------- Call OpenAI API -------------------- */
    private String callOpenAI(String failureText) {
        Map<String, Object> payload = buildChatRequest(failureText);
        Response resp = post("/chat/completions", payload);

        if (resp.statusCode() != 200) {
            System.err.println("AI API error: " + resp.statusCode());
            System.err.println("Response: " + resp.getBody().asString());
            return "AI API error: " + resp.statusCode();
        }

        JsonPath jp = resp.jsonPath();
        String content = jp.getString("choices[0].message.content");
        System.out.println("AI content:\n" + content);
        return content != null ? content.trim() : "";
    }

    /* -------------------- Public method -------------------- */
    public String suggestFix(String failureText) {
        if (apiKey == null || apiKey.isBlank()) {
            return "No AI key found";
        }
        return callOpenAI(failureText);
    }
}
