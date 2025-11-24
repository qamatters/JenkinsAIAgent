package com.agent.gitHUB;

public class FileInfo {
    public String name;
    public String path;

    public FileInfo(String name, String path) {
        this.name = name;
        this.path = path;
    }

    @Override
    public String toString() {
        return path + " (" + name + ")";
    }
}

