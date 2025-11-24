package com.agent;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

public class AIFileCache {

    private static final String RESOURCES_DIR = "src/main/resources/";
    private static final String AI_RESPONSE_FILE = "ai_responses.txt";

    /**
     * Reads AI suggestion from resources/ai_responses.txt if it exists.
     * Returns null if file does not exist or cannot be read.
     */
    public static String readAISuggestion() {
        Path path = Paths.get(RESOURCES_DIR + AI_RESPONSE_FILE);
        if (Files.exists(path)) {
            try {
                return Files.readString(path).trim();
            } catch (IOException e) {
                System.err.println("Failed to read AI suggestion from file: " + e.getMessage());
            }
        }
        return null;
    }

    /**
     * Writes the AI suggestion to resources/ai_responses.txt
     */
    public static void writeAISuggestion(String aiSuggestion) {
        Path path = Paths.get(RESOURCES_DIR + AI_RESPONSE_FILE);
        try {
            // Ensure directory exists
            Files.createDirectories(path.getParent());
            Files.writeString(path, aiSuggestion);
            System.out.println("AI suggestion cached to file: " + path.toAbsolutePath());
        } catch (IOException e) {
            System.err.println("Failed to write AI suggestion to file: " + e.getMessage());
        }
    }

    /**
     * Plug-and-play method: returns AI suggestion from file if exists,
     * otherwise stores and returns the latest AI suggestion.
     */
    public static String getCachedOrStore(String latestAISuggestion) {
        String cached = readAISuggestion();
        if (cached != null && !cached.isBlank()) {
            System.out.println("Using cached AI suggestion from file.");
            return cached;
        } else {
            writeAISuggestion(latestAISuggestion);
            return latestAISuggestion;
        }
    }
}

