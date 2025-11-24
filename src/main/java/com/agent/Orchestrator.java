package com.agent;

import com.agent.gitHUB.FileInfo;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class Orchestrator {

    private final JenkinsClient jenkins;
    private final AIClient ai;
    private final GitHubClient gh;
    private final Properties cfg;

    // fallback suggestion file in resources
    private static final String FALLBACK_DIR = "src/main/resources";
    private static final String FALLBACK_FILENAME = "suggestions-for_fixing_last_build_failure.txt";

    public Orchestrator(Properties cfg) {
        this.cfg = cfg;
        this.jenkins = new JenkinsClient(cfg);
        this.ai = new AIClient(cfg);
        this.gh = new GitHubClient(cfg);
    }

    /**
     * Main orchestrator flow (entry)
     */
    public void run(String jenkinsConsoleUrl, String githubOwner, String githubRepo) {
        try {
//             1) Fetch Jenkins logs
            String logs = fetchJenkinsLogs(jenkinsConsoleUrl);

            // 2) Map failure class names -> guessed file names (filename -> guessed path)
            Map<String, String> guessedMap = extractFailureFileMap(logs);
            System.out.println("Guessed file map (filename -> guessed path): " + guessedMap);

            // 3) Build AI input from failures
            List<TestFailure> failures = parseTestFailures(logs);
            String aiInput = failures.isEmpty() ? logs : buildAIInput(failures);
            System.out.println("AI input preview:\n" + (aiInput.length() > 500 ? aiInput.substring(0, 500) + "..." : aiInput));

            // 4) Get AI suggestion (use cached file if present)
            String latestAISuggestion = getAISuggestionSafe(aiInput);
//            String aiSuggestion = AIFileCache.getCachedOrStore("");
            System.out.println("AI suggestion preview:\n" + (latestAISuggestion.length() > 800 ? latestAISuggestion.substring(0, 800) + "..." : latestAISuggestion));

            // 5) Resolve guessed filenames to actual repo paths (search repo)
            Map<String, String> resolvedMap = resolveGuessedMapToRepoPaths(guessedMap, githubOwner, githubRepo);
            System.out.println("Resolved file paths: " + resolvedMap);

            // 6) Prepare branch (create if not exist)
            String branchName = cfg.getProperty("github.branch", "Feature_AI");
            ensureBranchExists(githubOwner, githubRepo, branchName);

            boolean anyRealFileUpdated = false;

            // 7) For each resolved path: fetch content, apply patch, commit (use SHA)
            for (Map.Entry<String, String> e : resolvedMap.entrySet()) {
                String fileName = e.getKey();
                String repoPath = e.getValue();
                if (repoPath == null) {
                    System.out.println("No repo path found for " + fileName + ", skipping.");
                    continue;
                }

                try {
                    System.out.println("Processing repo file: " + repoPath);

                    // check existence explicitly (fileExists may use a branch)
                    boolean exists = gh.fileExists(githubOwner, githubRepo, repoPath, branchName);
                    if (!exists) {
                        System.out.println("File not present on branch " + branchName + ": " + repoPath + ". Skipping.");
                        continue;
                    }

                    String original = gh.getFileContent(githubOwner, githubRepo, repoPath);
                    if (original == null) {
                        System.out.println("Could not fetch content for " + repoPath + ". Skipping.");
                        continue;
                    }

                    // apply patch using AI suggestion (simple heuristic)
                    String updated = applySimplePatch(original, latestAISuggestion, repoPath);

                    // fetch latest sha for safe update
                    String sha = gh.getFileSHA(githubOwner, githubRepo, repoPath, branchName);

                    gh.updateFile(githubOwner, githubRepo, repoPath,
                            "Auto-fix applied by AI agent", updated, branchName, sha);

                    System.out.println("Committed update to " + repoPath + " on branch " + branchName);
                    anyRealFileUpdated = true;

                } catch (Exception ex) {
                    System.err.println("Failed to update file " + repoPath + ": " + ex.getMessage());
                    ex.printStackTrace();
                }
            }

            // 8) If no real file was updated, write fallback text file with AI suggestion
            if (!anyRealFileUpdated) {
                writeFallbackSuggestion(latestAISuggestion);
                System.out.println("No real files updated. Please review AI suggestions at: " + FALLBACK_DIR + "/" + FALLBACK_FILENAME);
                return; // do not create PR nor trigger Jenkins
            }

//             9) Create a single PR for the branch
            try {
                String prUrl = gh.createPullRequest(githubOwner, githubRepo,
                        branchName, "main", "Auto-fix by Jenkins-AI-Agent", latestAISuggestion);
                System.out.println("PR created: " + prUrl);
            } catch (Exception e) {
                System.err.println("PR creation failed: " + e.getMessage());
            }

            // 10) Trigger Jenkins build only if real files were updated
            try {
                jenkins.triggerBuild(jenkinsConsoleUrl);
                System.out.println("Triggered Jenkins build.");
            } catch (Exception e) {
                System.err.println("Failed to trigger Jenkins build: " + e.getMessage());
            }

        } catch (Exception ex) {
            System.err.println("Orchestrator failed: " + ex.getMessage());
            ex.printStackTrace();
        }
    }

    // ---------------- Helper & utility methods ----------------

    private String fetchJenkinsLogs(String consoleUrl) {
        String logs = jenkins.fetchConsoleText(consoleUrl);
        System.out.println("=== Jenkins logs preview ===");
        System.out.println(logs.length() > 2000 ? logs.substring(logs.length() - 2000) : logs);
        return logs;
    }

    private String getAISuggestionSafe(String aiInput) {
        try {
            return ai.suggestFix(aiInput);
        } catch (Exception e) {
            System.err.println("AI suggestion failed: " + e.getMessage());
            return "(SIMULATION) AI call failed, please check manually.";
        }
    }

    /**
     * Build a simple map: filename -> guessed path.
     * This is a heuristic. We will later resolve using repo file listing.
     */
    private Map<String, String> extractFailureFileMap(String logs) {
        Map<String, String> map = new LinkedHashMap<>();

        // try to find Class: NAME or plain file-like tokens from logs
        Pattern classPattern = Pattern.compile("Class:\\s*([A-Za-z0-9_\\$]+)");
        Matcher cm = classPattern.matcher(logs);
        while (cm.find()) {
            String className = cm.group(1).trim();
            String fileName = className.endsWith(".java") ? className : className + ".java";
            // generic guess: if name contains "test" -> test path else main
            String guessed = fileName.toLowerCase().contains("test") ?
                    "src/test/java/" + fileName : "src/main/java/" + fileName;
            map.put(fileName, guessed);
        }

        // fallback: try to capture filenames directly from AI-like suggestions within logs (e.g., AISolution.java)
        Pattern fileNamePattern = Pattern.compile("([A-Za-z0-9_\\-]+\\.(java|xml|properties|yml|yaml|json))");
        Matcher fm = fileNamePattern.matcher(logs);
        while (fm.find()) {
            String file = fm.group(1).trim();
            map.putIfAbsent(file, "src/main/java/" + file); // keep existing guessed first
        }

        return map;
    }

    /**
     * Resolve guessed map to actual paths by scanning repository file list.
     * Returns filename -> resolved repo path (or null if not found).
     */
    private Map<String, String> resolveGuessedMapToRepoPaths(Map<String, String> guessedMap, String owner, String repo) {
        Map<String, String> resolved = new LinkedHashMap<>();
        List<FileInfo> allFiles = gh.getAllFilesWithPath(owner, repo, "src");
        if (allFiles == null) allFiles = Collections.emptyList();

        // index by filename lower -> list of FileInfo
        Map<String, List<FileInfo>> byName = new HashMap<>();
        for (FileInfo fi : allFiles) {
            byName.computeIfAbsent(fi.name.toLowerCase(), k -> new ArrayList<>()).add(fi);
        }

        for (Map.Entry<String, String> e : guessedMap.entrySet()) {
            String fileName = e.getKey();
            String guessed = e.getValue();

            // 1) prefer exact guessed path if present
            Optional<FileInfo> exact = allFiles.stream().filter(f -> f.path.equalsIgnoreCase(guessed)).findFirst();
            if (exact.isPresent()) {
                resolved.put(fileName, exact.get().path);
                continue;
            }

            // 2) try to find by filename in repo index
            List<FileInfo> matches = byName.get(fileName.toLowerCase());
            if (matches != null && !matches.isEmpty()) {
                // If multiple matches, pick the one in src/main/java or src/test/java first
                FileInfo chosen = matches.stream()
                        .filter(fi -> fi.path.contains("/src/main/") || fi.path.contains("/src/test/"))
                        .findFirst()
                        .orElse(matches.get(0));
                resolved.put(fileName, chosen.path);
            } else {
                // 3) not found
                resolved.put(fileName, null);
            }
        }
        return resolved;
    }

    /**
     * Apply simple patch using AI suggestion. Existing logic preserved.
     */
    private String applySimplePatch(String original, String aiSuggestion, String targetPath) {
        String lower = targetPath.toLowerCase();

        if (lower.endsWith(".java") && aiSuggestion != null && aiSuggestion.contains("```java")) {
            int s = aiSuggestion.indexOf("```java") + 7;
            int e = aiSuggestion.indexOf("```", s);
            if (e > s) {
                String code = aiSuggestion.substring(s, e).trim();
                if (original.contains("// AUTO_FIX_ME")) {
                    return original.replace("// AUTO_FIX_ME", code);
                } else {
                    return original + "\n/* AI PATCH */\n" + code + "\n";
                }
            }
        } else if (lower.endsWith(".properties") || lower.endsWith(".yml") || lower.endsWith(".yaml") || lower.endsWith(".json")) {
            return original + "\n# AI PATCH START\n" + aiSuggestion.replace("*/", "* /") + "\n# AI PATCH END\n";
        }

        return original + "\n/* AI SUGGESTION: */\n/* " + aiSuggestion.replace("*/", "* /") + " */\n";
    }

    /**
     * Ensure branch exists; create from main if missing.
     */
    private void ensureBranchExists(String owner, String repo, String branchName) {
        try {
            if (!gh.branchExists(owner, repo, branchName)) {
                String mainSha = gh.getBranchSHA(owner, repo, "main");
                if (mainSha == null) {
                    // try master if main missing
                    mainSha = gh.getBranchSHA(owner, repo, "master");
                }
                if (mainSha != null) {
                    gh.createBranch(owner, repo, branchName, mainSha);
                    System.out.println("Created branch " + branchName + " from main/master SHA " + mainSha);
                } else {
                    System.err.println("Cannot create branch: could not find main/master SHA.");
                }
            } else {
                System.out.println("Branch already exists: " + branchName);
            }
        } catch (Exception e) {
            System.err.println("ensureBranchExists error: " + e.getMessage());
        }
    }

    /**
     * Fallback: write AI suggestion to src/main/resources/suggestions-for_fixing_last_build_failure.txt
     */
    private void writeFallbackSuggestion(String aiSuggestion) {
        try {
            Path dir = Paths.get(FALLBACK_DIR);
            Files.createDirectories(dir);
            Path file = dir.resolve(FALLBACK_FILENAME);
            Files.writeString(file, "AI suggestions for last build failure:\n\n" + aiSuggestion);
            System.out.println("Wrote fallback AI suggestion file to: " + file.toAbsolutePath());
        } catch (IOException e) {
            System.err.println("Failed to write fallback suggestion: " + e.getMessage());
        }
    }

    // -------------------- Parsing helpers reused from previous code --------------------

    private String buildAIInput(List<TestFailure> failures) {
        StringBuilder sb = new StringBuilder();
        sb.append("Detected test failures:\n");
        for (TestFailure f : failures) {
            sb.append("- Class: ").append(f.testClass)
                    .append(", Method: ").append(f.testMethod)
                    .append(", Exception: ").append(f.exception)
                    .append(", Message: ").append(f.message)
                    .append(", TimeElapsed: ").append(f.timeElapsed)
                    .append(", LocatorInfo: ").append(f.locatorInfo)
                    .append("\n");
        }
        return sb.toString();
    }

    private List<TestFailure> parseTestFailures(String logs) {
        List<TestFailure> failures = new ArrayList<>();
        Pattern p = Pattern.compile(
                "(?m)^\\[ERROR\\]\\s+tests\\.UI\\.tests\\.playground\\.AIPOC\\.(\\w+)\\.(\\w+)\\s*--\\s*(?:Time elapsed: ([\\d\\.]+) s )?<<< FAILURE!(?:\\s*\\n)?(.*)$"
        );
        Matcher m = p.matcher(logs);
        while (m.find()) {
            String testClass = m.group(1);
            String testMethod = m.group(2);
            String timeElapsed = m.group(3) != null ? m.group(3) + " s" : "";
            String message = m.group(4).trim().replaceAll("\\n+", " ");
            String exception = detectExceptionType(message);
            String locatorInfo = extractLocatorInfo(message);
            failures.add(new TestFailure(testClass, testMethod, exception, message, timeElapsed, locatorInfo));
        }
        return failures;
    }

    private String detectExceptionType(String message) {
        String[] exceptions = {"TimeoutError", "NullPointerException", "AssertionError", "ArrayIndexOutOfBoundsException", "Error", "Exception"};
        for (String ex : exceptions) {
            if (message.contains(ex)) return ex;
        }
        return "UnknownException";
    }

    private String extractLocatorInfo(String message) {
        Pattern p = Pattern.compile("locator\\((\"|')(.*?)(\"|')\\)");
        Matcher m = p.matcher(message);
        if (m.find()) return m.group(2);
        return "";
    }

    // -------------------- simple inner TestFailure DTO --------------------

    private static class TestFailure {
        String testClass, testMethod, exception, message, timeElapsed, locatorInfo;

        TestFailure(String testClass, String testMethod, String exception, String message, String timeElapsed, String locatorInfo) {
            this.testClass = testClass;
            this.testMethod = testMethod;
            this.exception = exception;
            this.message = message;
            this.timeElapsed = timeElapsed;
            this.locatorInfo = locatorInfo;
        }

        @Override
        public String toString() {
            return String.format("%s.%s | %s | %s | %s | Locator: %s",
                    testClass, testMethod, exception, message, timeElapsed, locatorInfo);
        }
    }
}
