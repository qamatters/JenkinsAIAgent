package com.agent;

import io.restassured.RestAssured;
import io.restassured.response.Response;

import java.util.Base64;
import java.util.Properties;

import static io.restassured.RestAssured.given;

public class JenkinsClient {

    private final Properties cfg;

    public JenkinsClient(Properties cfg) {
        this.cfg = cfg;
        RestAssured.useRelaxedHTTPSValidation(); // Jenkins sometimes uses self-signed certs
    }

    /* -------------------------------------------------------------------
         SECTION 1: Authentication Header
       ------------------------------------------------------------------- */

    private String buildAuthHeader() {
        String user = cfg.getProperty("jenkins.user");
        String token = cfg.getProperty("jenkins.token");

        if (user == null || user.isBlank() || token == null || token.isBlank()) {
            return null; // unauthenticated Jenkins
        }

        String basicAuth = user + ":" + token;
        return "Basic " + Base64.getEncoder().encodeToString(basicAuth.getBytes());
    }

    /* -------------------------------------------------------------------
         SECTION 2: Generic GET Call
       ------------------------------------------------------------------- */

    private Response doGet(String url) {
        var req = given().relaxedHTTPSValidation();
        String auth = buildAuthHeader();
        if (auth != null) req.header("Authorization", auth);
        return req.get(url).andReturn();
    }

    /* -------------------------------------------------------------------
         SECTION 3: Generic POST Call
       ------------------------------------------------------------------- */

    private Response doPost(String url) {
        var req = given().relaxedHTTPSValidation().log().all();
        String auth = buildAuthHeader();
        if (auth != null) req.header("Authorization", auth);
        return req.post(url).andReturn();
    }

    /* -------------------------------------------------------------------
         SECTION 4: Fetch Jenkins Console Text
       ------------------------------------------------------------------- */

    public String fetchConsoleText(String consoleUrl) {
        Response resp = doGet(consoleUrl);

        if (resp.statusCode() != 200) {
            return resp.statusCode() + ": " + resp.getStatusLine();
        }

        return resp.getBody().asString();
    }

    /* -------------------------------------------------------------------
         SECTION 5: Trigger Jenkins Build
       ------------------------------------------------------------------- */

    public void triggerBuild(String consoleUrl) {
        String url = consoleUrl;
        if (url.endsWith("/consoleText")) {
            url = url.substring(0, url.lastIndexOf("/"));
        }
        if (url.endsWith("/lastBuild")) {
            url = url.substring(0, url.lastIndexOf("/"));
        }
        String triggerUrl = url + "/buildWithParameters";
        System.out.println("Build URL is:" + triggerUrl);
        Response resp = doPost(triggerUrl);
        System.out.println("Triggered build: " + resp.statusCode() + " - " + resp.getStatusLine());
    }
}
