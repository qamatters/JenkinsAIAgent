package com.agent;

import com.agent.gitHUB.FileInfo;
import io.restassured.RestAssured;
import io.restassured.path.json.JsonPath;
import io.restassured.response.Response;

import java.io.IOException;
import java.util.*;

import static io.restassured.RestAssured.given;


public class GitHubClient {

    private final String token;

    public GitHubClient(Properties cfg) {
        this.token = cfg.getProperty("github.token");
    }

    /* -------------------------- Utility HTTP Methods --------------------------- */
    private Response get(String url) {
        RestAssured.baseURI = "https://api.github.com";
        return given()
                .header("Authorization", "token " + token)
//                .log().all()               // log request
                .when()
                .get(url)
                .then()
//                .log().all()               // log response
                .extract()
                .response();
    }

    private Response post(String url, Object payload) {
        RestAssured.baseURI = "https://api.github.com";
        return given()
                .header("Authorization", "token " + token)
                .contentType("application/json")
                .body(payload)
//                .log().all()               // log request
                .when()
                .post(url)
                .then()
//                .log().all()               // log response
                .extract()
                .response();
    }

    private Response put(String url, Object payload) {
        RestAssured.baseURI = "https://api.github.com";
        return given()
                .header("Authorization", "token " + token)
                .contentType("application/json")
                .body(payload)
//                .log().all()               // log request
                .when()
                .put(url)
                .then()
//                .log().all()               // log response
                .extract()
                .response();
    }

    // 5) GET ALL FILE NAMES FROM A FOLDER
    public List<String> getAllFiles(String owner, String repo, String path) {
        RestAssured.baseURI = "https://api.github.com";
        String url = String.format("/repos/%s/%s/contents/%s", owner, repo, path);
        Response resp = get(url);
        if (resp.statusCode() == 404) {
            System.out.println("Folder not found: " + path);
            return Collections.emptyList();
        }
        resp.then().statusCode(200);

        List<String> names = new ArrayList<>();
        List<Map<String, Object>> items = resp.jsonPath().getList(""); // root JSON array
        for (Map<String, Object> item : items) {
            String type = (String) item.get("type");
            String name = (String) item.get("name");
            names.add(name);
        }
        return names;
    }

    public List<FileInfo> getAllFilesWithPath(String owner, String repo, String path) {
        List<FileInfo> results = new ArrayList<>();
        fetchRecursive(owner, repo, path, results);
        return results;
    }

    private void fetchRecursive(String owner, String repo, String path, List<FileInfo> results) {
        String url = String.format("/repos/%s/%s/contents/%s", owner, repo, path == null ? "" : path);
        Response resp = get(url);
        if (resp.statusCode() == 404) {
            System.out.println("Not found: " + path);
            return;
        }
        List<Map<String, Object>> items = resp.jsonPath().getList("");
        for (Map<String, Object> item : items) {
            String type = (String) item.get("type");       // "file" or "dir"
            String name = (String) item.get("name");
            String itemPath = (String) item.get("path");   // << FULL PATH directly from GitHub
            if ("file".equals(type)) {
                results.add(new FileInfo(name, itemPath));
            } else if ("dir".equals(type)) {
                fetchRecursive(owner, repo, itemPath, results);
            }
        }
    }




    /* ---------------------------- API Specific Methods --------------------------- */

    private String getRepoDefaultBranch(String owner, String repo) {
        String url = String.format("/repos/%s/%s", owner, repo);
        Response resp = get(url);
        resp.then().statusCode(200);

        JsonPath jp = resp.jsonPath();
        String defaultBranch = jp.getString("default_branch");
        System.out.println("default branch is :" + defaultBranch);
        return defaultBranch;
    }

    private String getBranchSha(String owner, String repo, String branchName) {
        String url = String.format("/repos/%s/%s/git/ref/heads/%s", owner, repo, branchName);
        Response resp = get(url);
        resp.then().statusCode(200);
        String sha = resp.jsonPath().getString("object.sha");
        System.out.println(" grtbranch sha : " + sha);
        return sha;
    }

    private void createGitRef(String owner, String repo, String branchName, String sha) {
        System.out.println("------------Create branch:" + branchName + "------------------------");
        String url = String.format("/repos/%s/%s/git/refs", owner, repo);
        String payload = "{ \"ref\": \"refs/heads/" + branchName + "\", \"sha\": \"" + sha + "\" }";
        Response resp = post(url, payload);
        resp.then().statusCode(201);
    }

    private JsonPath getFileMetadata(String owner, String repo, String path, String branch) {
        String url = String.format("/repos/%s/%s/contents/%s?ref=%s", owner, repo, path, branch);
        Response resp = get(url);
        if (resp.statusCode() == 404) return null;
        return resp.jsonPath();
    }

    /* -------------------------------- Public Methods ------------------------------- */

    // 1) GET FILE CONTENT
    public String getFileContent(String owner, String repo, String path) throws IOException {
        String url = String.format("/repos/%s/%s/contents/%s", owner, repo, path);
        Response resp = get(url);
        if (resp.statusCode() == 404) return null;
        resp.then().statusCode(200);
        String encoded = resp.jsonPath().getString("content").replaceAll("\n", "");
        byte[] decoded = Base64.getDecoder().decode(encoded);
        return new String(decoded);
    }

    // 2) CREATE BRANCH
    public void createBranch(String owner, String repo, String branchName, String sha) {
        String defaultBranch = getRepoDefaultBranch(owner, repo);
        createGitRef(owner, repo, branchName, sha);
    }

    // 3) UPDATE FILE
    public void updateFile(String owner, String repo, String path, String message, String content, String branch, String sha) {
        JsonPath meta = getFileMetadata(owner, repo, path, branch);
        String encoded = Base64.getEncoder().encodeToString(content.getBytes());
        String payload = "{"
                + "\"message\":\"" + message + "\","
                + "\"content\":\"" + encoded + "\","
                + (branch != null ? "\"branch\":\"" + branch + "\"," : "")
                + (sha != null ? "\"sha\":\"" + sha + "\"" : "")
                + "}";
        String url = String.format("/repos/%s/%s/contents/%s", owner, repo, path);
        Response resp = put(url, payload);
        resp.then().statusCode(200).log().ifError();
    }

    // 4) CREATE PULL REQUEST
    public String createPullRequest(String owner, String repo, String head, String base, String title, String body) {
        String url = String.format("/repos/%s/%s/pulls", owner, repo);
        String payload = "{"
                + "\"title\":\"" + title + "\","
                + "\"head\":\"" + head + "\","
                + "\"base\":\"" + base + "\","
                + "\"body\":\"" + body + "\""
                + "}";
        Response resp = post(url, payload);
        resp.then().statusCode(201);
        return resp.jsonPath().getString("html_url");
    }

    public boolean branchExists(String owner, String repo, String branchName) {
        try {
            String url = String.format("https://api.github.com/repos/%s/%s/branches/%s", owner, repo, branchName);
            Response response = get(url);

            // GitHub returns 200 if branch exists, 404 if not
            return response.statusCode() == 200;

        } catch (Exception e) {
            System.err.println("Error checking branch existence: " + e.getMessage());
            return false;
        }
    }

    public String getBranchSHA(String githubOwner, String githubRepo, String branchName) {
        try {
            // API URL to get branch info
            String url = String.format("https://api.github.com/repos/%s/%s/branches/%s", githubOwner, githubRepo, branchName);
            Response response = get(url);

            if (response.statusCode() == 200) {
                // Parse JSON to get commit SHA
                String sha = response.jsonPath().getString("commit.sha");
                System.out.println("Latest SHA for branch " + branchName + ": " + sha);
                return sha;
            } else if (response.statusCode() == 404) {
                System.out.println("Branch " + branchName + " not found.");
                return null;
            } else {
                System.err.println("Failed to get branch SHA. Status: " + response.statusCode());
                return null;
            }

        } catch (Exception e) {
            System.err.println("Error fetching branch SHA: " + e.getMessage());
            return null;
        }
    }

    public String getFileSHA(String owner, String repo, String path, String branch) {
        try {
            // API URL to get file contents on a specific branch
            String url = String.format("https://api.github.com/repos/%s/%s/contents/%s?ref=%s", owner, repo, path, branch);
            Response response = get(url);

            if (response.statusCode() == 200) {
                // Parse JSON to get SHA
                String sha = response.jsonPath().getString("sha");
                System.out.println("SHA for file " + path + " on branch " + branch + ": " + sha);
                return sha;
            } else if (response.statusCode() == 404) {
                System.out.println("File " + path + " not found on branch " + branch);
                return null;
            } else {
                System.err.println("Failed to get file SHA. Status: " + response.statusCode());
                return null;
            }

        } catch (Exception e) {
            System.err.println("Error fetching file SHA: " + e.getMessage());
            return null;
        }
    }

    public boolean fileExists(String githubOwner, String githubRepo, String repoPath, String branchName) {

        String url = String.format(
                "https://api.github.com/repos/%s/%s/contents/%s?ref=%s",
                githubOwner, githubRepo, repoPath, branchName
        );

        System.out.println("Checking file exists → " + url);

        Response resp = given()
                .header("Authorization", "token " + token)
                .log().all()
                .when()
                .get(url)
                .then()
                .log().all()
                .extract()
                .response();

        int status = resp.statusCode();

        // File exists
        if (status == 200) {
            return true;
        }

        // File NOT found
        if (status == 404) {
            return false;
        }

        // Unexpected error
        throw new RuntimeException("GitHub API error while checking file existence: " +
                status + " → " + resp.asString());
    }
}




