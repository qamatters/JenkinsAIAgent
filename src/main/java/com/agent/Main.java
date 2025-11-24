package com.agent;

import java.util.Properties;

public class Main {
    public static void main(String[] args) throws Exception {
        System.out.println("Starting Jenkins-AI-Agent POC...");
        Properties cfg = Utils.loadConfig();
        String jenkinsJobUrl = cfg.getProperty("jenkins.job.url","http://localhost:8080/job/Playwright/job/AI_POC/lastBuild/consoleText");
        String githubOwner = cfg.getProperty("github.owner","owner");
        String githubRepo = cfg.getProperty("github.repo","repo");
        Orchestrator orchestrator = new Orchestrator(cfg);
        orchestrator.run(jenkinsJobUrl, githubOwner, githubRepo);
        System.out.println("Done. Check logs and GitHub for branch/PR."); 
    }
}
