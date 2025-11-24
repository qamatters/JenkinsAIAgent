# Jenkins-AI-Agent (Java Maven POC)

This repository is a **POC Java Maven** project that shows an end-to-end flow for an agent which:

1. Fetches Jenkins console logs via the Jenkins API
2. Parses and identifies failures (basic heuristic)
3. Calls an AI API (OpenAI-style) to suggest a fix
4. Updates code in GitHub by creating a branch and committing changes
5. Triggers the Jenkins job again

⚠️ This is a **Proof-of-Concept**. You must fill in API tokens and adjust prompts for production use.

## What's included
- Java 17 Maven project
- `JenkinsClient` — fetch logs, trigger builds
- `GitHubClient` — create branch, get/update file, create PR
- `AIClient` — calls OpenAI Chat API (or simulates response if no key set)
- `Orchestrator` — ties everything together
- `Main` — example run

## Requirements
- Java 17+
- Maven
- Environment variables or `application.properties` filled:
  - `OPENAI_API_KEY` (optional, simulation used otherwise)
  - `GITHUB_TOKEN` (required to push to GitHub)
  - `GITHUB_OWNER`, `GITHUB_REPO`
  - `JENKINS_USER` and `JENKINS_TOKEN` (if required)
  - Jenkins base URL in the runtime parameters or application.properties

## How to build
```bash
mvn -v
mvn clean package
# will create target/jenkins-ai-agent-0.1.0-SNAPSHOT-jar-with-dependencies.jar
```

## How to run (example)
Edit `application.properties.example` to fill values and rename to `application.properties`, or set env variables.

Then run:
```bash
java -jar target/jenkins-ai-agent-0.1.0-SNAPSHOT-jar-with-dependencies.jar
```

It will run a demo flow configured in `Main` — update values there for your Jenkins/GitHub.

## Notes
- AI fixes are **best-effort**. For complex changes, human review is required.
- Use branch protection and PR reviews before merging to main.
- This POC intentionally keeps code simple to show flow and is *not* production hardened.

---
