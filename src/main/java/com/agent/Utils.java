package com.agent;

import java.io.FileInputStream;
import java.io.InputStream;
import java.util.Properties;

public class Utils {
    public static Properties loadConfig() {
        Properties p = new Properties();
        try {
            // prefer application.properties present in working dir or resources
            InputStream is = null;
            try {
                is = new FileInputStream("application.properties");
            } catch (Exception e) {
                is = Utils.class.getResourceAsStream("/application.properties.example");
            }
            if (is != null) p.load(is);
        } catch (Exception e) {
            System.err.println("Warning: no application.properties found; relying on env vars and defaults.");
        }
        // override with environment variables if present
        String openai = System.getenv("OPENAI_API_KEY"); if (openai!=null) p.setProperty("openai.api.key", openai);
        String gh = System.getenv("GITHUB_TOKEN"); if (gh!=null) p.setProperty("github.token", gh);
        return p;
    }
}
