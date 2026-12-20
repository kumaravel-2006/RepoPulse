package com.repopulse.understanding.job;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "repopulse.understanding")
public class UnderstandingProperties {

    private int maxFiles = 5000;
    private long maxFileBytes = 1048576L;
    private int jobTimeoutSeconds = 300;
    private final Architecture architecture = new Architecture();
    private final Flow flow = new Flow();
    private final Llm llm = new Llm();

    public int getMaxFiles() {
        return maxFiles;
    }

    public void setMaxFiles(int maxFiles) {
        this.maxFiles = maxFiles;
    }

    public long getMaxFileBytes() {
        return maxFileBytes;
    }

    public void setMaxFileBytes(long maxFileBytes) {
        this.maxFileBytes = maxFileBytes;
    }

    public int getJobTimeoutSeconds() {
        return jobTimeoutSeconds;
    }

    public void setJobTimeoutSeconds(int jobTimeoutSeconds) {
        this.jobTimeoutSeconds = jobTimeoutSeconds;
    }

    public Architecture getArchitecture() {
        return architecture;
    }

    public Flow getFlow() {
        return flow;
    }

    public Llm getLlm() {
        return llm;
    }

    public static class Architecture {
        private int maxClassNodes = 60;
        private int maxEdges = 150;

        public int getMaxClassNodes() {
            return maxClassNodes;
        }

        public void setMaxClassNodes(int maxClassNodes) {
            this.maxClassNodes = maxClassNodes;
        }

        public int getMaxEdges() {
            return maxEdges;
        }

        public void setMaxEdges(int maxEdges) {
            this.maxEdges = maxEdges;
        }
    }

    public static class Flow {
        private int defaultDepth = 8;
        private int maxDepth = 15;
        private int maxSteps = 60;

        public int getDefaultDepth() {
            return defaultDepth;
        }

        public void setDefaultDepth(int defaultDepth) {
            this.defaultDepth = defaultDepth;
        }

        public int getMaxDepth() {
            return maxDepth;
        }

        public void setMaxDepth(int maxDepth) {
            this.maxDepth = maxDepth;
        }

        public int getMaxSteps() {
            return maxSteps;
        }

        public void setMaxSteps(int maxSteps) {
            this.maxSteps = maxSteps;
        }
    }

    public static class Llm {
        private boolean enabled = false;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }
    }
}
